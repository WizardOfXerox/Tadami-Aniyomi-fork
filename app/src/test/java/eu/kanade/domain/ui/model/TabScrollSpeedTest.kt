package eu.kanade.domain.ui.model

import io.kotest.matchers.floats.shouldBeWithinPercentageOf
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TabScrollSpeedTest {

    @Test
    fun `coercePercent and toScale clamp within supported bounds`() {
        TabScrollSpeedConfig.coercePercent(10) shouldBe TabScrollSpeedConfig.MIN_PERCENT
        TabScrollSpeedConfig.coercePercent(100) shouldBe 100
        TabScrollSpeedConfig.coercePercent(450) shouldBe TabScrollSpeedConfig.MAX_PERCENT

        TabScrollSpeedConfig.toScale(50).shouldBeWithinPercentageOf(0.5f, 0.01)
        TabScrollSpeedConfig.toScale(100).shouldBeWithinPercentageOf(1.0f, 0.01)
        TabScrollSpeedConfig.toScale(150).shouldBeWithinPercentageOf(1.5f, 0.01)

        TabScrollSpeedConfig.formatMultiplier(100) shouldBe "1x"
        TabScrollSpeedConfig.formatMultiplier(70) shouldBe "0.7x"
        TabScrollSpeedConfig.formatMultiplier(125) shouldBe "1.25x"
    }

    @Test
    fun `computePreScrollConsumedY leaves child with scaled delta without drift`() {
        // Slower scroll (0.6x): 100px user drag -> pre-consumes 40px -> child receives 60px
        val slowConsumed = TabScrollSpeedConfig.computePreScrollConsumedY(100f, 0.6f)
        slowConsumed.shouldBeWithinPercentageOf(40f, 0.01)
        (100f - slowConsumed).shouldBeWithinPercentageOf(60f, 0.01)

        // Default speed (1.0x): 0 consumed
        TabScrollSpeedConfig.computePreScrollConsumedY(100f, 1.0f) shouldBe 0f

        // Faster scroll (1.5x): 100px user drag -> pre-consumes -50px -> child receives 150px
        val fastConsumed = TabScrollSpeedConfig.computePreScrollConsumedY(100f, 1.5f)
        fastConsumed shouldBe -50f
        (100f - fastConsumed).shouldBeWithinPercentageOf(150f, 0.01)
    }

    @Test
    fun `computePostScrollConsumedY compensates edge overshoot when scale is above 1x`() {
        // When child cannot scroll further (edge), 150px leftover becomes 100px for outer PullToRefresh
        val postConsumed = TabScrollSpeedConfig.computePostScrollConsumedY(150f, 1.5f)
        postConsumed.shouldBeWithinPercentageOf(50f, 0.01)
        (150f - postConsumed).shouldBeWithinPercentageOf(100f, 0.01)

        // No post-compensation needed when scale <= 1x
        TabScrollSpeedConfig.computePostScrollConsumedY(60f, 0.6f) shouldBe 0f
    }

    @Test
    fun `fling helpers scale vertical fling velocity symmetrically`() {
        val slowFling = TabScrollSpeedConfig.computePreFlingConsumedY(-2000f, 0.5f)
        slowFling shouldBe -1000f
        (-2000f - slowFling) shouldBe -1000f

        val fastFling = TabScrollSpeedConfig.computePreFlingConsumedY(-2000f, 1.5f)
        fastFling shouldBe 1000f
        (-2000f - fastFling) shouldBe -3000f

        val edgeFling = TabScrollSpeedConfig.computePostFlingConsumedY(-3000f, 1.5f)
        edgeFling.shouldBeWithinPercentageOf(-1000f, 0.01)
        (-3000f - edgeFling).shouldBeWithinPercentageOf(-2000f, 0.01)
    }
}
