package eu.kanade.presentation.reader

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.reader.components.AuroraReaderSheet
import eu.kanade.presentation.theme.AuroraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.LocalAppHaptics

/**
 * Modal full-chapter thumbnail grid allowing direct visual page jumps.
 */
@Composable
fun ReaderPagePreviewSheet(
    totalPages: Int,
    currentPage: Int,
    isRtl: Boolean,
    loadPreview: suspend (pageIndex: Int) -> Bitmap?,
    onPageSelected: (pageIndex: Int) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val safeTotal = totalPages.coerceAtLeast(0)
    val activeIndex = (currentPage - 1).coerceIn(0, (safeTotal - 1).coerceAtLeast(0))
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = activeIndex,
    )
    val pageIndices = remember(safeTotal, isRtl) {
        val indices = (0 until safeTotal).toList()
        if (isRtl) indices.reversed() else indices
    }

    LaunchedEffect(activeIndex, pageIndices) {
        val targetPos = pageIndices.indexOf(activeIndex)
        if (targetPos >= 0) {
            gridState.scrollToItem(targetPos)
        }
    }

    AuroraReaderSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(AYMR.strings.reader_page_preview_grid),
                    style = MaterialTheme.typography.titleLarge,
                    color = AuroraTheme.colors.textPrimary,
                )
                Text(
                    text = stringResource(AYMR.strings.reader_page_preview_count, safeTotal),
                    style = MaterialTheme.typography.labelLarge,
                    color = AuroraTheme.colors.textSecondary,
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 104.dp),
                state = gridState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    count = pageIndices.size,
                    key = { idx -> pageIndices[idx] },
                ) { gridPos ->
                    val pageIndex = pageIndices[gridPos]
                    ReaderPreviewGridTile(
                        pageIndex = pageIndex,
                        isSelected = pageIndex == activeIndex,
                        loadPreview = loadPreview,
                        onClick = {
                            onPageSelected(pageIndex)
                            onDismissRequest()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderPreviewGridTile(
    pageIndex: Int,
    isSelected: Boolean,
    loadPreview: suspend (Int) -> Bitmap?,
    onClick: () -> Unit,
) {
    val appHaptics = LocalAppHaptics.current
    val preview by produceState<Bitmap?>(initialValue = null, pageIndex, loadPreview) {
        value = withContext(Dispatchers.IO) { loadPreview(pageIndex) }
    }
    val imageBitmap = remember(preview) {
        preview?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    val colors = AuroraTheme.colors
    val shape = RoundedCornerShape(10.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.70f)
            .clip(shape)
            .clickable {
                appHaptics.tap()
                onClick()
            },
        shape = shape,
        color = colors.cardBackground,
        border = BorderStroke(
            width = if (isSelected) 2.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else colors.divider,
        ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.Center),
                    strokeWidth = 2.dp,
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = (pageIndex + 1).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                )
            }
        }
    }
}

/**
 * Compact horizontal page thumbnail strip displayed above the chapter navigator when bars are visible.
 */
@Composable
fun ReaderChapterFilmstrip(
    totalPages: Int,
    currentPage: Int,
    isRtl: Boolean,
    backgroundColor: Color,
    loadPreview: suspend (pageIndex: Int) -> Bitmap?,
    onPageSelected: (pageIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (totalPages <= 1) return

    val activeIndex = (currentPage - 1).coerceIn(0, totalPages - 1)
    val pageIndices = remember(totalPages, isRtl) {
        val list = (0 until totalPages).toList()
        if (isRtl) list.reversed() else list
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex, pageIndices) {
        val targetPos = pageIndices.indexOf(activeIndex)
        if (targetPos >= 0) {
            listState.animateScrollToItem((targetPos - 2).coerceAtLeast(0))
        }
    }

    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(backgroundColor)
            .padding(vertical = 6.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(
            count = pageIndices.size,
            key = { idx -> pageIndices[idx] },
        ) { pos ->
            val pageIndex = pageIndices[pos]
            val selected = pageIndex == activeIndex
            val bitmap by produceState<Bitmap?>(initialValue = null, pageIndex, loadPreview) {
                value = withContext(Dispatchers.IO) { loadPreview(pageIndex) }
            }
            val imageBitmap = remember(bitmap) {
                bitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
            }
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        width = if (selected) 2.dp else 0.5.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(6.dp),
                    )
                    .clickable { onPageSelected(pageIndex) },
                contentAlignment = Alignment.Center,
            ) {
                if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Text(
                    text = (pageIndex + 1).toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(vertical = 1.dp),
                )
            }
        }
    }
}
