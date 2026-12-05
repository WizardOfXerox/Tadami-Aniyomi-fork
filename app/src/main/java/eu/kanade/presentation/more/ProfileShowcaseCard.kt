package eu.kanade.presentation.more

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import eu.kanade.presentation.achievement.components.AchievementIcon
import eu.kanade.presentation.theme.AuroraColors
import eu.kanade.presentation.theme.AuroraTheme
import eu.kanade.tachiyomi.ui.home.NicknameStyle
import eu.kanade.tachiyomi.ui.home.StyledNicknameText
import eu.kanade.tachiyomi.ui.home.components.AvatarFrameDecorations
import eu.kanade.tachiyomi.ui.home.components.avatarGlitch
import eu.kanade.tachiyomi.ui.home.homeProfileTitleDisplayName
import eu.kanade.tachiyomi.util.storage.cacheImageDir
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.toShareIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.data.achievement.handler.AchievementHandler
import tachiyomi.domain.achievement.model.Achievement
import tachiyomi.domain.achievement.model.AchievementEvent
import tachiyomi.domain.achievement.model.AchievementProgress
import tachiyomi.domain.achievement.model.AchievementRarity
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.FileOutputStream

internal enum class ProfileFlexCardStyle {
    AURORA_GLASS,
    NEON_CONTOUR,
    CLEAN_INK,
}

@Immutable
internal data class FeaturedAchievementBadge(
    val id: String,
    val title: String,
    val rarity: AchievementRarity,
    val badgeIcon: String?,
    val points: Int,
)

@Immutable
internal data class ProfileShowcaseData(
    val displayName: String,
    val bio: String,
    val avatarUrl: String,
    val profileTitleKey: String,
    val avatarFrameStyleKey: String,
    val homeBadgeStyleKey: String,
    val level: Int,
    val currentXP: Int,
    val xpToNextLevel: Int,
    val totalXP: Int,
    val totalPoints: Int,
    val mangaCount: Int,
    val animeCount: Int,
    val novelCount: Int,
    val streakDays: Int,
    val monthlyChapters: Int,
    val monthlyEpisodes: Int,
    val monthlyMinutes: Int,
    val unlockedAchievementsCount: Int,
    val totalAchievementsCount: Int,
    val earnedBadges: List<String>,
    val earnedTitles: List<String>,
    val unlockedCosmeticsCount: Int,
    val activeThemeLabel: String,
    val activeAuraLabel: String?,
    val activeAuraColors: List<Color>,
    val incognitoMode: Boolean,
    val featuredAchievements: List<FeaturedAchievementBadge>,
) {
    val totalLibraryCount: Int
        get() = mangaCount + animeCount + novelCount

    val levelProgress: Float
        get() = if (xpToNextLevel > 0) {
            (currentXP.toFloat() / xpToNextLevel.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

internal fun selectFeaturedAchievements(
    achievements: List<Achievement>,
    progressList: List<AchievementProgress>,
    limit: Int = 6,
): List<FeaturedAchievementBadge> {
    if (limit <= 0 || achievements.isEmpty() || progressList.isEmpty()) return emptyList()
    val byId = achievements.associateBy { it.id }
    return progressList
        .asSequence()
        .filter { it.isUnlocked }
        .mapNotNull { progress ->
            val achievement = byId[progress.achievementId] ?: return@mapNotNull null
            Triple(achievement, progress.unlockedAt ?: progress.lastUpdated, progress)
        }
        .sortedWith(
            compareByDescending<Triple<Achievement, Long, AchievementProgress>> { it.first.rarity.ordinal }
                .thenByDescending { it.first.points }
                .thenByDescending { it.second }
                .thenBy { it.first.title },
        )
        .take(limit)
        .map { (achievement, _, _) ->
            FeaturedAchievementBadge(
                id = achievement.id,
                title = achievement.title,
                rarity = achievement.rarity,
                badgeIcon = achievement.badgeIcon,
                points = achievement.points,
            )
        }
        .toList()
}

internal fun formatLevelRankLabel(level: Int): String = when {
    level >= 100 -> "Legend"
    level >= 50 -> "Master"
    level >= 25 -> "Expert"
    level >= 10 -> "Veteran"
    level >= 5 -> "Adept"
    else -> "Initiate"
}

internal fun achievementRarityColor(rarity: AchievementRarity): Color = when (rarity) {
    AchievementRarity.MYTHIC -> Color(0xFFFF4D6D)
    AchievementRarity.LEGENDARY -> Color(0xFFFFD36E)
    AchievementRarity.EPIC -> Color(0xFFB36BFF)
    AchievementRarity.RARE -> Color(0xFF5DE7D8)
    AchievementRarity.UNCOMMON -> Color(0xFF4ADE80)
    AchievementRarity.COMMON -> Color(0xFF94A3B8)
}

@Composable
internal fun ProfileAvatarWithFrame(
    name: String,
    avatarUrl: String,
    incognito: Boolean,
    avatarFrameStyleKey: String,
    sizeDp: Int,
    colors: AuroraColors = AuroraTheme.colors,
) {
    Box(
        modifier = Modifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        val innerModifier = Modifier
            .fillMaxSize()
            .then(if (avatarFrameStyleKey != "none") Modifier.padding(3.dp) else Modifier)
            .clip(CircleShape)
            .avatarGlitch(avatarFrameStyleKey)
            .background(
                if (incognito) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                },
            )
            .border(
                width = 1.5.dp,
                brush = Brush.linearGradient(
                    listOf(colors.accent.copy(alpha = 0.85f), colors.accentVariant.copy(alpha = 0.65f)),
                ),
                shape = CircleShape,
            )

        Box(
            modifier = innerModifier,
            contentAlignment = Alignment.Center,
        ) {
            if (incognito) {
                Icon(
                    imageVector = Icons.Outlined.VisibilityOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size((sizeDp * 0.42f).dp),
                )
            } else if (avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val initial = name.firstOrNull()?.uppercaseChar()?.toString()
                if (initial != null) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = (sizeDp * 0.36f).sp,
                        fontWeight = FontWeight.Black,
                        color = colors.accent,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size((sizeDp * 0.44f).dp),
                    )
                }
            }
        }

        if (!incognito && avatarFrameStyleKey != "none") {
            AvatarFrameDecorations(
                styleKey = avatarFrameStyleKey,
                accentColor = colors.accent,
            )
        }
    }
}

private const val PROFILE_CARD_WIDTH_PX = 1080
private const val PROFILE_CARD_HEIGHT_PX = 1350
private const val PROFILE_CARD_PREVIEW_RATIO = 0.8f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileFlexShareSheet(
    data: ProfileShowcaseData,
    nicknameStyle: NicknameStyle,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AuroraTheme.colors
    val achievementHandler = remember { Injekt.get<AchievementHandler>() }
    var cardStyle by remember { mutableStateOf(ProfileFlexCardStyle.AURORA_GLASS) }
    var busy by remember { mutableStateOf(false) }

    val graphicsLayer = rememberGraphicsLayer()
    val sheetContainer = when {
        colors.isEInk -> MaterialTheme.colorScheme.surfaceContainerHigh
        colors.isDark -> Color(0xFF0E121B).copy(alpha = 0.96f)
        else -> Color.White.copy(alpha = 0.96f)
    }

    val savedMessage = stringResource(AYMR.strings.profile_saved_to_gallery)
    val failedMessage = stringResource(AYMR.strings.profile_export_failed)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = sheetContainer,
        contentColor = colors.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(AYMR.strings.profile_export_card_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )

            // Scaled live preview of the 4:5 flex card.
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .aspectRatio(PROFILE_CARD_PREVIEW_RATIO)
                    .clip(RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val baseDensity = LocalDensity.current.density
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = (baseDensity * 0.82f).coerceIn(1.5f, 2.75f),
                        fontScale = 1f,
                    ),
                ) {
                    ProfileShowcaseCardCanvas(
                        data = data,
                        nicknameStyle = nicknameStyle.copy(fontSize = nicknameStyle.fontSize.coerceIn(16, 22)),
                        cardStyle = cardStyle,
                        colors = colors,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Hidden offscreen capture node sized cleanly to 1080x1350px (360x450dp at density=3).
            Box(modifier = Modifier.size(0.dp)) {
                CompositionLocalProvider(LocalDensity provides Density(density = 3f, fontScale = 1f)) {
                    Box(
                        modifier = Modifier
                            .drawWithContent {
                                graphicsLayer.record {
                                    this@drawWithContent.drawContent()
                                }
                            }
                            .requiredSize(
                                with(LocalDensity.current) { PROFILE_CARD_WIDTH_PX.toDp() },
                                with(LocalDensity.current) { PROFILE_CARD_HEIGHT_PX.toDp() },
                            ),
                    ) {
                        ProfileShowcaseCardCanvas(
                            data = data,
                            nicknameStyle = nicknameStyle.copy(fontSize = nicknameStyle.fontSize.coerceIn(18, 26)),
                            cardStyle = cardStyle,
                            colors = colors,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // Style picker segmented pill.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (colors.isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ProfileFlexCardStyle.entries.forEach { entry ->
                    val selected = entry == cardStyle
                    val label = when (entry) {
                        ProfileFlexCardStyle.AURORA_GLASS -> stringResource(AYMR.strings.profile_card_style_aurora)
                        ProfileFlexCardStyle.NEON_CONTOUR -> stringResource(AYMR.strings.profile_card_style_cyber)
                        ProfileFlexCardStyle.CLEAN_INK -> stringResource(AYMR.strings.profile_card_style_minimal)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                brush = if (selected) {
                                    Brush.horizontalGradient(listOf(colors.accent, colors.accentVariant))
                                } else {
                                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                },
                                shape = RoundedCornerShape(999.dp),
                            )
                            .clickable { cardStyle = entry }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) colors.textOnAccent else colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Action row: Save PNG & Share PNG.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = {
                        if (busy) return@Surface
                        scope.launch {
                            busy = true
                            val saved = saveProfileCardToGallery(context) {
                                runCatching {
                                    withFrameNanos { }
                                    graphicsLayer.toImageBitmap()
                                }.getOrNull()
                            }
                            if (saved) {
                                achievementHandler.trackFeatureUsed(AchievementEvent.Feature.PROFILE_EXPORT)
                            }
                            busy = false
                            onDismiss()
                            snackbarHostState.showSnackbar(if (saved) savedMessage else failedMessage)
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(999.dp),
                    color = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f),
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(AYMR.strings.profile_save_image),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                    }
                }

                Surface(
                    onClick = {
                        if (busy) return@Surface
                        scope.launch {
                            busy = true
                            val shared = shareProfileCardAsPng(context) {
                                runCatching {
                                    withFrameNanos { }
                                    graphicsLayer.toImageBitmap()
                                }.getOrNull()
                            }
                            if (shared) {
                                achievementHandler.trackFeatureUsed(AchievementEvent.Feature.PROFILE_EXPORT)
                            }
                            busy = false
                            if (shared) {
                                onDismiss()
                            } else {
                                snackbarHostState.showSnackbar(failedMessage)
                            }
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(999.dp),
                    color = colors.accent,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = null,
                            tint = colors.textOnAccent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(MR.strings.action_share),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.textOnAccent,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileShowcaseCardCanvas(
    data: ProfileShowcaseData,
    nicknameStyle: NicknameStyle,
    cardStyle: ProfileFlexCardStyle,
    colors: AuroraColors,
    modifier: Modifier = Modifier,
) {
    val auraPaletteColors = data.activeAuraColors.takeIf { it.size >= 2 }
        ?: listOf(colors.accent, colors.accentVariant, colors.glowEffect)

    val containerBg: Brush
    val borderBrush: Brush
    val textPrimary: Color
    val textMuted: Color
    val tileSurface: Color
    val pillAccent: Color

    when (cardStyle) {
        ProfileFlexCardStyle.AURORA_GLASS -> {
            containerBg = Brush.linearGradient(
                listOf(
                    Color(0xFF0C1020),
                    Color(0xFF131A2E),
                    Color(0xFF0A0D18),
                ),
            )
            borderBrush = Brush.linearGradient(auraPaletteColors)
            textPrimary = Color(0xFFF8FAFC)
            textMuted = Color(0xFF94A3B8)
            tileSurface = Color.White.copy(alpha = 0.06f)
            pillAccent = colors.accent
        }
        ProfileFlexCardStyle.NEON_CONTOUR -> {
            containerBg = Brush.verticalGradient(
                listOf(
                    Color(0xFF080A12),
                    Color(0xFF101324),
                    Color(0xFF070910),
                ),
            )
            borderBrush = Brush.horizontalGradient(
                listOf(colors.progressCyan, colors.gradientPurple, colors.accent),
            )
            textPrimary = Color.White
            textMuted = Color(0xFFA5B4FC)
            tileSurface = Color(0xFF171D34).copy(alpha = 0.85f)
            pillAccent = colors.progressCyan
        }
        ProfileFlexCardStyle.CLEAN_INK -> {
            containerBg = Brush.verticalGradient(
                listOf(Color(0xFFFDFBF6), Color(0xFFF3EFE6)),
            )
            borderBrush = Brush.linearGradient(
                listOf(Color(0xFFCBD5E1), Color(0xFF94A3B8)),
            )
            textPrimary = Color(0xFF1E293B)
            textMuted = Color(0xFF64748B)
            tileSurface = Color(0xFFE2E8F0).copy(alpha = 0.65f)
            pillAccent = colors.accent
        }
    }

    val shape = RoundedCornerShape(22.dp)
    val rankLabel = remember(data.level) { formatLevelRankLabel(data.level) }

    Box(
        modifier = modifier
            .clip(shape)
            .background(containerBg)
            .border(width = 1.6.dp, brush = borderBrush, shape = shape)
            .padding(18.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar: brand pill + level rank badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillAccent.copy(alpha = 0.16f))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = pillAccent,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "TADAMI",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = pillAccent,
                        letterSpacing = 1.sp,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (data.streakDays > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFFF9F43).copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LocalFireDepartment,
                                contentDescription = null,
                                tint = Color(0xFFFF9F43),
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "${data.streakDays}d",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFFB86C),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Brush.horizontalGradient(listOf(colors.accent, colors.accentVariant)))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "Lv.${data.level} • $rankLabel",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.textOnAccent,
                        )
                    }
                }
            }

            // Identity section
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProfileAvatarWithFrame(
                    name = data.displayName,
                    avatarUrl = data.avatarUrl,
                    incognito = data.incognitoMode,
                    avatarFrameStyleKey = data.avatarFrameStyleKey,
                    sizeDp = 56,
                    colors = colors,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    StyledNicknameText(
                        text = data.displayName,
                        nicknameStyle = nicknameStyle,
                        badgeStyleKey = data.homeBadgeStyleKey,
                    )
                    if (data.profileTitleKey != "none") {
                        Text(
                            text = homeProfileTitleDisplayName(data.profileTitleKey),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = pillAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (data.bio.isNotBlank()) {
                        Text(
                            text = data.bio,
                            fontSize = 10.5.sp,
                            color = textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // XP Progress Bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(AYMR.strings.profile_xp_progress, data.currentXP, data.xpToNextLevel),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textMuted,
                    )
                    Text(
                        text = stringResource(AYMR.strings.profile_total_xp_pts, data.totalXP, data.totalPoints),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = pillAccent,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(tileSurface),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(data.levelProgress.coerceAtLeast(0.03f))
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Brush.horizontalGradient(listOf(pillAccent, colors.accentVariant))),
                    )
                }
            }

            // 2x2 Bento Stats Grid
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    FlexStatTile(
                        label = stringResource(AYMR.strings.profile_stat_library),
                        value = data.totalLibraryCount.toString(),
                        detail = stringResource(
                            AYMR.strings.profile_stats_summary,
                            data.mangaCount,
                            data.animeCount,
                            data.novelCount,
                        ),
                        tileSurface = tileSurface,
                        textPrimary = textPrimary,
                        textMuted = textMuted,
                        accent = pillAccent,
                        modifier = Modifier.weight(1f),
                    )
                    FlexStatTile(
                        label = stringResource(AYMR.strings.profile_stat_badges),
                        value = "${data.unlockedAchievementsCount}/${data.totalAchievementsCount}",
                        detail = stringResource(AYMR.strings.profile_cosmetics_count, data.unlockedCosmeticsCount),
                        tileSurface = tileSurface,
                        textPrimary = textPrimary,
                        textMuted = textMuted,
                        accent = Color(0xFFFFD36E),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    FlexStatTile(
                        label = stringResource(AYMR.strings.profile_stat_monthly),
                        value = "${data.monthlyChapters + data.monthlyEpisodes}",
                        detail = stringResource(
                            AYMR.strings.profile_monthly_activity,
                            data.monthlyChapters,
                            data.monthlyEpisodes,
                            data.monthlyMinutes,
                        ),
                        tileSurface = tileSurface,
                        textPrimary = textPrimary,
                        textMuted = textMuted,
                        accent = colors.accentVariant,
                        modifier = Modifier.weight(1f),
                    )
                    FlexStatTile(
                        label = stringResource(AYMR.strings.profile_cosmetics_label),
                        value = data.activeThemeLabel,
                        detail = data.activeAuraLabel ?: "Aura default",
                        tileSurface = tileSurface,
                        textPrimary = textPrimary,
                        textMuted = textMuted,
                        accent = pillAccent,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Featured Achievements Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tileSurface)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(AYMR.strings.profile_showcase_title),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = textPrimary,
                    )
                    Text(
                        text = stringResource(
                            AYMR.strings.profile_achievements_progress,
                            data.unlockedAchievementsCount,
                            data.totalAchievementsCount,
                        ),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = pillAccent,
                    )
                }

                if (data.featuredAchievements.isEmpty()) {
                    Text(
                        text = stringResource(AYMR.strings.profile_empty_achievements),
                        fontSize = 10.sp,
                        color = textMuted,
                        maxLines = 2,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        data.featuredAchievements.take(4).forEach { badge ->
                            val rarityColor = achievementRarityColor(badge.rarity)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(rarityColor.copy(alpha = 0.12f))
                                    .border(1.dp, rarityColor.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                AchievementIcon(
                                    icon = badge.badgeIcon,
                                    isUnlocked = true,
                                    size = 24.dp,
                                )
                                Text(
                                    text = badge.title,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (data.earnedBadges.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        data.earnedBadges.take(4).forEach { badgeLabel ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(pillAccent.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = badgeLabel,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = textPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlexStatTile(
    label: String,
    value: String,
    detail: String,
    tileSurface: Color,
    textPrimary: Color,
    textMuted: Color,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tileSurface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label.uppercase(),
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            letterSpacing = 0.5.sp,
            maxLines = 1,
        )
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Black,
            color = textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = detail,
            fontSize = 9.sp,
            color = textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal suspend fun shareProfileCardAsPng(
    context: Context,
    capture: suspend () -> ImageBitmap?,
): Boolean {
    val captured = capture() ?: return false
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val dir = context.cacheImageDir
            dir.deleteRecursively()
            dir.mkdirs()
            val target = File(dir, "tadami_profile_card_${System.currentTimeMillis()}.png")
            val bitmap = captured.asAndroidBitmap()
            target.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bitmap.recycle()
            target
        }.getOrNull()
    } ?: return false
    val uri = runCatching { file.getUriCompat(context) }.getOrNull() ?: return false
    return runCatching {
        context.startActivity(uri.toShareIntent(context, type = "image/png"))
    }.isSuccess
}

internal suspend fun saveProfileCardToGallery(
    context: Context,
    capture: suspend () -> ImageBitmap?,
): Boolean {
    val captured = capture() ?: return false
    return withContext(Dispatchers.IO) {
        val androidBitmap = captured.asAndroidBitmap()
        try {
            val filename = "tadami_profile_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Tadami")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
                val ok = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        androidBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } ?: false
                }.getOrDefault(false)
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                if (!ok) {
                    resolver.delete(uri, null, null)
                }
                ok
            } else {
                @Suppress("DEPRECATION")
                val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val folder = File(root, "Tadami").apply { mkdirs() }
                val target = File(folder, filename)
                FileOutputStream(target).use { out ->
                    androidBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            androidBitmap.recycle()
        }
    }
}
