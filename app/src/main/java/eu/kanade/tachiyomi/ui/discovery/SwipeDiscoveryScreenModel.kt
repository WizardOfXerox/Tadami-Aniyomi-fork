package eu.kanade.tachiyomi.ui.discovery

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.discovery.service.DiscoveryPreferences
import eu.kanade.tachiyomi.data.discovery.DiscoveryCandidatePolicy
import eu.kanade.tachiyomi.data.discovery.DiscoveryLibraryAdder
import eu.kanade.tachiyomi.data.discovery.DiscoveryMeta
import eu.kanade.tachiyomi.data.discovery.DiscoveryStackSelector
import eu.kanade.tachiyomi.data.discovery.DiscoveryTrendingSource
import eu.kanade.tachiyomi.data.discovery.TasteSignalRecorder
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.discovery.model.DiscoveryMediaType
import tachiyomi.domain.discovery.model.DiscoverySignalType
import tachiyomi.domain.discovery.model.DiscoverySuggestion
import tachiyomi.domain.discovery.repository.DiscoveryRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

internal enum class SwipeEmpty { NONE, LOADING, DONE, OFFLINE, FAILED }

internal data class PendingOpen(val mediaType: DiscoveryMediaType, val entryId: Long)

internal data class SwipeUiState(
    val mediaType: DiscoveryMediaType = DiscoveryMediaType.ANIME,
    val stack: SwipeStack = SwipeStack(),
    val empty: SwipeEmpty = SwipeEmpty.LOADING,
    val hiddenSnackbarTitle: String? = null,
    val addedTitle: String? = null,
    val addFailed: Boolean = false,
    val adding: Boolean = false,
    val preview: DiscoverySuggestion? = null,
    val previewMeta: DiscoveryMeta? = null,
    val previewLoading: Boolean = false,
    val pendingOpen: PendingOpen? = null,
) {
    val current: DiscoverySuggestion? get() = stack.current
}

internal class SwipeDiscoveryScreenModel(
    initialMedia: DiscoveryMediaType,
    private val repository: DiscoveryRepository = Injekt.get(),
    private val preferences: DiscoveryPreferences = Injekt.get(),
    private val adder: DiscoveryLibraryAdder = DiscoveryLibraryAdder(),
    private val trending: DiscoveryTrendingSource = eu.kanade.tachiyomi.data.discovery.CompositeTrendingSource(),
    private val resolver: DiscoveryDirectOpenResolver = DiscoveryDirectOpenResolver(),
) : StateScreenModel<SwipeUiState>(SwipeUiState(mediaType = initialMedia)) {

    private val dismissed = mutableSetOf<String>()
    private val undoQueue = DiscoveryHideUndoQueue(screenModelScope)
    private var lastHidden: DiscoverySuggestion? = null
    private var firstEmission = true

    fun start() {
        screenModelScope.launchIO {
            val media = state.value.mediaType
            combine(
                repository.subscribe(media),
                repository.subscribeHidden(media),
                repository.subscribeConsumed(media),
                repository.subscribeBlacklist(media),
            ) { all, hidden, consumed, blacklist -> Source(all, hidden, consumed, blacklist) }
                .collectLatest { source ->
                    val policy = DiscoveryCandidatePolicy(
                        spec = preferences.genreFilterSpec(media),
                        blacklistedTags = source.blacklist,
                    )
                    val cards = runCatching {
                        DiscoveryStackSelector.select(
                            items = source.all,
                            policy = policy,
                            hidden = source.hidden,
                            consumed = source.consumed,
                            dismissed = dismissed.toSet(),
                        )
                    }.getOrNull()
                    if (cards == null) {
                        mutableState.update { it.copy(empty = SwipeEmpty.FAILED) }
                        return@collectLatest
                    }
                    val stack = SwipeLogic.stack(cards)
                    mutableState.update { current ->
                        val keepIndex = if (cards.isEmpty()) 0 else current.stack.index.coerceAtMost(cards.size)
                        current.copy(
                            stack = stack.copy(index = keepIndex),
                            empty = if (cards.isEmpty()) {
                                if (firstEmission) SwipeEmpty.LOADING else SwipeEmpty.DONE
                            } else {
                                SwipeEmpty.NONE
                            },
                        )
                    }
                    firstEmission = false
                }
        }
    }

    fun watchLater(item: DiscoverySuggestion) {
        if (state.value.adding) return
        mutableState.update { it.copy(adding = true, addedTitle = null, addFailed = false) }
        screenModelScope.launchIO {
            TasteSignalRecorder.record(repository, item, DiscoverySignalType.LIKE)
            val added = runCatching { adder.add(item) }.getOrDefault(false)
            mutableState.update {
                it.copy(
                    adding = false,
                    addedTitle = if (added) item.title else null,
                    addFailed = !added,
                )
            }
            if (added) advance()
        }
    }

    fun hide(item: DiscoverySuggestion) {
        lastHidden = item
        dismissed += item.cleanTitle
        undoQueue.enqueue {
            TasteSignalRecorder.record(repository, item, DiscoverySignalType.HIDE)
            repository.hide(item.mediaType, item.cleanTitle)
        }
        advance()
        mutableState.update { it.copy(hiddenSnackbarTitle = item.title) }
    }

    fun undoHide() {
        val item = lastHidden ?: return
        lastHidden = null
        dismissed -= item.cleanTitle
        undoQueue.enqueue { repository.undoHide(item.mediaType, item.cleanTitle) }
        mutableState.update { it.copy(hiddenSnackbarTitle = null, stack = it.stack.rewind()) }
    }

    fun dismissHiddenSnackbar() = mutableState.update { it.copy(hiddenSnackbarTitle = null) }

    fun dismissAddResult() = mutableState.update { it.copy(addedTitle = null, addFailed = false) }

    fun recordClick(item: DiscoverySuggestion) {
        screenModelScope.launchIO {
            TasteSignalRecorder.record(repository, item, DiscoverySignalType.CLICK)
        }
    }

    fun markExposed(item: DiscoverySuggestion) {
        screenModelScope.launchIO {
            runCatching { repository.markShown(item.mediaType, listOf(item.cleanTitle)) }
        }
    }

    fun open(item: DiscoverySuggestion) {
        recordClick(item)
        screenModelScope.launchIO {
            val entryId = runCatching { resolver.resolveEntryId(item) }.getOrNull()
            if (entryId != null) {
                mutableState.update { it.copy(pendingOpen = PendingOpen(item.mediaType, entryId)) }
                return@launchIO
            }
            mutableState.update { it.copy(preview = item, previewMeta = null, previewLoading = true) }
            val meta = runCatching { trending.fetchMeta(item.title, item.mediaType) }.getOrNull()
            mutableState.update { it.copy(previewMeta = meta, previewLoading = false) }
        }
    }

    fun openPreview(item: DiscoverySuggestion) =
        mutableState.update { it.copy(preview = item, previewMeta = null, previewLoading = false) }

    fun dismissPreview() =
        mutableState.update { it.copy(preview = null, previewMeta = null, previewLoading = false) }

    fun consumeOpen() = mutableState.update { it.copy(pendingOpen = null) }

    fun advance() = mutableState.update { it.copy(stack = it.stack.advance()) }

    fun refresh() {
        mutableState.update { it.copy(empty = SwipeEmpty.LOADING) }
        firstEmission = true
    }

    private data class Source(
        val all: List<DiscoverySuggestion>,
        val hidden: Set<String>,
        val consumed: Set<String>,
        val blacklist: Set<String>,
    )
}
