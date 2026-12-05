# Issue: `android.os.NetworkOnMainThreadException` When Loading Videos

## Summary

Opening an episode for playback in Tadami triggers `android.os.NetworkOnMainThreadException` across extensions (including standard `AnimeHttpSource` / `ParsedAnimeHttpSource` extensions and extensions that override `suspend fun getVideoList`).

The exception is caused by a main-thread coroutine dispatch regression introduced in Tadami commit `9023ca04b` (`[player] harden MPV/PiP lifecycle, episode switching and control recomposition`), not by Android 17 itself. Android has thrown `NetworkOnMainThreadException` on UI-thread network operations since API 11; the timing coincided with updating to Android 17 because `9023ca04b` landed recently (`2026-11-22`).

---

## Root Cause

In `app/src/main/java/eu/kanade/tachiyomi/ui/player/PlayerActivity.kt` (line 283), `onNewIntent` (which `onCreate` calls on player launch at line 385) was changed from `lifecycleScope.launchNonCancellable` to `lifecycleScope.launch`:

- Previously, `CoroutineScope.launchNonCancellable` (`core/common/src/main/java/tachiyomi/core/common/util/lang/CoroutinesExtensions.kt`, lines 48–49) executed on `Dispatchers.IO`:
  ```kotlin
  fun CoroutineScope.launchNonCancellable(block: suspend CoroutineScope.() -> Unit): Job =
      launchIO { withContext(NonCancellable, block) }
  ```
- Replacing it with `lifecycleScope.launch` runs the entire initialization block on `Dispatchers.Main.immediate` (the Android main/UI thread).
- Notice that `PlayerActivity.kt` line 295 even wraps error handling in `withUIContext { setInitialEpisodeError(exception) }`, assuming the enclosing coroutine was still running off the main thread.

### Call Chain Reaching Network Calls on the Main Thread

1. `PlayerActivity.kt` (lines 283–287) calls `viewModel.init(animeId, episodeId, hostList, hostIndex, vidIndex)` inside `lifecycleScope.launch` on the main thread.
2. `PlayerViewModel.kt` (`app/src/main/java/eu/kanade/tachiyomi/ui/player/PlayerViewModel.kt`, lines 1972–2056) executes `EpisodeLoader.getHosters(currentEp.toDomainEpisode()!!, anime, source)` at line 2049 without switching to `Dispatchers.IO` (unlike `loadEpisode` at line 2908, which wraps loading in `withIOContext`).
3. `EpisodeLoader.kt` (`app/src/main/java/eu/kanade/tachiyomi/ui/player/loader/EpisodeLoader.kt`, lines 35–98) invokes `source.getVideoList(episode.toSEpisode())` or `source.getHosterList(...)` directly on the caller's thread.
4. From there, all three extension models fail on the main thread:
   - **Standard `AnimeHttpSource` / `ParsedAnimeHttpSource` extensions** (e.g., `Hentaigasm`): `AnimeHttpSource.getVideoList` (`source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/animesource/online/AnimeHttpSource.kt`, lines 454–466) calls `fetchVideoList(episode).awaitSingle()`. `RxCoroutineBridge.kt` (`core/common/src/main/java/tachiyomi/core/common/util/lang/RxCoroutineBridge.kt`, lines 16–25) subscribes synchronously on the calling thread, and `OkHttpExtensions.kt` (`core/common/src/main/java/eu/kanade/tachiyomi/network/OkHttpExtensions.kt`, lines 51–55) invokes `call.execute()` synchronously inside `Producer.request` on the main thread.
   - **Extensions overriding `suspend fun getVideoList`** (e.g., `Loklok`, `Hstream`, `Pornhub`, `AllAnime` — 18 extensions in `Tadami-Extensions` call `.execute()` inside `getVideoList` without switching to `Dispatchers.IO`): their synchronous `.execute()` calls run directly on the main thread.
   - **`extensions-lib 16` hoster sources**: `AnimeHttpSource.getHosterList` (lines 340–346) uses `awaitSuccess()`, which resumes back onto the caller's main thread dispatcher before calling `hosterListParse(response)`, where reading the response body or doing follow-up network requests touches the socket on the main thread.

---

## Why Extension-Only Fixes Are Insufficient

Updating individual extensions in `Tadami-Extensions` cannot resolve this crash for standard extensions using `videoListRequest` / `videoListParse`, because `AnimeHttpSource.getVideoList()` inside Tadami itself runs `call.execute()` synchronously on the caller's thread before `videoListParse` is ever invoked.

---

## Recommended Fixes

### 1. Fix in `Tadami` (Required)

1. **`app/src/main/java/eu/kanade/tachiyomi/ui/player/PlayerActivity.kt` (line 283)**
   Change:
   ```kotlin
   initJob = lifecycleScope.launch {
   ```
   to:
   ```kotlin
   initJob = lifecycleScope.launchIO {
   ```
   This restores background `Dispatchers.IO` execution while keeping `initJob` cancellable (and aligns with `withUIContext` at line 295).

2. **`app/src/main/java/eu/kanade/tachiyomi/ui/player/loader/EpisodeLoader.kt` (lines 35–43, 233–287) and `app/src/main/java/eu/kanade/tachiyomi/ui/player/loader/HosterLoader.kt` (lines 164–192)**
   Wrap extension invocation entry points (`EpisodeLoader.getHosters`, `EpisodeLoader.loadHosterVideos`, and `HosterLoader.getResolvedVideo`) in `withContext(Dispatchers.IO)` (or `withIOContext`) so no caller (`PlayerActivity`, `ExternalIntents`, `AnimeDownloader`, or UI screens) can run synchronous extension network calls on the main thread.

### 2. Optional Defensive Hardening in `Tadami-Extensions`

- Wrap custom `override suspend fun getVideoList` implementations that perform synchronous `.execute()` calls in `withContext(Dispatchers.IO)` so they remain safe even if invoked from a host app running on `Dispatchers.Main`.
