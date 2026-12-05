package eu.kanade.presentation.library.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.theme.AuroraTheme
import eu.kanade.presentation.theme.resolveAuroraBorderColor
import eu.kanade.presentation.theme.resolveAuroraControlContainerColor
import tachiyomi.domain.entries.EntryCover
import tachiyomi.presentation.core.components.BadgeGroup
import tachiyomi.presentation.core.util.LocalAppHaptics
import tachiyomi.presentation.core.util.plus
import kotlin.math.absoluteValue

private val STAGGERED_GRID_CONTENT_EXTRA_PADDING = PaddingValues(8.dp)
private val StaggeredCardShape = RoundedCornerShape(12.dp)
private val STAGGERED_RATIOS = floatArrayOf(0.66f, 0.78f, 0.58f, 0.86f, 0.71f)

@Composable
internal fun LazyLibraryStaggeredGrid(
    columns: Int,
    adaptiveMinCellDp: Int = 140,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    state: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    content: LazyStaggeredGridScope.() -> Unit,
) {
    val cells = if (columns <= 0) {
        StaggeredGridCells.Adaptive(adaptiveMinCellDp.dp)
    } else {
        StaggeredGridCells.Fixed(columns)
    }
    LazyVerticalStaggeredGrid(
        columns = cells,
        state = state,
        modifier = modifier,
        contentPadding = contentPadding + STAGGERED_GRID_CONTENT_EXTRA_PADDING,
        verticalItemSpacing = 8.dp,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

internal fun LazyStaggeredGridScope.staggeredGlobalSearchItem(
    searchQuery: String?,
    onGlobalSearchClicked: () -> Unit,
) {
    if (!searchQuery.isNullOrEmpty()) {
        item(
            span = StaggeredGridItemSpan.FullLine,
            contentType = "staggered_global_search_item",
        ) {
            GlobalSearchItem(
                searchQuery = searchQuery,
                onClick = onGlobalSearchClicked,
            )
        }
    }
}

@Composable
internal fun EntryStaggeredGridItem(
    itemId: Long,
    title: String,
    subtitle: String? = null,
    coverData: EntryCover,
    isSelected: Boolean,
    isPinned: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    customCover: (@Composable BoxScope.() -> Unit)? = null,
    badgeContent: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val appHaptics = LocalAppHaptics.current
    val colors = AuroraTheme.colors
    val isPanorama = LocalPanoramaCoverMode.current
    val ratio = if (isPanorama) {
        1.55f
    } else {
        STAGGERED_RATIOS[(itemId.absoluteValue % STAGGERED_RATIOS.size).toInt()]
    }
    val containerColor = resolveAuroraControlContainerColor(colors)
    val borderColor = if (isSelected) {
        colors.accent
    } else {
        resolveAuroraBorderColor(colors, emphasized = false)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(StaggeredCardShape)
            .background(containerColor, StaggeredCardShape)
            .border(BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor), StaggeredCardShape)
            .combinedClickable(
                onClick = {
                    appHaptics.tap()
                    onClick()
                },
                onLongClick = {
                    appHaptics.tap()
                    onLongClick()
                },
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio),
        ) {
            if (customCover != null) {
                customCover()
            } else {
                ItemCover.Book(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (isSelected) 0.76f else 1f),
                    data = coverData,
                    overrideRatio = ratio,
                )
            }
            if (badgeContent != null) {
                BadgeGroup(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                    content = badgeContent,
                )
            }
            if (isPinned || isSelected) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isPinned) PinnedBadge()
                    if (isSelected) EntrySelectionCheckBadge()
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = if (isSelected) colors.accent else colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
