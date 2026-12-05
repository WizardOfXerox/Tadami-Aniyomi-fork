package tachiyomi.presentation.core.components

import android.view.ViewConfiguration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMaxBy
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.sample
import tachiyomi.presentation.core.components.Scroller.STICKY_HEADER_KEY_PREFIX
import kotlin.math.roundToInt

/**
 * Draws vertical fast scroller to a lazy list.
 *
 * Set key with [STICKY_HEADER_KEY_PREFIX] prefix to any sticky header item in the list.
 */
@Composable
fun VerticalFastScroller(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    thumbAllowed: () -> Boolean = { true },
    onThumbDragStarted: (() -> Unit)? = null,
    onThumbDragStateChanged: ((Boolean) -> Unit)? = null,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    topContentPadding: Dp = Dp.Hairline,
    bottomContentPadding: Dp = Dp.Hairline,
    endContentPadding: Dp = Dp.Hairline,
    content: @Composable () -> Unit,
) {
    SubcomposeLayout(modifier = modifier) { constraints ->
        val contentPlaceable = subcompose("content", content).map { it.measure(constraints) }
        val contentHeight = contentPlaceable.fastMaxBy { it.height }?.height ?: 0
        val contentWidth = contentPlaceable.fastMaxBy { it.width }?.width ?: 0

        val scrollerConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val scrollerPlaceable = subcompose("scroller") {
            VerticalListScrollerOverlay(
                listState = listState,
                contentHeightPx = contentHeight.toFloat(),
                thumbAllowed = thumbAllowed,
                onThumbDragStarted = onThumbDragStarted,
                onThumbDragStateChanged = onThumbDragStateChanged,
                thumbColor = thumbColor,
                topContentPadding = topContentPadding,
                bottomContentPadding = bottomContentPadding,
                endContentPadding = endContentPadding,
            )
        }.map { it.measure(scrollerConstraints) }
        val scrollerWidth = scrollerPlaceable.fastMaxBy { it.width }?.width ?: 0

        layout(contentWidth, contentHeight) {
            contentPlaceable.fastForEach {
                it.place(0, 0)
            }
            scrollerPlaceable.fastForEach {
                it.placeRelative(contentWidth - scrollerWidth, 0)
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun VerticalListScrollerOverlay(
    listState: LazyListState,
    contentHeightPx: Float,
    thumbAllowed: () -> Boolean,
    onThumbDragStarted: (() -> Unit)?,
    onThumbDragStateChanged: ((Boolean) -> Unit)?,
    thumbColor: Color,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    endContentPadding: Dp,
) {
    val hasScrollableItems by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            info.totalItemsCount > 0 && info.visibleItemsInfo.isNotEmpty()
        }
    }
    if (!hasScrollableItems || contentHeightPx <= 0f) return

    val density = LocalDensity.current
    val liveThumbTopPadding = with(density) { topContentPadding.toPx() }
    val thumbBottomPadding = with(density) { bottomContentPadding.toPx() }
    val thumbHeightPx = with(density) { ThumbLength.toPx() }

    val dragInteractionSource = remember { MutableInteractionSource() }
    val isThumbDragged by dragInteractionSource.collectIsDraggedAsState()
    var resolvedThumbTopPadding by remember { mutableStateOf<Float?>(null) }
    val thumbTopPadding = resolveFastScrollerTrackTopPadding(
        previousTrackTopPadding = resolvedThumbTopPadding,
        liveTrackTopPadding = liveThumbTopPadding,
        isThumbDragged = isThumbDragged,
    )
    resolvedThumbTopPadding = thumbTopPadding

    var thumbOffsetY by remember { mutableFloatStateOf(thumbTopPadding) }
    var trackBounds by remember {
        mutableStateOf(
            resolveFastScrollerTrackBounds(
                contentHeightPx = contentHeightPx,
                thumbTopPadding = thumbTopPadding,
                thumbBottomPadding = thumbBottomPadding,
                afterContentPaddingPx = 0,
                thumbHeightPx = thumbHeightPx,
            ),
        )
    }
    var listEstimateState by remember { mutableStateOf<FastScrollerListEstimateState?>(null) }
    var latestMaxRemainingSections by remember { mutableFloatStateOf(0f) }
    var latestVisibleItems by remember { mutableStateOf<List<FastScrollerItemInfo>>(emptyList()) }
    var latestTotalItemsCount by remember { mutableStateOf(0) }
    var latestScrollHeightPx by remember { mutableFloatStateOf(0f) }

    val scrolled = remember {
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    }

    LaunchedEffect(isThumbDragged) {
        onThumbDragStateChanged?.invoke(isThumbDragged)
        if (isThumbDragged) {
            onThumbDragStarted?.invoke()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            onThumbDragStateChanged?.invoke(false)
        }
    }

    // Track list scroll without recomposing the thumb overlay on every scroll pixel
    LaunchedEffect(listState, contentHeightPx, thumbTopPadding, thumbBottomPadding, thumbHeightPx) {
        var wasScrollInProgress = false
        snapshotFlow {
            val info = listState.layoutInfo
            Triple(info, listState.isScrollInProgress, isThumbDragged)
        }.collect { (info, inProgress, dragged) ->
            val currentTrackBounds = resolveFastScrollerTrackBounds(
                contentHeightPx = contentHeightPx,
                thumbTopPadding = thumbTopPadding,
                thumbBottomPadding = thumbBottomPadding,
                afterContentPaddingPx = info.afterContentPadding,
                thumbHeightPx = thumbHeightPx,
            )
            trackBounds = currentTrackBounds
            val scrollHeightPx = contentHeightPx -
                info.beforeContentPadding -
                info.afterContentPadding -
                thumbBottomPadding
            latestScrollHeightPx = scrollHeightPx
            latestTotalItemsCount = info.totalItemsCount

            if (info.totalItemsCount == 0 || info.visibleItemsInfo.isEmpty()) {
                latestVisibleItems = emptyList()
                return@collect
            }

            val visibleItems = info.visibleItemsInfo.map {
                FastScrollerItemInfo(
                    index = it.index,
                    top = it.offset,
                    size = it.size,
                    isStickyHeader = (it.key as? String)?.startsWith(STICKY_HEADER_KEY_PREFIX) == true,
                )
            }
            latestVisibleItems = visibleItems
            val scrollProgress = computeFastScrollerListProgress(
                visibleItems = visibleItems,
                totalItemsCount = info.totalItemsCount,
                scrollHeightPx = scrollHeightPx,
            ) ?: return@collect

            val stableScrollInProgress = wasScrollInProgress || inProgress
            wasScrollInProgress = inProgress
            val resolution = resolveFastScrollerListEstimateState(
                previousState = listEstimateState,
                progress = scrollProgress,
                anyScrollInProgress = stableScrollInProgress || dragged,
            )
            listEstimateState = resolution.nextState
            val maxRemainingSections = resolution.maxRemainingSections
            latestMaxRemainingSections = maxRemainingSections
            if (!dragged && maxRemainingSections >= 0.5f) {
                thumbOffsetY = resolveFastScrollerListThumbOffset(
                    progress = scrollProgress,
                    maxRemainingSections = maxRemainingSections,
                    trackBounds = currentTrackBounds,
                )
                if (stableScrollInProgress) {
                    scrolled.tryEmit(Unit)
                }
            }
        }
    }

    // Handle thumb drags
    LaunchedEffect(thumbOffsetY, isThumbDragged) {
        if (!isThumbDragged || latestTotalItemsCount == 0) return@LaunchedEffect
        val maxRemaining = latestMaxRemainingSections
        if (maxRemaining < 0.5f) return@LaunchedEffect
        val request = resolveFastScrollerListScrollRequest(
            thumbOffsetY = thumbOffsetY,
            trackBounds = trackBounds,
            maxRemainingSections = maxRemaining,
            totalItemsCount = latestTotalItemsCount,
            visibleItems = latestVisibleItems,
            scrollHeightPx = latestScrollHeightPx,
        ) ?: return@LaunchedEffect
        listState.scrollToItem(
            index = request.index,
            scrollOffset = request.scrollOffset,
        )
        scrolled.tryEmit(Unit)
    }

    val alpha = remember { Animatable(0f) }
    val dragEnabled by remember(listState) {
        derivedStateOf {
            shouldEnableFastScrollerDrag(
                isThumbVisible = alpha.value > 0f,
                isThumbDragged = isThumbDragged,
                isScrollInProgress = listState.isScrollInProgress,
            )
        }
    }
    LaunchedEffect(scrolled, alpha) {
        scrolled
            .sample(100)
            .collectLatest {
                if (thumbAllowed()) {
                    alpha.snapTo(1f)
                    alpha.animateTo(0f, animationSpec = FadeOutAnimationSpec)
                } else {
                    alpha.animateTo(0f, animationSpec = ImmediateFadeOutAnimationSpec)
                }
            }
    }

    val showThumb by remember {
        derivedStateOf {
            latestMaxRemainingSections >= 0.5f
        }
    }
    if (!showThumb) return

    Box(
        modifier = Modifier
            .offset { IntOffset(0, thumbOffsetY.roundToInt()) }
            .then(
                if (dragEnabled) {
                    Modifier.draggable(
                        interactionSource = dragInteractionSource,
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            val newOffsetY = thumbOffsetY + delta
                            thumbOffsetY = newOffsetY.coerceIn(
                                trackBounds.minThumbOffsetY,
                                trackBounds.maxThumbOffsetY,
                            )
                        },
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (dragEnabled) {
                    Modifier.systemGestureExclusion()
                } else {
                    Modifier
                },
            )
            .height(ThumbLength)
            .padding(horizontal = 8.dp)
            .padding(end = endContentPadding)
            .width(ThumbThickness)
            .graphicsLayer { this.alpha = alpha.value }
            .background(color = thumbColor, shape = ThumbShape),
    )
}

@Composable
private fun rememberColumnWidthSums(
    columns: GridCells,
    horizontalArrangement: Arrangement.Horizontal,
    contentPadding: PaddingValues,
) = remember<Density.(Constraints) -> List<Int>>(
    columns,
    horizontalArrangement,
    contentPadding,
) {
    { constraints ->
        require(constraints.maxWidth != Constraints.Infinity) {
            "LazyVerticalGrid's width should be bound by parent"
        }
        val horizontalPadding = contentPadding.calculateStartPadding(LayoutDirection.Ltr) +
            contentPadding.calculateEndPadding(LayoutDirection.Ltr)
        val gridWidth = constraints.maxWidth - horizontalPadding.roundToPx()
        with(columns) {
            calculateCrossAxisCellSizes(
                gridWidth,
                horizontalArrangement.spacing.roundToPx(),
            ).toMutableList().apply {
                for (i in 1..<size) {
                    this[i] += this[i - 1]
                }
            }
        }
    }
}

@Composable
fun VerticalGridFastScroller(
    state: LazyGridState,
    columns: GridCells,
    arrangement: Arrangement.Horizontal,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    thumbAllowed: () -> Boolean = { true },
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    topContentPadding: Dp = Dp.Hairline,
    bottomContentPadding: Dp = Dp.Hairline,
    endContentPadding: Dp = Dp.Hairline,
    content: @Composable () -> Unit,
) {
    val slotSizesSums = rememberColumnWidthSums(
        columns = columns,
        horizontalArrangement = arrangement,
        contentPadding = contentPadding,
    )

    SubcomposeLayout(modifier = modifier) { constraints ->
        val contentPlaceable = subcompose("content", content).map { it.measure(constraints) }
        val contentHeight = contentPlaceable.fastMaxBy { it.height }?.height ?: 0
        val contentWidth = contentPlaceable.fastMaxBy { it.width }?.width ?: 0
        val columnCount = slotSizesSums(constraints).size.coerceAtLeast(1)

        val scrollerConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val scrollerPlaceable = subcompose("scroller") {
            VerticalGridScrollerOverlay(
                state = state,
                contentHeightPx = contentHeight.toFloat(),
                columnCount = columnCount,
                thumbAllowed = thumbAllowed,
                thumbColor = thumbColor,
                topContentPadding = topContentPadding,
                bottomContentPadding = bottomContentPadding,
                endContentPadding = endContentPadding,
            )
        }.map { it.measure(scrollerConstraints) }
        val scrollerWidth = scrollerPlaceable.fastMaxBy { it.width }?.width ?: 0

        layout(contentWidth, contentHeight) {
            contentPlaceable.fastForEach {
                it.place(0, 0)
            }
            scrollerPlaceable.fastForEach {
                it.placeRelative(contentWidth - scrollerWidth, 0)
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun VerticalGridScrollerOverlay(
    state: LazyGridState,
    contentHeightPx: Float,
    columnCount: Int,
    thumbAllowed: () -> Boolean,
    thumbColor: Color,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    endContentPadding: Dp,
) {
    val hasScrollableItems by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            info.totalItemsCount > 0 && info.visibleItemsInfo.isNotEmpty()
        }
    }
    if (!hasScrollableItems || contentHeightPx <= 0f) return

    val density = LocalDensity.current
    val liveThumbTopPadding = with(density) { topContentPadding.toPx() }
    val thumbBottomPadding = with(density) { bottomContentPadding.toPx() }
    val thumbHeightPx = with(density) { ThumbLength.toPx() }

    val dragInteractionSource = remember { MutableInteractionSource() }
    val isThumbDragged by dragInteractionSource.collectIsDraggedAsState()
    var resolvedThumbTopPadding by remember { mutableStateOf<Float?>(null) }
    val thumbTopPadding = resolveFastScrollerTrackTopPadding(
        previousTrackTopPadding = resolvedThumbTopPadding,
        liveTrackTopPadding = liveThumbTopPadding,
        isThumbDragged = isThumbDragged,
    )
    resolvedThumbTopPadding = thumbTopPadding

    var thumbOffsetY by remember { mutableFloatStateOf(thumbTopPadding) }
    var trackBounds by remember {
        mutableStateOf(
            resolveFastScrollerTrackBounds(
                contentHeightPx = contentHeightPx,
                thumbTopPadding = thumbTopPadding,
                thumbBottomPadding = thumbBottomPadding,
                afterContentPaddingPx = 0,
                thumbHeightPx = thumbHeightPx,
            ),
        )
    }
    var latestGridProgress by remember { mutableStateOf<FastScrollerGridProgress?>(null) }
    var latestTotalItemsCount by remember { mutableStateOf(0) }

    val scrolled = remember {
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    }

    // Track grid scroll in snapshotFlow instead of re-running SubcomposeLayout on every pixel
    LaunchedEffect(state, contentHeightPx, columnCount, thumbTopPadding, thumbBottomPadding, thumbHeightPx) {
        var wasScrollInProgress = false
        snapshotFlow {
            val info = state.layoutInfo
            Triple(info, state.isScrollInProgress, isThumbDragged)
        }.collect { (info, inProgress, dragged) ->
            val currentTrackBounds = resolveFastScrollerTrackBounds(
                contentHeightPx = contentHeightPx,
                thumbTopPadding = thumbTopPadding,
                thumbBottomPadding = thumbBottomPadding,
                afterContentPaddingPx = info.afterContentPadding,
                thumbHeightPx = thumbHeightPx,
            )
            trackBounds = currentTrackBounds
            latestTotalItemsCount = info.totalItemsCount

            if (info.totalItemsCount == 0 || info.visibleItemsInfo.isEmpty()) {
                latestGridProgress = null
                return@collect
            }

            val visibleItems = info.visibleItemsInfo.map {
                FastScrollerItemInfo(
                    index = it.index,
                    top = it.offset.y,
                    size = it.size.height,
                )
            }
            val progress = computeFastScrollerGridProgress(
                visibleItems = visibleItems,
                totalItemsCount = info.totalItemsCount,
                columnCount = columnCount,
            )
            latestGridProgress = progress
            val stableScrollInProgress = wasScrollInProgress || inProgress
            wasScrollInProgress = inProgress
            if (!dragged && progress != null) {
                thumbOffsetY = resolveFastScrollerGridThumbOffset(
                    progress = progress,
                    trackBounds = currentTrackBounds,
                )
                if (stableScrollInProgress) {
                    scrolled.tryEmit(Unit)
                }
            }
        }
    }

    LaunchedEffect(thumbOffsetY, isThumbDragged) {
        if (!isThumbDragged || latestTotalItemsCount == 0) return@LaunchedEffect
        val progress = latestGridProgress ?: return@LaunchedEffect
        val request = resolveFastScrollerGridScrollRequest(
            thumbOffsetY = thumbOffsetY,
            progress = progress,
            trackBounds = trackBounds,
            viewportHeightPx = trackBounds.heightPx,
        ) ?: return@LaunchedEffect
        state.scrollToItem(
            index = request.index,
            scrollOffset = request.scrollOffset,
        )
        scrolled.tryEmit(Unit)
    }

    val alpha = remember { Animatable(0f) }
    val dragEnabled by remember(state) {
        derivedStateOf {
            shouldEnableFastScrollerDrag(
                isThumbVisible = alpha.value > 0f,
                isThumbDragged = isThumbDragged,
                isScrollInProgress = state.isScrollInProgress,
            )
        }
    }
    LaunchedEffect(scrolled, alpha) {
        scrolled
            .sample(100)
            .collectLatest {
                if (thumbAllowed()) {
                    alpha.snapTo(1f)
                    alpha.animateTo(0f, animationSpec = FadeOutAnimationSpec)
                } else {
                    alpha.animateTo(0f, animationSpec = ImmediateFadeOutAnimationSpec)
                }
            }
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(0, thumbOffsetY.roundToInt()) }
            .then(
                if (dragEnabled) {
                    Modifier.draggable(
                        interactionSource = dragInteractionSource,
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            val newOffsetY = thumbOffsetY + delta
                            thumbOffsetY = newOffsetY.coerceIn(
                                trackBounds.minThumbOffsetY,
                                trackBounds.maxThumbOffsetY,
                            )
                        },
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (dragEnabled) {
                    Modifier.systemGestureExclusion()
                } else {
                    Modifier
                },
            )
            .height(ThumbLength)
            .padding(end = endContentPadding)
            .width(ThumbThickness)
            .graphicsLayer { this.alpha = alpha.value }
            .background(color = thumbColor, shape = ThumbShape),
    )
}

object Scroller {
    const val STICKY_HEADER_KEY_PREFIX = "sticky:"
}

private val ThumbLength = 48.dp
private val ThumbThickness = 12.dp
private val ThumbShape = RoundedCornerShape(ThumbThickness / 2)
private val FadeOutAnimationSpec = tween<Float>(
    durationMillis = ViewConfiguration.getScrollBarFadeDuration(),
    delayMillis = 2000,
)
private val ImmediateFadeOutAnimationSpec = tween<Float>(
    durationMillis = ViewConfiguration.getScrollBarFadeDuration(),
)
