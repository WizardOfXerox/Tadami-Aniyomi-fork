package eu.kanade.domain.achievement

import eu.kanade.domain.easteregg.aurora.AuroraUnlockRewarder
import eu.kanade.domain.ui.model.AppTheme
import kotlinx.coroutines.flow.first
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.achievement.UnlockableManager
import tachiyomi.data.achievement.UserProfileManager
import tachiyomi.data.achievement.handler.PointsManager
import tachiyomi.domain.achievement.model.Achievement
import tachiyomi.domain.achievement.model.AchievementProgress
import tachiyomi.domain.achievement.repository.AchievementRepository
import tachiyomi.domain.easteregg.crystal.CrystalCompletionResult
import tachiyomi.domain.easteregg.crystal.CrystalEligibilityReason
import tachiyomi.domain.easteregg.crystal.CrystalMemorialIds
import tachiyomi.domain.easteregg.crystal.CrystalMemorialRepository

/**
 * Coordinates unlocking and locking achievements, profile XP/counters,
 * Treasury unlockables, hidden themes, and Aurora/Crystal easter-egg rewards.
 */
class AchievementUnlockController(
    private val achievementRepository: AchievementRepository,
    private val unlockableManager: UnlockableManager,
    private val userProfileManager: UserProfileManager,
    private val pointsManager: PointsManager,
    private val crystalMemorialRepository: CrystalMemorialRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {

    suspend fun applyAchievementSelection(
        achievements: List<Achievement>,
        targetUnlockedIds: Set<String>,
    ) {
        val progressMap = achievementRepository.getAllProgress().first()
            .associateBy { it.achievementId }
        val currentlyUnlockedIds = progressMap.values
            .asSequence()
            .filter { it.isUnlocked }
            .map { it.achievementId }
            .toSet()

        val toUnlock = achievements.filter { it.id in targetUnlockedIds && it.id !in currentlyUnlockedIds }
        val toLock = achievements.filter { it.id !in targetUnlockedIds && it.id in currentlyUnlockedIds }
        val timestamp = now()

        for (achievement in toUnlock) {
            unlockSingleAchievement(achievement, timestamp)
        }

        val revokedUnlockableIds = mutableSetOf<String>()
        for (achievement in toLock) {
            lockSingleAchievement(achievement, timestamp)
            revokedUnlockableIds += rewardUnlockableIdsFor(achievement)
        }

        // Preserve shared rewards (e.g. theme_ONYX_GOLD) that remain earned by another unlocked achievement.
        if (revokedUnlockableIds.isNotEmpty()) {
            achievements
                .asSequence()
                .filter { it.id in targetUnlockedIds }
                .filter { remaining -> rewardUnlockableIdsFor(remaining).any { it in revokedUnlockableIds } }
                .forEach { unlockableManager.unlockAchievementRewards(it) }
        }

        val finalUnlockedCount = achievements.count { it.id in targetUnlockedIds }
        userProfileManager.updateAchievementsCount(
            unlocked = finalUnlockedCount,
            total = achievements.size,
        )
    }

    suspend fun unlockAll(
        achievements: List<Achievement>,
        extraCustomizationIds: Set<String>,
        hiddenThemes: List<AppTheme>,
    ) {
        applyAchievementSelection(
            achievements = achievements,
            targetUnlockedIds = achievements.mapTo(linkedSetOf()) { it.id },
        )

        hiddenThemes.forEach { theme ->
            unlockableManager.setUnlockableUnlocked("theme_${theme.name}")
            userProfileManager.unlockTheme(theme.name)
        }

        extraCustomizationIds.forEach { unlockableId ->
            unlockableManager.setUnlockableUnlocked(unlockableId)
        }

        grantCrystalMemorial()
    }

    suspend fun lockAll(
        achievements: List<Achievement>,
        extraCustomizationIds: Set<String>,
        hiddenThemes: List<AppTheme>,
    ) {
        applyAchievementSelection(
            achievements = achievements,
            targetUnlockedIds = emptySet(),
        )

        extraCustomizationIds.forEach { unlockableId ->
            unlockableManager.removeUnlockable(unlockableId)
        }

        hiddenThemes.forEach { theme ->
            unlockableManager.removeUnlockable("theme_${theme.name}")
            unlockableManager.removeUnlockable("theme_${theme.name.lowercase()}")
            userProfileManager.removeTheme(theme.name)
        }

        runCatching { crystalMemorialRepository.debugReset() }
            .onFailure { logcat(LogPriority.WARN, it) { "Failed to reset Crystal Memorial" } }
    }

    suspend fun applyCosmeticSelection(
        allCosmeticIds: Set<String>,
        targetUnlockedIds: Set<String>,
        hiddenThemes: List<AppTheme>,
    ) {
        val currentUnlocked = unlockableManager.getUnlockedUnlockables()
        val themeNameByUnlockableId = buildMap {
            hiddenThemes.forEach { theme ->
                put("theme_${theme.name}", theme.name)
                put("theme_${theme.name.lowercase()}", theme.name)
            }
        }

        val toUnlock = allCosmeticIds.filter { it in targetUnlockedIds && it !in currentUnlocked }
        val toLock = allCosmeticIds.filter { it !in targetUnlockedIds && it in currentUnlocked }

        var grantedCrystal = false
        for (id in toUnlock) {
            unlockableManager.setUnlockableUnlocked(id)
            val themeName = themeNameByUnlockableId[id]
                ?: id.takeIf { it.startsWith("theme_") }?.removePrefix("theme_")
            if (themeName != null) {
                userProfileManager.unlockTheme(themeName)
            }
            if (id.startsWith("badge_")) {
                userProfileManager.addBadge(id.removePrefix("badge_"))
            }
            if (!grantedCrystal && id in CrystalMemorialIds.REWARDS) {
                grantedCrystal = true
                grantCrystalMemorial()
            }
        }

        for (id in toLock) {
            unlockableManager.removeUnlockable(id)
            val themeName = themeNameByUnlockableId[id]
                ?: id.takeIf { it.startsWith("theme_") }?.removePrefix("theme_")
            if (themeName != null) {
                unlockableManager.removeUnlockable("theme_$themeName")
                unlockableManager.removeUnlockable("theme_${themeName.lowercase()}")
                userProfileManager.removeTheme(themeName)
            }
            if (id.startsWith("badge_")) {
                userProfileManager.removeBadge(id.removePrefix("badge_"))
            }
        }
    }

    suspend fun setTotalXp(totalXp: Int) {
        pointsManager.setTotalPoints(totalXp.coerceAtLeast(0))
    }

    fun xpForLevel(level: Int): Int = pointsManager.xpRequiredForLevel(level)

    fun levelForXp(xp: Int): Int = pointsManager.calculateLevel(xp.coerceAtLeast(0))

    suspend fun prepareCrystalReplay(): Boolean {
        return runCatching {
            val current = crystalMemorialRepository.getState()
            if (!current.isGranted && !current.isEligible) {
                crystalMemorialRepository.makeEligible(CrystalEligibilityReason.RELEASE)
            }
            true
        }.onFailure { error ->
            logcat(LogPriority.WARN, error) { "Failed to prepare Crystal replay state" }
        }.getOrDefault(false)
    }

    private suspend fun unlockSingleAchievement(achievement: Achievement, timestamp: Long) {
        if (achievement.id == CrystalMemorialIds.GRANT_KEY) {
            val crystalGranted = grantCrystalMemorial()
            unlockableManager.unlockAchievementRewards(achievement)
            if (crystalGranted) return
        }

        achievementRepository.insertOrUpdateProgress(buildUnlockedProgress(achievement, timestamp))
        unlockableManager.unlockAchievementRewards(achievement)

        if (achievement.id == AuroraUnlockRewarder.AURORA_ACHIEVEMENT_ID) {
            userProfileManager.unlockTheme(AuroraUnlockRewarder.AURORA_THEME_ID)
            AuroraUnlockRewarder.AURORA_UNLOCKABLE_IDS.forEach {
                unlockableManager.setUnlockableUnlocked(it)
            }
        }

        if (achievement.points > 0) {
            pointsManager.addPoints(achievement.points)
        }
        pointsManager.incrementUnlocked()
    }

    private suspend fun lockSingleAchievement(achievement: Achievement, timestamp: Long) {
        if (achievement.id == CrystalMemorialIds.GRANT_KEY) {
            val wasCrystalGranted = runCatching { crystalMemorialRepository.getState().isGranted }
                .getOrDefault(false)
            runCatching { crystalMemorialRepository.debugReset() }
                .onFailure { logcat(LogPriority.WARN, it) { "Failed to reset Crystal Memorial" } }
            CrystalMemorialIds.REWARDS.forEach { unlockableManager.removeUnlockable(it) }
            unlockableManager.lockUnlockablesForAchievement(achievement)
            if (wasCrystalGranted) return
        }

        achievementRepository.insertOrUpdateProgress(buildLockedProgress(achievement, timestamp))
        unlockableManager.lockUnlockablesForAchievement(achievement)

        if (achievement.id == AuroraUnlockRewarder.AURORA_ACHIEVEMENT_ID) {
            AuroraUnlockRewarder.AURORA_UNLOCKABLE_IDS.forEach {
                unlockableManager.removeUnlockable(it)
            }
            userProfileManager.removeTheme(AuroraUnlockRewarder.AURORA_THEME_ID)
        }

        if (achievement.points > 0) {
            pointsManager.subtractPoints(achievement.points)
        }
        pointsManager.decrementAchievementUnlocked()
    }

    private suspend fun grantCrystalMemorial(): Boolean {
        return runCatching {
            val current = crystalMemorialRepository.getState()
            if (current.isGranted) {
                CrystalMemorialIds.REWARDS.forEach { unlockableManager.setUnlockableUnlocked(it) }
                return@runCatching true
            }
            val eligible = if (current.isEligible) {
                current
            } else {
                crystalMemorialRepository.makeEligible(CrystalEligibilityReason.RELEASE)
            }
            val result = crystalMemorialRepository.completeMemorial(eligible.generation)
            val granted = result is CrystalCompletionResult.Granted ||
                result is CrystalCompletionResult.AlreadyGranted
            if (granted) {
                crystalMemorialRepository.acknowledgeCeremony()
                CrystalMemorialIds.REWARDS.forEach { unlockableManager.setUnlockableUnlocked(it) }
            }
            granted
        }.onFailure { error ->
            logcat(LogPriority.WARN, error) { "Failed to grant Crystal Memorial state" }
        }.getOrDefault(false)
    }

    private fun rewardUnlockableIdsFor(achievement: Achievement): Set<String> {
        return buildSet {
            achievement.unlockableId?.let(::add)
            achievement.rewards?.forEach { add(it.id) }
            if (achievement.id == AuroraUnlockRewarder.AURORA_ACHIEVEMENT_ID) {
                addAll(AuroraUnlockRewarder.AURORA_UNLOCKABLE_IDS)
            }
            if (achievement.id == CrystalMemorialIds.GRANT_KEY) {
                addAll(CrystalMemorialIds.REWARDS)
            }
        }
    }

    companion object {
        internal fun buildUnlockedProgress(
            achievement: Achievement,
            timestamp: Long,
        ): AchievementProgress {
            val tiers = achievement.tiers
            return if (!tiers.isNullOrEmpty()) {
                val maxTier = tiers.size
                val maxThreshold = tiers.last().threshold.coerceAtLeast(1)
                AchievementProgress.createTiered(
                    achievementId = achievement.id,
                    progress = maxThreshold,
                    currentTier = maxTier,
                    maxTier = maxTier,
                    tierProgress = maxThreshold,
                    tierMaxProgress = maxThreshold,
                    isUnlocked = true,
                    unlockedAt = timestamp,
                    lastUpdated = timestamp,
                )
            } else {
                val target = (achievement.threshold ?: 1).coerceAtLeast(1)
                AchievementProgress.createStandard(
                    achievementId = achievement.id,
                    progress = target,
                    maxProgress = target,
                    isUnlocked = true,
                    unlockedAt = timestamp,
                    lastUpdated = timestamp,
                )
            }
        }

        internal fun buildLockedProgress(
            achievement: Achievement,
            timestamp: Long,
        ): AchievementProgress {
            val tiers = achievement.tiers
            return if (!tiers.isNullOrEmpty()) {
                val firstThreshold = tiers.first().threshold.coerceAtLeast(1)
                AchievementProgress.createTiered(
                    achievementId = achievement.id,
                    progress = 0,
                    currentTier = 0,
                    maxTier = tiers.size,
                    tierProgress = 0,
                    tierMaxProgress = firstThreshold,
                    isUnlocked = false,
                    unlockedAt = null,
                    lastUpdated = timestamp,
                )
            } else {
                val target = (achievement.threshold ?: 1).coerceAtLeast(1)
                AchievementProgress.createStandard(
                    achievementId = achievement.id,
                    progress = 0,
                    maxProgress = target,
                    isUnlocked = false,
                    unlockedAt = null,
                    lastUpdated = timestamp,
                )
            }
        }
    }
}
