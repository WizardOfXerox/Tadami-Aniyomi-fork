package eu.kanade.domain.achievement

import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.presentation.more.settings.screen.buildCosmeticCatalog
import eu.kanade.presentation.more.settings.screen.normalizeUnlockedCosmetics
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.data.achievement.UnlockableManager
import tachiyomi.data.achievement.UserProfileManager
import tachiyomi.data.achievement.handler.PointsManager
import tachiyomi.domain.achievement.model.Achievement
import tachiyomi.domain.achievement.model.AchievementCategory
import tachiyomi.domain.achievement.model.AchievementProgress
import tachiyomi.domain.achievement.model.AchievementTier
import tachiyomi.domain.achievement.model.AchievementType
import tachiyomi.domain.achievement.model.Reward
import tachiyomi.domain.achievement.model.RewardType
import tachiyomi.domain.achievement.model.UserProfile
import tachiyomi.domain.achievement.repository.AchievementRepository
import tachiyomi.domain.easteregg.crystal.CrystalCompletionResult
import tachiyomi.domain.easteregg.crystal.CrystalEligibilityReason
import tachiyomi.domain.easteregg.crystal.CrystalMemorialIds
import tachiyomi.domain.easteregg.crystal.CrystalMemorialRepository
import tachiyomi.domain.easteregg.crystal.CrystalMemorialState

class AchievementUnlockControllerTest {

    @Test
    fun `applyAchievementSelection unlocks standard and tiered achievements`() = runTest {
        val progressFlow = MutableStateFlow<List<AchievementProgress>>(emptyList())
        val savedProgress = mutableListOf<AchievementProgress>()
        val achievementRepository = mockk<AchievementRepository>(relaxed = true) {
            coEvery { getAllProgress() } returns progressFlow
            coEvery { insertOrUpdateProgress(capture(savedProgress)) } just Runs
        }
        val unlockableManager = mockk<UnlockableManager>(relaxed = true)
        val userProfileManager = mockk<UserProfileManager>(relaxed = true)
        val pointsManager = mockk<PointsManager>(relaxed = true)
        val crystalRepo = mockk<CrystalMemorialRepository>(relaxed = true)

        val standard = Achievement(
            id = "first_read",
            type = AchievementType.QUANTITY,
            category = AchievementCategory.MANGA,
            threshold = 1,
            points = 50,
            title = "First Read",
            unlockableId = "badge_first_read",
        )
        val tiered = Achievement.createTiered(
            id = "chapter_reader",
            type = AchievementType.QUANTITY,
            category = AchievementCategory.NOVEL,
            tiers = listOf(
                AchievementTier.bronze(threshold = 10, points = 20, title = "Bronze"),
                AchievementTier.silver(threshold = 100, points = 80, title = "Silver"),
            ),
            title = "Chapter Reader",
        )

        val controller = AchievementUnlockController(
            achievementRepository = achievementRepository,
            unlockableManager = unlockableManager,
            userProfileManager = userProfileManager,
            pointsManager = pointsManager,
            crystalMemorialRepository = crystalRepo,
            now = { 123456L },
        )

        controller.applyAchievementSelection(
            achievements = listOf(standard, tiered),
            targetUnlockedIds = setOf("first_read", "chapter_reader"),
        )

        savedProgress.size shouldBe 2
        savedProgress[0].achievementId shouldBe "first_read"
        savedProgress[0].isUnlocked shouldBe true
        savedProgress[0].progress shouldBe 1
        savedProgress[0].unlockedAt shouldBe 123456L

        savedProgress[1].achievementId shouldBe "chapter_reader"
        savedProgress[1].isUnlocked shouldBe true
        savedProgress[1].currentTier shouldBe 2
        savedProgress[1].maxTier shouldBe 2
        savedProgress[1].progress shouldBe 100
        savedProgress[1].unlockedAt shouldBe 123456L

        coVerify(exactly = 1) { unlockableManager.unlockAchievementRewards(standard) }
        coVerify(exactly = 1) { unlockableManager.unlockAchievementRewards(tiered) }
        coVerify(exactly = 1) { pointsManager.addPoints(50) }
        coVerify(exactly = 1) { pointsManager.addPoints(100) }
        coVerify(exactly = 2) { pointsManager.incrementUnlocked() }
        coVerify(exactly = 1) { userProfileManager.updateAchievementsCount(unlocked = 2, total = 2) }
    }

    @Test
    fun `applyAchievementSelection locks deselected achievements while preserving shared rewards`() = runTest {
        val sharedReward = Reward(
            type = RewardType.THEME,
            id = "theme_ONYX_GOLD",
            title = "Onyx Gold",
        )
        val first = Achievement(
            id = "onyx_a",
            type = AchievementType.QUANTITY,
            category = AchievementCategory.MANGA,
            threshold = 10,
            points = 40,
            title = "Onyx A",
            rewards = listOf(sharedReward),
        )
        val second = Achievement(
            id = "onyx_b",
            type = AchievementType.QUANTITY,
            category = AchievementCategory.ANIME,
            threshold = 10,
            points = 60,
            title = "Onyx B",
            rewards = listOf(sharedReward),
        )

        val progressFlow = MutableStateFlow(
            listOf(
                AchievementProgress.createStandard("onyx_a", progress = 10, maxProgress = 10, isUnlocked = true),
                AchievementProgress.createStandard("onyx_b", progress = 10, maxProgress = 10, isUnlocked = true),
            ),
        )
        val updatedProgress = slot<AchievementProgress>()
        val achievementRepository = mockk<AchievementRepository>(relaxed = true) {
            coEvery { getAllProgress() } returns progressFlow
            coEvery { insertOrUpdateProgress(capture(updatedProgress)) } just Runs
        }
        val unlockableManager = mockk<UnlockableManager>(relaxed = true)
        val userProfileManager = mockk<UserProfileManager>(relaxed = true)
        val pointsManager = mockk<PointsManager>(relaxed = true)
        val crystalRepo = mockk<CrystalMemorialRepository>(relaxed = true)

        val controller = AchievementUnlockController(
            achievementRepository = achievementRepository,
            unlockableManager = unlockableManager,
            userProfileManager = userProfileManager,
            pointsManager = pointsManager,
            crystalMemorialRepository = crystalRepo,
            now = { 999L },
        )

        controller.applyAchievementSelection(
            achievements = listOf(first, second),
            targetUnlockedIds = setOf("onyx_b"),
        )

        updatedProgress.captured.achievementId shouldBe "onyx_a"
        updatedProgress.captured.isUnlocked shouldBe false
        updatedProgress.captured.progress shouldBe 0
        updatedProgress.captured.unlockedAt shouldBe null

        verify(exactly = 1) { unlockableManager.lockUnlockablesForAchievement(first) }
        coVerify(exactly = 1) { unlockableManager.unlockAchievementRewards(second) }
        coVerify(exactly = 1) { pointsManager.subtractPoints(40) }
        coVerify(exactly = 1) { pointsManager.decrementAchievementUnlocked() }
        coVerify(exactly = 1) { userProfileManager.updateAchievementsCount(unlocked = 1, total = 2) }
    }

    @Test
    fun `unlockAll unlocks all achievements, hidden themes, extra customizations, and Crystal Memorial idempotently`() = runTest {
        val alreadyUnlocked = Achievement(
            id = "already_done",
            type = AchievementType.QUANTITY,
            category = AchievementCategory.MANGA,
            threshold = 1,
            points = 30,
            title = "Already Done",
        )
        val pending = Achievement(
            id = "pending_one",
            type = AchievementType.QUANTITY,
            category = AchievementCategory.NOVEL,
            threshold = 5,
            points = 75,
            title = "Pending One",
        )
        val progressFlow = MutableStateFlow(
            listOf(
                AchievementProgress.createStandard("already_done", progress = 1, maxProgress = 1, isUnlocked = true),
            ),
        )
        val achievementRepository = mockk<AchievementRepository>(relaxed = true) {
            coEvery { getAllProgress() } returns progressFlow
        }
        val unlockableManager = mockk<UnlockableManager>(relaxed = true)
        val userProfileManager = mockk<UserProfileManager>(relaxed = true)
        val pointsManager = mockk<PointsManager>(relaxed = true)
        val initialCrystal = CrystalMemorialState(generation = 2L)
        val eligibleCrystal = CrystalMemorialState(
            eligibilityReason = CrystalEligibilityReason.RELEASE,
            generation = 2L,
        )
        val grantedCrystal = eligibleCrystal.copy(grantedAt = 5000L)
        val crystalRepo = mockk<CrystalMemorialRepository>(relaxed = true) {
            coEvery { getState() } returns initialCrystal
            coEvery { makeEligible(CrystalEligibilityReason.RELEASE) } returns eligibleCrystal
            coEvery { completeMemorial(2L) } returns CrystalCompletionResult.Granted(grantedCrystal)
        }

        val controller = AchievementUnlockController(
            achievementRepository = achievementRepository,
            unlockableManager = unlockableManager,
            userProfileManager = userProfileManager,
            pointsManager = pointsManager,
            crystalMemorialRepository = crystalRepo,
        )

        val extraIds = setOf("aura_harem", "special_tab_glow")
        val hiddenThemes = listOf(AppTheme.ONYX_GOLD, AppTheme.AURORA_PRIME)

        controller.unlockAll(
            achievements = listOf(alreadyUnlocked, pending),
            extraCustomizationIds = extraIds,
            hiddenThemes = hiddenThemes,
        )

        coVerify(exactly = 0) { pointsManager.addPoints(30) }
        coVerify(exactly = 1) { pointsManager.addPoints(75) }
        coVerify(exactly = 1) { pointsManager.incrementUnlocked() }
        coVerify(exactly = 1) { userProfileManager.updateAchievementsCount(unlocked = 2, total = 2) }

        verify { unlockableManager.setUnlockableUnlocked("theme_ONYX_GOLD") }
        verify { unlockableManager.setUnlockableUnlocked("theme_AURORA_PRIME") }
        verify { unlockableManager.setUnlockableUnlocked("aura_harem") }
        verify { unlockableManager.setUnlockableUnlocked("special_tab_glow") }
        coVerify { userProfileManager.unlockTheme("ONYX_GOLD") }
        coVerify { userProfileManager.unlockTheme("AURORA_PRIME") }
        coVerify(exactly = 1) { crystalRepo.completeMemorial(2L) }
        coVerify(exactly = 1) { crystalRepo.acknowledgeCeremony() }
        CrystalMemorialIds.REWARDS.forEach { rewardId ->
            verify { unlockableManager.setUnlockableUnlocked(rewardId) }
        }
    }

    @Test
    fun `lockAll resets achievements, removes customizations, hidden themes, and Crystal Memorial`() = runTest {
        val unlocked = Achievement(
            id = "some_ach",
            type = AchievementType.QUANTITY,
            category = AchievementCategory.BOTH,
            threshold = 3,
            points = 25,
            title = "Some Ach",
        )
        val progressFlow = MutableStateFlow(
            listOf(
                AchievementProgress.createStandard("some_ach", progress = 3, maxProgress = 3, isUnlocked = true),
            ),
        )
        val achievementRepository = mockk<AchievementRepository>(relaxed = true) {
            coEvery { getAllProgress() } returns progressFlow
        }
        val unlockableManager = mockk<UnlockableManager>(relaxed = true)
        val userProfileManager = mockk<UserProfileManager>(relaxed = true)
        val pointsManager = mockk<PointsManager>(relaxed = true)
        val crystalRepo = mockk<CrystalMemorialRepository>(relaxed = true)

        val controller = AchievementUnlockController(
            achievementRepository = achievementRepository,
            unlockableManager = unlockableManager,
            userProfileManager = userProfileManager,
            pointsManager = pointsManager,
            crystalMemorialRepository = crystalRepo,
        )

        controller.lockAll(
            achievements = listOf(unlocked),
            extraCustomizationIds = setOf("aura_harem", "special_tab_glow"),
            hiddenThemes = listOf(AppTheme.ONYX_GOLD),
        )

        coVerify(exactly = 1) { pointsManager.subtractPoints(25) }
        coVerify(exactly = 1) { pointsManager.decrementAchievementUnlocked() }
        coVerify(exactly = 1) { userProfileManager.updateAchievementsCount(unlocked = 0, total = 1) }
        verify { unlockableManager.removeUnlockable("aura_harem") }
        verify { unlockableManager.removeUnlockable("special_tab_glow") }
        verify { unlockableManager.removeUnlockable("theme_ONYX_GOLD") }
        verify { unlockableManager.removeUnlockable("theme_onyx_gold") }
        coVerify { userProfileManager.removeTheme("ONYX_GOLD") }
        coVerify(exactly = 1) { crystalRepo.debugReset() }
    }

    @Test
    fun `applyCosmeticSelection unlocks and locks cosmetics independently of achievements`() = runTest {
        val achievementRepository = mockk<AchievementRepository>(relaxed = true)
        val unlockableManager = mockk<UnlockableManager>(relaxed = true) {
            every { getUnlockedUnlockables() } returns setOf(
                "aura_harem",
                "badge_old_one",
                "theme_ONYX_GOLD",
            )
        }
        val userProfileManager = mockk<UserProfileManager>(relaxed = true)
        val pointsManager = mockk<PointsManager>(relaxed = true)
        val initialCrystal = CrystalMemorialState(generation = 1L)
        val eligibleCrystal = CrystalMemorialState(
            eligibilityReason = CrystalEligibilityReason.RELEASE,
            generation = 1L,
        )
        val crystalRepo = mockk<CrystalMemorialRepository>(relaxed = true) {
            coEvery { getState() } returns initialCrystal
            coEvery { makeEligible(CrystalEligibilityReason.RELEASE) } returns eligibleCrystal
            coEvery { completeMemorial(1L) } returns CrystalCompletionResult.Granted(
                eligibleCrystal.copy(grantedAt = 100L),
            )
        }

        val controller = AchievementUnlockController(
            achievementRepository = achievementRepository,
            unlockableManager = unlockableManager,
            userProfileManager = userProfileManager,
            pointsManager = pointsManager,
            crystalMemorialRepository = crystalRepo,
        )

        val allCosmetics = setOf(
            "aura_harem",
            "badge_old_one",
            "theme_ONYX_GOLD",
            "theme_VOID_RED",
            "badge_week_warrior",
            CrystalMemorialIds.FRAME,
        )
        val targetCosmetics = setOf(
            "aura_harem",
            "theme_VOID_RED",
            "badge_week_warrior",
            CrystalMemorialIds.FRAME,
        )

        controller.applyCosmeticSelection(
            allCosmeticIds = allCosmetics,
            targetUnlockedIds = targetCosmetics,
            hiddenThemes = listOf(AppTheme.ONYX_GOLD, AppTheme.VOID_RED),
        )

        verify { unlockableManager.setUnlockableUnlocked("theme_VOID_RED") }
        verify { unlockableManager.setUnlockableUnlocked("badge_week_warrior") }
        verify { unlockableManager.setUnlockableUnlocked(CrystalMemorialIds.FRAME) }
        coVerify(exactly = 1) { userProfileManager.unlockTheme("VOID_RED") }
        coVerify(exactly = 1) { userProfileManager.addBadge("week_warrior") }
        coVerify(exactly = 1) { crystalRepo.completeMemorial(1L) }

        verify { unlockableManager.removeUnlockable("badge_old_one") }
        verify { unlockableManager.removeUnlockable("theme_ONYX_GOLD") }
        verify { unlockableManager.removeUnlockable("theme_onyx_gold") }
        coVerify(exactly = 1) { userProfileManager.removeBadge("old_one") }
        coVerify(exactly = 1) { userProfileManager.removeTheme("ONYX_GOLD") }

        coVerify(exactly = 0) { achievementRepository.insertOrUpdateProgress(any()) }
    }

    @Test
    fun `setTotalXp clamps negative values and delegates to PointsManager`() = runTest {
        val pointsManager = mockk<PointsManager>(relaxed = true)
        val controller = AchievementUnlockController(
            achievementRepository = mockk(relaxed = true),
            unlockableManager = mockk(relaxed = true),
            userProfileManager = mockk(relaxed = true),
            pointsManager = pointsManager,
            crystalMemorialRepository = mockk(relaxed = true),
        )

        controller.setTotalXp(-50)
        controller.setTotalXp(12345)

        coVerify(exactly = 1) { pointsManager.setTotalPoints(0) }
        coVerify(exactly = 1) { pointsManager.setTotalPoints(12345) }
    }

    @Test
    fun `buildCosmeticCatalog deduplicates case variants, excludes xp and tombstones, and includes titles`() {
        val achievements = listOf(
            Achievement(
                id = "void_broadcast_unlocked",
                type = AchievementType.SECRET,
                category = AchievementCategory.SECRET,
                title = "Void Broadcast",
                rewards = listOf(
                    Reward(type = RewardType.THEME, id = "theme_void_red", title = "Void Red"),
                    Reward(type = RewardType.TITLE, id = "title_weeb", title = "Weeb"),
                    Reward.experience(500),
                    Reward(type = RewardType.THEME, id = "theme_achievement_gold", title = "Removed"),
                ),
            ),
        )
        val hiddenThemes = AppTheme.entries.filter(AppTheme::isHidden)

        val catalog = buildCosmeticCatalog(achievements = achievements, hiddenThemes = hiddenThemes)
        val ids = catalog.map { it.id }

        ids.shouldContainAll(
            "theme_VOID_RED",
            "theme_ONYX_GOLD",
            "special_navbar_aurora_celestial",
            "special_navbar_lattice_circuit",
            CrystalMemorialIds.FRAME,
            "title_weeb",
        )
        ids.shouldNotContain("theme_void_red")
        ids.shouldNotContain("xp_500")
        ids.shouldNotContain("theme_achievement_gold")

        normalizeUnlockedCosmetics(
            rawUnlockedIds = setOf("theme_void_red", "title_weeb"),
            catalog = catalog,
        ) shouldBe setOf("theme_VOID_RED", "title_weeb")
    }

    @Test
    fun `xp level calculation round-trips cleanly across levels`() {
        fun xpForLevel(targetLevel: Int): Int {
            var total = 0L
            for (level in 2..targetLevel.coerceAtLeast(1)) {
                total += UserProfile.getXPForLevel(level).toLong()
            }
            return total.toInt()
        }

        listOf(1, 2, 10, 25, 50, 100).forEach { level ->
            val xp = xpForLevel(level)
            UserProfile.getLevelFromXP(xp) shouldBe level
        }
    }
}
