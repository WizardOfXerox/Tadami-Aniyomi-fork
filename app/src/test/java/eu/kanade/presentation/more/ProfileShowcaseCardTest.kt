package eu.kanade.presentation.more

import androidx.compose.ui.graphics.Color
import eu.kanade.tachiyomi.ui.more.calculateActiveStreakDays
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.achievement.model.Achievement
import tachiyomi.domain.achievement.model.AchievementCategory
import tachiyomi.domain.achievement.model.AchievementProgress
import tachiyomi.domain.achievement.model.AchievementRarity
import tachiyomi.domain.achievement.model.AchievementType
import tachiyomi.domain.achievement.model.ActivityType
import tachiyomi.domain.achievement.model.DayActivity
import java.time.LocalDate

class ProfileShowcaseCardTest {

    private fun testAchievement(
        id: String,
        title: String,
        rarity: AchievementRarity,
        points: Int,
    ) = Achievement(
        id = id,
        type = AchievementType.QUANTITY,
        category = AchievementCategory.BOTH,
        points = points,
        title = title,
        rarity = rarity,
        badgeIcon = "ic_test",
    )

    @Test
    fun `selectFeaturedAchievements filters locked and orders by rarity then points then unlockedAt`() {
        val achievements = listOf(
            testAchievement("common_high", "Common", AchievementRarity.COMMON, points = 900),
            testAchievement("epic_mid", "Epic Mid", AchievementRarity.EPIC, points = 150),
            testAchievement("epic_high", "Epic High", AchievementRarity.EPIC, points = 300),
            testAchievement("legendary_locked", "Locked Legend", AchievementRarity.LEGENDARY, points = 1000),
            testAchievement("legendary_unlocked", "Unlocked Legend", AchievementRarity.LEGENDARY, points = 500),
            testAchievement("rare_late", "Rare Late", AchievementRarity.RARE, points = 100),
            testAchievement("rare_early", "Rare Early", AchievementRarity.RARE, points = 100),
        )
        val progress = listOf(
            AchievementProgress(achievementId = "common_high", isUnlocked = true, unlockedAt = 10L),
            AchievementProgress(achievementId = "epic_mid", isUnlocked = true, unlockedAt = 20L),
            AchievementProgress(achievementId = "epic_high", isUnlocked = true, unlockedAt = 15L),
            AchievementProgress(achievementId = "legendary_locked", isUnlocked = false, unlockedAt = null),
            AchievementProgress(achievementId = "legendary_unlocked", isUnlocked = true, unlockedAt = 5L),
            AchievementProgress(achievementId = "rare_late", isUnlocked = true, unlockedAt = 99L),
            AchievementProgress(achievementId = "rare_early", isUnlocked = true, unlockedAt = 50L),
        )

        val selected = selectFeaturedAchievements(achievements, progress, limit = 5)
        selected.map { it.id } shouldContainExactly listOf(
            "legendary_unlocked",
            "epic_high",
            "epic_mid",
            "rare_late",
            "rare_early",
        )
    }

    @Test
    fun `selectFeaturedAchievements returns empty list when limit is non-positive or inputs empty`() {
        selectFeaturedAchievements(emptyList(), emptyList(), limit = 6).shouldBeEmpty()
        selectFeaturedAchievements(
            listOf(testAchievement("a", "A", AchievementRarity.RARE, 10)),
            listOf(AchievementProgress(achievementId = "a", isUnlocked = true)),
            limit = 0,
        ).shouldBeEmpty()
    }

    @Test
    fun `formatLevelRankLabel maps level tiers consistently`() {
        formatLevelRankLabel(1) shouldBe "Initiate"
        formatLevelRankLabel(5) shouldBe "Adept"
        formatLevelRankLabel(10) shouldBe "Veteran"
        formatLevelRankLabel(25) shouldBe "Expert"
        formatLevelRankLabel(50) shouldBe "Master"
        formatLevelRankLabel(100) shouldBe "Legend"
    }

    @Test
    fun `showcase data computes total library count and clamped xp progress`() {
        val data = ProfileShowcaseData(
            displayName = "Wiz",
            bio = "",
            avatarUrl = "",
            profileTitleKey = "none",
            avatarFrameStyleKey = "none",
            homeBadgeStyleKey = "none",
            level = 12,
            currentXP = 75,
            xpToNextLevel = 150,
            totalXP = 1800,
            totalPoints = 420,
            mangaCount = 120,
            animeCount = 45,
            novelCount = 18,
            streakDays = 7,
            monthlyChapters = 34,
            monthlyEpisodes = 12,
            monthlyMinutes = 240,
            unlockedAchievementsCount = 10,
            totalAchievementsCount = 50,
            earnedBadges = emptyList(),
            earnedTitles = emptyList(),
            unlockedCosmeticsCount = 4,
            activeThemeLabel = "Crimson Void",
            activeAuraLabel = "Core Melt",
            activeAuraColors = listOf(Color.Red),
            incognitoMode = false,
            featuredAchievements = emptyList(),
        )

        data.totalLibraryCount shouldBe 183
        data.levelProgress shouldBe (0.5f plusOrMinus 1e-5f)
        data.copy(xpToNextLevel = 0).levelProgress shouldBe 0f
    }

    @Test
    fun `calculateActiveStreakDays counts consecutive days ending today or yesterday`() {
        val today = LocalDate.of(2026, 12, 5)
        val ongoingToday = listOf(
            DayActivity(today, level = 2, type = ActivityType.READING),
            DayActivity(today.minusDays(1), level = 1, type = ActivityType.WATCHING),
            DayActivity(today.minusDays(2), level = 3, type = ActivityType.READING),
            DayActivity(today.minusDays(4), level = 1, type = ActivityType.APP_OPEN),
        )
        calculateActiveStreakDays(ongoingToday, today = today) shouldBe 3

        val graceYesterday = listOf(
            DayActivity(today, level = 0, type = ActivityType.APP_OPEN),
            DayActivity(today.minusDays(1), level = 2, type = ActivityType.READING),
            DayActivity(today.minusDays(2), level = 1, type = ActivityType.READING),
        )
        calculateActiveStreakDays(graceYesterday, today = today) shouldBe 2

        val brokenStreak = listOf(
            DayActivity(today.minusDays(2), level = 3, type = ActivityType.READING),
        )
        calculateActiveStreakDays(brokenStreak, today = today) shouldBe 0
    }
}
