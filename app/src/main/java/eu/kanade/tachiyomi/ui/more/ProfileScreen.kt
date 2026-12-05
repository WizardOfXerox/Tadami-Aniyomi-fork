package eu.kanade.tachiyomi.ui.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.UserProfilePreferences
import eu.kanade.presentation.achievement.components.AchievementIcon
import eu.kanade.presentation.achievement.screen.AchievementScreenVoyager
import eu.kanade.presentation.components.AuroraBackground
import eu.kanade.presentation.components.resolveActiveAuraPalette
import eu.kanade.presentation.more.FeaturedAchievementBadge
import eu.kanade.presentation.more.ProfileAvatarWithFrame
import eu.kanade.presentation.more.ProfileFlexShareSheet
import eu.kanade.presentation.more.ProfileShowcaseData
import eu.kanade.presentation.more.achievementRarityColor
import eu.kanade.presentation.more.formatLevelRankLabel
import eu.kanade.presentation.more.resolveAuroraMoreCardBorderColor
import eu.kanade.presentation.more.resolveAuroraMoreCardContainerColor
import eu.kanade.presentation.more.resolveAuroraMoreSwitchColors
import eu.kanade.presentation.more.selectFeaturedAchievements
import eu.kanade.presentation.more.settings.AuroraTopBarIconButton
import eu.kanade.presentation.more.settings.AuroraTopBarTitleText
import eu.kanade.presentation.more.settings.auroraCardStyle
import eu.kanade.presentation.more.settings.screen.SettingsTreasuryScreen
import eu.kanade.presentation.theme.AuroraTheme
import eu.kanade.tachiyomi.ui.home.NicknameColorPreset
import eu.kanade.tachiyomi.ui.home.NicknameEffectPreset
import eu.kanade.tachiyomi.ui.home.NicknameFontPreset
import eu.kanade.tachiyomi.ui.home.NicknameStyle
import eu.kanade.tachiyomi.ui.home.StyledNicknameText
import eu.kanade.tachiyomi.ui.home.homeProfileTitleDisplayName
import eu.kanade.tachiyomi.ui.stats.StatsTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.data.achievement.UnlockableManager
import tachiyomi.data.achievement.UserProfileManager
import tachiyomi.data.achievement.handler.PointsManager
import tachiyomi.domain.achievement.model.DayActivity
import tachiyomi.domain.achievement.model.MonthStats
import tachiyomi.domain.achievement.model.UserPoints
import tachiyomi.domain.achievement.model.UserProfile
import tachiyomi.domain.achievement.repository.AchievementRepository
import tachiyomi.domain.achievement.repository.ActivityDataRepository
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.novel.interactor.GetLibraryNovel
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.LocalDate

private val ProfileCardShape = RoundedCornerShape(22.dp)
private val ProfileTileShape = RoundedCornerShape(18.dp)
private val ProfilePillShape = RoundedCornerShape(999.dp)

internal fun calculateActiveStreakDays(
    activities: List<DayActivity>,
    today: LocalDate = LocalDate.now(),
): Int {
    if (activities.isEmpty()) return 0
    val activeDates = activities
        .asSequence()
        .filter { it.level > 0 }
        .map { it.date }
        .toHashSet()
    if (activeDates.isEmpty()) return 0

    var cursor = when {
        activeDates.contains(today) -> today
        activeDates.contains(today.minusDays(1)) -> today.minusDays(1)
        else -> return 0
    }
    var streak = 0
    while (activeDates.contains(cursor)) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}

data object ProfileScreen : Screen {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val colors = AuroraTheme.colors
        val snackbarHostState = remember { SnackbarHostState() }

        val userProfilePreferences = remember { Injekt.get<UserProfilePreferences>() }
        val basePreferences = remember { Injekt.get<BasePreferences>() }
        val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
        val uiPreferences = remember { Injekt.get<UiPreferences>() }

        val userProfileManager = remember { Injekt.get<UserProfileManager>() }
        val pointsManager = remember { Injekt.get<PointsManager>() }
        val achievementRepository = remember { Injekt.get<AchievementRepository>() }
        val unlockableManager = remember { Injekt.get<UnlockableManager>() }
        val activityDataRepository = remember { Injekt.get<ActivityDataRepository>() }
        val getLibraryManga = remember { Injekt.get<GetLibraryManga>() }
        val getLibraryAnime = remember { Injekt.get<GetLibraryAnime>() }
        val getLibraryNovel = remember { Injekt.get<GetLibraryNovel>() }

        val profileName by userProfilePreferences.name().collectAsState()
        val profileBio by userProfilePreferences.bio().collectAsState()
        val avatarUrl by userProfilePreferences.avatarUrl().collectAsState()
        val nicknameFontKey by userProfilePreferences.nicknameFont().collectAsState()
        val nicknameFontSize by userProfilePreferences.nicknameFontSize().collectAsState()
        val nicknameColorKey by userProfilePreferences.nicknameColor().collectAsState()
        val nicknameCustomColorHex by userProfilePreferences.nicknameCustomColorHex().collectAsState()
        val nicknameOutline by userProfilePreferences.nicknameOutline().collectAsState()
        val nicknameOutlineWidth by userProfilePreferences.nicknameOutlineWidth().collectAsState()
        val nicknameGlow by userProfilePreferences.nicknameGlow().collectAsState()
        val nicknameEffectKey by userProfilePreferences.nicknameEffect().collectAsState()
        val avatarFrameStyleKey by userProfilePreferences.avatarFrameStyle().collectAsState()
        val homeBadgeStyleKey by userProfilePreferences.homeBadgeStyle().collectAsState()
        val profileTitleKey by userProfilePreferences.profileTitle().collectAsState()

        val incognitoMode by basePreferences.incognitoMode().collectAsState()
        val downloadedOnly by basePreferences.downloadedOnly().collectAsState()
        val reelsIncognito by sourcePreferences.reelsIncognitoMode().collectAsState()
        val appTheme by uiPreferences.appTheme().collectAsState()
        val enabledAuras by uiPreferences.enabledAuras().collectAsState()

        val nicknameStyle = remember(
            nicknameFontKey,
            nicknameFontSize,
            nicknameColorKey,
            nicknameCustomColorHex,
            nicknameOutline,
            nicknameOutlineWidth,
            nicknameGlow,
            nicknameEffectKey,
        ) {
            NicknameStyle(
                font = NicknameFontPreset.fromKey(nicknameFontKey),
                fontSize = nicknameFontSize.coerceIn(18, 28),
                color = NicknameColorPreset.fromKey(nicknameColorKey),
                outline = nicknameOutline,
                outlineWidth = nicknameOutlineWidth,
                glow = nicknameGlow,
                effect = NicknameEffectPreset.fromKey(nicknameEffectKey),
                customColorHex = nicknameCustomColorHex,
            )
        }

        val userProfileState by userProfileManager.profile.collectAsState(initial = null)
        val userPoints by pointsManager.subscribeToPoints().collectAsState(initial = UserPoints())
        val unlockedUnlockables by unlockableManager.observeUnlockedUnlockables().collectAsState(
            initial = remember { unlockableManager.getUnlockedUnlockables() },
        )
        val allAchievements by achievementRepository.getAll().collectAsState(initial = emptyList())
        val allProgress by achievementRepository.getAllProgress().collectAsState(initial = emptyList())
        val yearActivity by activityDataRepository.getActivityData(days = 365).collectAsState(initial = emptyList())

        var mangaCount by remember { mutableIntStateOf(0) }
        var animeCount by remember { mutableIntStateOf(0) }
        var novelCount by remember { mutableIntStateOf(0) }
        var monthStats by remember {
            mutableStateOf(
                MonthStats(
                    chaptersRead = 0,
                    episodesWatched = 0,
                    timeInAppMinutes = 0,
                    achievementsUnlocked = 0,
                ),
            )
        }

        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                runCatching { userProfileManager.getCurrentProfile() }
                mangaCount = runCatching { getLibraryManga.await().distinctBy { it.id }.size }.getOrDefault(0)
                animeCount = runCatching { getLibraryAnime.await().distinctBy { it.id }.size }.getOrDefault(0)
                novelCount = runCatching { getLibraryNovel.await().distinctBy { it.id }.size }.getOrDefault(0)
                monthStats = runCatching { activityDataRepository.getCurrentMonthStats() }.getOrDefault(monthStats)
            }
        }

        val displayName = profileName.ifBlank { stringResource(AYMR.strings.profile_default_name) }
        val activeThemeLabel = appTheme.titleRes?.let { stringResource(it) } ?: "Default"
        val activeAuraPalette = remember(enabledAuras) { resolveActiveAuraPalette(enabledAuras) }
        val activeAuraLabel = activeAuraPalette?.titleRes?.let { stringResource(it) }
        val activeAuraColors = remember(activeAuraPalette, colors) {
            activeAuraPalette?.gradientColors?.takeIf { it.isNotEmpty() }
                ?: listOf(colors.accent, colors.accentVariant)
        }

        val effectiveProfile = userProfileState ?: UserProfile()
        val unlockedCount = remember(allProgress, userPoints, effectiveProfile) {
            val fromProgress = allProgress.count { it.isUnlocked }
            maxOf(fromProgress, userPoints.achievementsUnlocked, effectiveProfile.achievementsUnlocked)
        }
        val totalAchievements = remember(allAchievements, effectiveProfile) {
            maxOf(allAchievements.size, effectiveProfile.totalAchievements)
        }
        val featuredAchievements = remember(allAchievements, allProgress) {
            selectFeaturedAchievements(
                achievements = allAchievements,
                progressList = allProgress,
                limit = 6,
            )
        }
        val streakDays = remember(yearActivity) { calculateActiveStreakDays(yearActivity) }
        val cosmeticCount = unlockedUnlockables.size

        val showcaseData = remember(
            displayName,
            profileBio,
            avatarUrl,
            profileTitleKey,
            avatarFrameStyleKey,
            homeBadgeStyleKey,
            effectiveProfile,
            userPoints,
            mangaCount,
            animeCount,
            novelCount,
            streakDays,
            monthStats,
            unlockedCount,
            totalAchievements,
            cosmeticCount,
            activeThemeLabel,
            activeAuraLabel,
            activeAuraColors,
            incognitoMode,
            featuredAchievements,
        ) {
            ProfileShowcaseData(
                displayName = displayName,
                bio = profileBio,
                avatarUrl = avatarUrl,
                profileTitleKey = profileTitleKey,
                avatarFrameStyleKey = avatarFrameStyleKey,
                homeBadgeStyleKey = homeBadgeStyleKey,
                level = maxOf(effectiveProfile.level, userPoints.level, 1),
                currentXP = effectiveProfile.currentXP,
                xpToNextLevel = effectiveProfile.xpToNextLevel.coerceAtLeast(100),
                totalXP = effectiveProfile.totalXP,
                totalPoints = userPoints.totalPoints,
                mangaCount = mangaCount,
                animeCount = animeCount,
                novelCount = novelCount,
                streakDays = streakDays,
                monthlyChapters = monthStats.chaptersRead,
                monthlyEpisodes = monthStats.episodesWatched,
                monthlyMinutes = monthStats.timeInAppMinutes,
                unlockedAchievementsCount = unlockedCount,
                totalAchievementsCount = totalAchievements,
                earnedBadges = effectiveProfile.badges,
                earnedTitles = effectiveProfile.titles,
                unlockedCosmeticsCount = cosmeticCount,
                activeThemeLabel = activeThemeLabel,
                activeAuraLabel = activeAuraLabel,
                activeAuraColors = activeAuraColors,
                incognitoMode = incognitoMode,
                featuredAchievements = featuredAchievements,
            )
        }

        var showEditDialog by remember { mutableStateOf(false) }
        var showShareSheet by remember { mutableStateOf(false) }
        var editName by remember { mutableStateOf(profileName) }
        var editBio by remember { mutableStateOf(profileBio) }
        var editAvatar by remember { mutableStateOf(avatarUrl) }

        AuroraBackground(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AuroraTopBarIconButton(
                            onClick = { navigator.pop() },
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = null,
                            tint = colors.textPrimary,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            AuroraTopBarTitleText(
                                title = stringResource(AYMR.strings.profile_title),
                            )
                        }
                        AuroraTopBarIconButton(
                            onClick = { showShareSheet = true },
                            icon = Icons.Outlined.Share,
                            contentDescription = stringResource(AYMR.strings.profile_export_card),
                            tint = colors.accent,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        AuroraTopBarIconButton(
                            onClick = {
                                editName = profileName
                                editBio = profileBio
                                editAvatar = avatarUrl
                                showEditDialog = true
                            },
                            icon = Icons.Outlined.Edit,
                            contentDescription = stringResource(AYMR.strings.profile_edit),
                            tint = colors.textPrimary,
                        )
                    }
                },
            ) { contentPadding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "hero_identity") {
                        ProfileHeroCard(
                            data = showcaseData,
                            nicknameStyle = nicknameStyle,
                            onExportClick = { showShareSheet = true },
                            onEditClick = {
                                editName = profileName
                                editBio = profileBio
                                editAvatar = avatarUrl
                                showEditDialog = true
                            },
                        )
                    }

                    item(key = "bento_stats") {
                        ProfileBentoStatsGrid(
                            data = showcaseData,
                            onOpenAchievements = { navigator.push(AchievementScreenVoyager) },
                            onOpenStats = { navigator.push(StatsTab) },
                        )
                    }

                    item(key = "showcase_badges") {
                        ProfileShowcaseSection(
                            data = showcaseData,
                            onOpenAchievements = { navigator.push(AchievementScreenVoyager) },
                            onOpenTreasury = { navigator.push(SettingsTreasuryScreen) },
                            onOpenStats = { navigator.push(StatsTab) },
                        )
                    }

                    item(key = "export_banner") {
                        ProfileExportBannerCard(
                            data = showcaseData,
                            onExportClick = { showShareSheet = true },
                        )
                    }

                    item(key = "privacy_modes") {
                        ProfilePrivacySection(
                            incognitoMode = incognitoMode,
                            onIncognitoChange = { basePreferences.incognitoMode().set(it) },
                            reelsIncognito = reelsIncognito,
                            onReelsIncognitoChange = { sourcePreferences.reelsIncognitoMode().set(it) },
                            downloadedOnly = downloadedOnly,
                            onDownloadedOnlyChange = { basePreferences.downloadedOnly().set(it) },
                        )
                    }
                }
            }
        }

        if (showShareSheet) {
            ProfileFlexShareSheet(
                data = showcaseData,
                nicknameStyle = nicknameStyle,
                snackbarHostState = snackbarHostState,
                onDismiss = { showShareSheet = false },
            )
        }

        if (showEditDialog) {
            AlertDialog(
                onDismissRequest = { showEditDialog = false },
                confirmButton = {
                    TextButton(
                        onClick = {
                            userProfilePreferences.name().set(editName.trim())
                            userProfilePreferences.bio().set(editBio.trim())
                            userProfilePreferences.avatarUrl().set(editAvatar.trim())
                            showEditDialog = false
                        },
                    ) {
                        Text(stringResource(MR.strings.action_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEditDialog = false }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
                title = { Text(stringResource(AYMR.strings.profile_edit)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = editName,
                            onValueChange = { editName = it },
                            label = { Text(stringResource(AYMR.strings.profile_name_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editBio,
                            onValueChange = { editBio = it },
                            label = { Text(stringResource(AYMR.strings.profile_bio_label)) },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editAvatar,
                            onValueChange = { editAvatar = it },
                            label = { Text(stringResource(AYMR.strings.profile_avatar_url_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileHeroCard(
    data: ProfileShowcaseData,
    nicknameStyle: NicknameStyle,
    onExportClick: () -> Unit,
    onEditClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    val containerColor = resolveAuroraMoreCardContainerColor(colors)
    val borderColor = resolveAuroraMoreCardBorderColor(colors)
    val primaryAuraColor = data.activeAuraColors.firstOrNull() ?: colors.accent
    val secondaryAuraColor = data.activeAuraColors.getOrElse(1) { colors.accentVariant }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .auroraCardStyle(
                colors = colors,
                shape = ProfileCardShape,
                applyShadow = false,
                applyDarkShadow = false,
            ),
        shape = ProfileCardShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Subtle accent banner strip that adapts to equipped Theme / Aura without heavy blur
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                primaryAuraColor.copy(alpha = if (colors.isDark) 0.24f else 0.14f),
                                secondaryAuraColor.copy(alpha = if (colors.isDark) 0.14f else 0.08f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .padding(18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ProfileAvatarWithFrame(
                            name = data.displayName,
                            avatarUrl = data.avatarUrl,
                            incognito = data.incognitoMode,
                            avatarFrameStyleKey = data.avatarFrameStyleKey,
                            sizeDp = 76,
                            colors = colors,
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StyledNicknameText(
                                text = data.displayName,
                                nicknameStyle = nicknameStyle.copy(fontSize = nicknameStyle.fontSize.coerceIn(20, 26)),
                                badgeStyleKey = data.homeBadgeStyleKey,
                            )

                            val resolvedTitle = if (data.profileTitleKey != "none") {
                                homeProfileTitleDisplayName(data.profileTitleKey)
                            } else {
                                null
                            }
                            if (!resolvedTitle.isNullOrBlank()) {
                                Surface(
                                    shape = ProfilePillShape,
                                    color = colors.accent.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.42f)),
                                ) {
                                    Text(
                                        text = resolvedTitle,
                                        color = colors.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                    )
                                }
                            }

                            if (data.bio.isNotBlank()) {
                                Text(
                                    text = data.bio,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else if (data.incognitoMode) {
                                Text(
                                    text = stringResource(AYMR.strings.profile_incognito_active_banner),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accent,
                                )
                            }
                        }
                    }

                    // Active Theme / Aura / Cosmetics identity strip
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ProfileChipTag(
                            label = data.activeThemeLabel,
                            tint = colors.accent,
                        )
                        if (!data.activeAuraLabel.isNullOrBlank()) {
                            ProfileChipTag(
                                label = data.activeAuraLabel,
                                tint = primaryAuraColor,
                            )
                        }
                        if (data.unlockedCosmeticsCount > 0) {
                            ProfileChipTag(
                                label = stringResource(AYMR.strings.profile_cosmetics_count, data.unlockedCosmeticsCount),
                                tint = colors.progressCyan,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Level & XP Progress Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            AYMR.strings.profile_rank_level,
                            data.level,
                            formatLevelRankLabel(data.level),
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(
                            AYMR.strings.profile_xp_progress,
                            data.currentXP,
                            data.xpToNextLevel,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                LinearProgressIndicator(
                    progress = { data.levelProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(ProfilePillShape),
                    color = colors.accent,
                    trackColor = if (colors.isDark) {
                        Color.White.copy(alpha = 0.09f)
                    } else {
                        Color.Black.copy(alpha = 0.08f)
                    },
                )

                Text(
                    text = stringResource(
                        AYMR.strings.profile_total_xp_pts,
                        data.totalXP,
                        data.totalPoints,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onExportClick,
                        modifier = Modifier.weight(1f),
                        shape = ProfilePillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.textOnAccent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(AYMR.strings.profile_export_card),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }

                    OutlinedButton(
                        onClick = onEditClick,
                        shape = ProfilePillShape,
                        border = BorderStroke(1.dp, borderColor),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(AYMR.strings.profile_edit),
                            color = colors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileBentoStatsGrid(
    data: ProfileShowcaseData,
    onOpenAchievements: () -> Unit,
    onOpenStats: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ProfileStatTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.CollectionsBookmark,
                label = stringResource(AYMR.strings.profile_stat_library),
                value = data.totalLibraryCount.toString(),
                subtitle = stringResource(
                    AYMR.strings.profile_stats_summary,
                    data.mangaCount,
                    data.animeCount,
                    data.novelCount,
                ),
                tint = colors.accent,
                onClick = onOpenStats,
            )
            ProfileStatTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.LocalFireDepartment,
                label = stringResource(AYMR.strings.profile_stat_streak),
                value = stringResource(AYMR.strings.profile_streak_days, data.streakDays),
                subtitle = if (data.incognitoMode) {
                    stringResource(AYMR.strings.profile_incognito_active_banner)
                } else {
                    stringResource(AYMR.strings.profile_cosmetics_count, data.unlockedCosmeticsCount)
                },
                tint = Color(0xFFFB923C),
                onClick = onOpenStats,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val monthlyValue = "${data.monthlyChapters}c · ${data.monthlyEpisodes}e"
            ProfileStatTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.Timeline,
                label = stringResource(AYMR.strings.profile_stat_monthly),
                value = monthlyValue,
                subtitle = stringResource(
                    AYMR.strings.profile_monthly_activity,
                    data.monthlyChapters,
                    data.monthlyEpisodes,
                    data.monthlyMinutes,
                ),
                tint = colors.progressCyan,
                onClick = onOpenStats,
            )
            ProfileStatTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.EmojiEvents,
                label = stringResource(AYMR.strings.profile_stat_badges),
                value = stringResource(
                    AYMR.strings.profile_achievements_progress,
                    data.unlockedAchievementsCount,
                    data.totalAchievementsCount,
                ),
                subtitle = stringResource(AYMR.strings.profile_view_all),
                tint = Color(0xFFFFD36E),
                onClick = onOpenAchievements,
            )
        }
    }
}

@Composable
private fun ProfileStatTile(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Surface(
        modifier = modifier
            .auroraCardStyle(
                colors = colors,
                shape = ProfileTileShape,
                applyShadow = false,
                applyDarkShadow = false,
            )
            .clip(ProfileTileShape)
            .clickable(onClick = onClick),
        shape = ProfileTileShape,
        color = resolveAuroraMoreCardContainerColor(colors),
        border = BorderStroke(1.dp, resolveAuroraMoreCardBorderColor(colors)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileShowcaseSection(
    data: ProfileShowcaseData,
    onOpenAchievements: () -> Unit,
    onOpenTreasury: () -> Unit,
    onOpenStats: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .auroraCardStyle(
                colors = colors,
                shape = ProfileCardShape,
                applyShadow = false,
                applyDarkShadow = false,
            ),
        shape = ProfileCardShape,
        color = resolveAuroraMoreCardContainerColor(colors),
        border = BorderStroke(1.dp, resolveAuroraMoreCardBorderColor(colors)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EmojiEvents,
                        contentDescription = null,
                        tint = Color(0xFFFFD36E),
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(AYMR.strings.profile_showcase_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                }

                Text(
                    text = stringResource(AYMR.strings.profile_view_all),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                    modifier = Modifier
                        .clip(ProfilePillShape)
                        .clickable(onClick = onOpenAchievements)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            if (data.featuredAchievements.isEmpty()) {
                Text(
                    text = stringResource(AYMR.strings.profile_empty_achievements),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 3,
                ) {
                    data.featuredAchievements.forEach { badge ->
                        FeaturedBadgeTile(
                            badge = badge,
                            modifier = Modifier.weight(1f, fill = false),
                            onClick = onOpenAchievements,
                        )
                    }
                }
            }

            val combinedTags = remember(data.earnedTitles, data.earnedBadges) {
                (data.earnedTitles + data.earnedBadges).distinct().take(8)
            }
            if (combinedTags.isNotEmpty()) {
                Text(
                    text = stringResource(AYMR.strings.profile_unlocked_badges_section),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    combinedTags.forEach { tag ->
                        ProfileChipTag(
                            label = tag,
                            tint = colors.accent,
                        )
                    }
                }
            }

            // Quick Action Pills -> Achievements / Treasury / Statistics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickNavPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Outlined.EmojiEvents,
                    label = stringResource(AYMR.strings.profile_open_achievements),
                    onClick = onOpenAchievements,
                )
                QuickNavPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Outlined.AutoAwesome,
                    label = stringResource(AYMR.strings.profile_open_treasury),
                    onClick = onOpenTreasury,
                )
                QuickNavPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Outlined.QueryStats,
                    label = stringResource(AYMR.strings.profile_open_stats),
                    onClick = onOpenStats,
                )
            }
        }
    }
}

@Composable
private fun FeaturedBadgeTile(
    badge: FeaturedAchievementBadge,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    val rarityColor = achievementRarityColor(badge.rarity)
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = rarityColor.copy(alpha = if (colors.isDark) 0.12f else 0.09f),
        border = BorderStroke(1.dp, rarityColor.copy(alpha = 0.36f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AchievementIcon(
                icon = badge.badgeIcon,
                isUnlocked = true,
                size = 38.dp,
            )
            Text(
                text = badge.title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "+${badge.points} XP",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = rarityColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuickNavPill(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Surface(
        modifier = modifier
            .clip(ProfilePillShape)
            .clickable(onClick = onClick),
        shape = ProfilePillShape,
        color = if (colors.isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, resolveAuroraMoreCardBorderColor(colors)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProfileExportBannerCard(
    data: ProfileShowcaseData,
    onExportClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    val primaryAura = data.activeAuraColors.firstOrNull() ?: colors.accent
    val secondaryAura = data.activeAuraColors.getOrElse(1) { colors.accentVariant }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .auroraCardStyle(
                colors = colors,
                shape = ProfileCardShape,
                applyShadow = false,
                applyDarkShadow = false,
            )
            .clip(ProfileCardShape)
            .clickable(onClick = onExportClick),
        shape = ProfileCardShape,
        color = resolveAuroraMoreCardContainerColor(colors),
        border = BorderStroke(1.dp, primaryAura.copy(alpha = 0.42f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            primaryAura.copy(alpha = if (colors.isDark) 0.22f else 0.12f),
                            secondaryAura.copy(alpha = if (colors.isDark) 0.14f else 0.07f),
                        ),
                    ),
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = null,
                    tint = colors.accent,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(AYMR.strings.profile_export_card_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(AYMR.strings.profile_export_card_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun ProfilePrivacySection(
    incognitoMode: Boolean,
    onIncognitoChange: (Boolean) -> Unit,
    reelsIncognito: Boolean,
    onReelsIncognitoChange: (Boolean) -> Unit,
    downloadedOnly: Boolean,
    onDownloadedOnlyChange: (Boolean) -> Unit,
) {
    val colors = AuroraTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .auroraCardStyle(
                colors = colors,
                shape = ProfileCardShape,
                applyShadow = false,
                applyDarkShadow = false,
            ),
        shape = ProfileCardShape,
        color = resolveAuroraMoreCardContainerColor(colors),
        border = BorderStroke(1.dp, resolveAuroraMoreCardBorderColor(colors)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(AYMR.strings.profile_privacy_section),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = colors.accent,
                modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
            )
            ProfileSwitchRow(
                icon = Icons.Outlined.VisibilityOff,
                title = stringResource(MR.strings.pref_incognito_mode),
                subtitle = stringResource(AYMR.strings.pref_incognito_mode_summary),
                checked = incognitoMode,
                onCheckedChange = onIncognitoChange,
            )
            HorizontalDivider(color = colors.divider.copy(alpha = 0.45f))
            ProfileSwitchRow(
                icon = Icons.Outlined.VisibilityOff,
                title = stringResource(MR.strings.reels_incognito),
                subtitle = null,
                checked = reelsIncognito,
                onCheckedChange = onReelsIncognitoChange,
            )
            HorizontalDivider(color = colors.divider.copy(alpha = 0.45f))
            ProfileSwitchRow(
                icon = Icons.Outlined.DownloadDone,
                title = stringResource(MR.strings.label_downloaded_only),
                subtitle = stringResource(MR.strings.downloaded_only_summary),
                checked = downloadedOnly,
                onCheckedChange = onDownloadedOnlyChange,
            )
        }
    }
}

@Composable
private fun ProfileSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = AuroraTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = resolveAuroraMoreSwitchColors(colors, colors.accent),
        )
    }
}

@Composable
private fun ProfileChipTag(
    label: String,
    tint: Color,
) {
    val colors = AuroraTheme.colors
    Surface(
        shape = ProfilePillShape,
        color = tint.copy(alpha = if (colors.isDark) 0.14f else 0.11f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.34f)),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (colors.isDark) colors.textPrimary else tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun MoreProfileQuickCard(
    incognitoMode: Boolean,
    onToggleIncognito: (Boolean) -> Unit,
    onOpenProfile: () -> Unit,
    modifier: Modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
) {
    val colors = AuroraTheme.colors
    val userProfilePreferences = remember { Injekt.get<UserProfilePreferences>() }
    val userProfileManager = remember { Injekt.get<UserProfileManager>() }

    val name by userProfilePreferences.name().collectAsState()
    val avatarUrl by userProfilePreferences.avatarUrl().collectAsState()
    val avatarFrameStyleKey by userProfilePreferences.avatarFrameStyle().collectAsState()
    val homeBadgeStyleKey by userProfilePreferences.homeBadgeStyle().collectAsState()
    val profileTitleKey by userProfilePreferences.profileTitle().collectAsState()
    val nicknameFontKey by userProfilePreferences.nicknameFont().collectAsState()
    val nicknameColorKey by userProfilePreferences.nicknameColor().collectAsState()
    val nicknameCustomColorHex by userProfilePreferences.nicknameCustomColorHex().collectAsState()
    val nicknameOutline by userProfilePreferences.nicknameOutline().collectAsState()
    val nicknameOutlineWidth by userProfilePreferences.nicknameOutlineWidth().collectAsState()
    val nicknameGlow by userProfilePreferences.nicknameGlow().collectAsState()
    val nicknameEffectKey by userProfilePreferences.nicknameEffect().collectAsState()

    val profileState by userProfileManager.profile.collectAsState(initial = null)
    val level = (profileState?.level ?: 1).coerceAtLeast(1)

    val displayName = name.ifBlank { stringResource(AYMR.strings.profile_default_name) }
    val resolvedHonorTitle = if (profileTitleKey != "none") {
        homeProfileTitleDisplayName(profileTitleKey)
    } else {
        null
    }

    val quickNicknameStyle = remember(
        nicknameFontKey,
        nicknameColorKey,
        nicknameCustomColorHex,
        nicknameOutline,
        nicknameOutlineWidth,
        nicknameGlow,
        nicknameEffectKey,
    ) {
        NicknameStyle(
            font = NicknameFontPreset.fromKey(nicknameFontKey),
            fontSize = 18,
            color = NicknameColorPreset.fromKey(nicknameColorKey),
            outline = nicknameOutline,
            outlineWidth = nicknameOutlineWidth,
            glow = nicknameGlow,
            effect = NicknameEffectPreset.fromKey(nicknameEffectKey),
            customColorHex = nicknameCustomColorHex,
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .auroraCardStyle(
                colors = colors,
                shape = RoundedCornerShape(18.dp),
                applyShadow = false,
                applyDarkShadow = false,
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenProfile),
        shape = RoundedCornerShape(18.dp),
        color = resolveAuroraMoreCardContainerColor(colors),
        border = BorderStroke(1.dp, resolveAuroraMoreCardBorderColor(colors)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            colors.accent.copy(alpha = if (colors.isDark) 0.14f else 0.08f),
                            Color.Transparent,
                        ),
                    ),
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProfileAvatarWithFrame(
                name = displayName,
                avatarUrl = avatarUrl,
                incognito = incognitoMode,
                avatarFrameStyleKey = avatarFrameStyleKey,
                sizeDp = 50,
                colors = colors,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                StyledNicknameText(
                    text = displayName,
                    nicknameStyle = quickNicknameStyle,
                    badgeStyleKey = homeBadgeStyleKey,
                )
                Text(
                    text = when {
                        incognitoMode -> stringResource(AYMR.strings.profile_incognito_active_banner)
                        !resolvedHonorTitle.isNullOrBlank() -> "LV $level · $resolvedHonorTitle"
                        else -> stringResource(
                            AYMR.strings.profile_rank_level,
                            level,
                            formatLevelRankLabel(level),
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (incognitoMode) colors.accent else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                modifier = Modifier
                    .clip(ProfilePillShape)
                    .clickable { onToggleIncognito(!incognitoMode) },
                shape = ProfilePillShape,
                color = if (incognitoMode) {
                    colors.accent.copy(alpha = 0.22f)
                } else if (colors.isDark) {
                    Color.White.copy(alpha = 0.06f)
                } else {
                    Color.Black.copy(alpha = 0.05f)
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (incognitoMode) {
                        colors.accent.copy(alpha = 0.55f)
                    } else {
                        resolveAuroraMoreCardBorderColor(colors)
                    },
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VisibilityOff,
                        contentDescription = null,
                        tint = if (incognitoMode) colors.accent else colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(AYMR.strings.profile_incognito_toggle),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (incognitoMode) colors.accent else colors.textPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
