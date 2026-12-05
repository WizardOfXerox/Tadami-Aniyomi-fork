package eu.kanade.tachiyomi.source.anime

import android.content.Context
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.anime.model.StubAnimeSource
import tachiyomi.domain.source.anime.repository.AnimeStubSourceRepository
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.concurrent.ConcurrentHashMap

class AndroidAnimeSourceManager(
    private val context: Context,
    private val extensionManager: AnimeExtensionManager,
    private val sourceRepository: AnimeStubSourceRepository,
) : AnimeSourceManager {

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val downloadManager: AnimeDownloadManager by injectLazy()

    // Source registration is best-effort: a failure inside one collector must be logged
    // instead of crashing the process via the default uncaught handler or leaking into
    // unrelated threads.
    private val scope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.IO +
            CoroutineExceptionHandler { _, error ->
                logcat(LogPriority.ERROR, error) { "Anime source registration failed" }
            },
    )

    private val sourcesMapFlow = MutableStateFlow(ConcurrentHashMap<Long, AnimeSource>())
    private val extensionSources = ConcurrentHashMap<Long, AnimeSource>()
    private val forgedSources = ConcurrentHashMap<Long, AnimeSource>()

    private val stubSourcesMap = ConcurrentHashMap<Long, StubAnimeSource>()
    private val pendingStubLookups = ConcurrentHashMap.newKeySet<Long>()

    override val sources: Flow<List<AnimeSource>> = sourcesMapFlow.map {
        it.values.toList()
    }

    override val catalogueSources: Flow<List<AnimeCatalogueSource>> = sourcesMapFlow.map {
        it.values.filterIsInstance<AnimeCatalogueSource>()
    }

    private fun publishSources() {
        val merged = ConcurrentHashMap<Long, AnimeSource>()
        merged.putAll(forgedSources)
        merged.putAll(extensionSources)
        merged[LocalAnimeSource.ID] = LocalAnimeSource(
            context,
            Injekt.get(),
            Injekt.get(),
            Injekt.get(),
            Injekt.get(),
            Injekt.get(),
        )
        sourcesMapFlow.value = merged
    }

    init {
        eu.kanade.tachiyomi.takami.TakamiForge.init(context)
        eu.kanade.tachiyomi.takami.video.sniff.MediaSniffer.attach(context)
        eu.kanade.tachiyomi.takami.video.sniff.SniffBridge.attach(
            eu.kanade.tachiyomi.takami.video.sniff.MediaSniffer::capture,
        )

        scope.launch {
            eu.kanade.tachiyomi.takami.TakamiForge.specs.collectLatest { specs ->
                forgedSources.clear()
                eu.kanade.tachiyomi.takami.TakamiForge.sources().forEach {
                    forgedSources[it.id] = it
                }
                publishSources()
                specs.forEach { spec ->
                    syncStubSource(StubAnimeSource(spec.sourceId, spec.lang, spec.name))
                }
            }
        }

        scope.launch {
            extensionManager.installedExtensionsFlow
                .collectLatest { extensions ->
                    val extMap = ConcurrentHashMap<Long, AnimeSource>()
                    val stubsToSync = ArrayList<StubAnimeSource>()
                    extensions.forEach { extension ->
                        extension.sources.forEach {
                            extMap[it.id] = it
                            stubsToSync.add(StubAnimeSource.from(it))
                        }
                    }
                    extensionSources.clear()
                    extensionSources.putAll(extMap)
                    publishSources()
                    _isInitialized.value = true
                    stubsToSync.forEach { stub ->
                        syncStubSource(stub)
                    }
                }
        }

        scope.launch {
            sourceRepository.subscribeAllAnime()
                .collectLatest { sources ->
                    stubSourcesMap.clear()
                    sources.forEach {
                        stubSourcesMap[it.id] = it
                    }
                }
        }
    }

    override fun get(sourceKey: Long): AnimeSource? {
        return sourcesMapFlow.value[sourceKey]
    }

    override fun getOrStub(sourceKey: Long): AnimeSource {
        return sourcesMapFlow.value[sourceKey]
            ?: stubSourcesMap[sourceKey]
            ?: run {
                val stub = StubAnimeSource(id = sourceKey, lang = "", name = "")
                registerStubSourceAsync(sourceKey)
                stubSourcesMap[sourceKey] = stub
                stub
            }
    }

    override fun getOnlineSources() = sourcesMapFlow.value.values.filterIsInstance<AnimeHttpSource>()

    override fun getCatalogueSources() = sourcesMapFlow.value.values.filterIsInstance<AnimeCatalogueSource>()

    override fun getStubSources(): List<StubAnimeSource> {
        val onlineSourceIds = getOnlineSources().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    private suspend fun syncStubSource(source: StubAnimeSource) {
        if (stubSourcesMap[source.id] == source) return
        val dbSource = sourceRepository.getStubAnimeSource(source.id)
        if (dbSource == source) {
            stubSourcesMap[source.id] = dbSource
            return
        }
        sourceRepository.upsertStubAnimeSource(source.id, source.lang, source.name)
        stubSourcesMap[source.id] = source
        if (dbSource != null) {
            downloadManager.renameSource(dbSource, source)
        }
    }

    private fun registerStubSourceAsync(id: Long) {
        if (!pendingStubLookups.add(id)) return
        scope.launch {
            try {
                val dbSource = sourceRepository.getStubAnimeSource(id)
                if (dbSource != null) {
                    stubSourcesMap[id] = dbSource
                    return@launch
                }
                extensionManager.getSourceData(id)?.let { extensionStub ->
                    syncStubSource(extensionStub)
                    stubSourcesMap[id] = extensionStub
                }
            } finally {
                pendingStubLookups.remove(id)
            }
        }
    }
}
