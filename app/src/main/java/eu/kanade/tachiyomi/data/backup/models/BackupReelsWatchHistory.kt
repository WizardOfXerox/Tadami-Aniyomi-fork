package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import tachiyomi.domain.reels.anime.model.ReelsWatchEntry
import java.util.Date

@Serializable
data class BackupReelsWatchHistory(
    @ProtoNumber(1) val videoId: String,
    @ProtoNumber(2) val sourceId: Long,
    @ProtoNumber(3) val title: String? = null,
    @ProtoNumber(4) val author: String? = null,
    @ProtoNumber(5) val posterUrl: String? = null,
    @ProtoNumber(6) val webUrl: String? = null,
    @ProtoNumber(7) val videoUrl: String,
    @ProtoNumber(8) val durationSec: Double? = null,
    @ProtoNumber(9) val positionMs: Long = 0L,
    @ProtoNumber(10) val watchedAt: Long = 0L,
)

fun ReelsWatchEntry.toBackupReelsWatchHistory(): BackupReelsWatchHistory {
    return BackupReelsWatchHistory(
        videoId = videoId,
        sourceId = sourceId,
        title = title,
        author = author,
        posterUrl = posterUrl,
        webUrl = webUrl,
        videoUrl = videoUrl,
        durationSec = durationSec,
        positionMs = positionMs,
        watchedAt = watchedAt.time,
    )
}

fun BackupReelsWatchHistory.toReelsWatchEntry(): ReelsWatchEntry {
    return ReelsWatchEntry(
        videoId = videoId,
        sourceId = sourceId,
        title = title,
        author = author,
        posterUrl = posterUrl,
        webUrl = webUrl,
        videoUrl = videoUrl,
        durationSec = durationSec,
        positionMs = positionMs,
        watchedAt = if (watchedAt <= 0L) Date() else Date(watchedAt),
    )
}
