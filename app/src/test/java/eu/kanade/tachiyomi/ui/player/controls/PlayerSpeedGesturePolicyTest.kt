package eu.kanade.tachiyomi.ui.player.controls

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PlayerSpeedGesturePolicyTest {

    @Test
    fun `dynamic speed gesture starts at 2x and fixed mode starts at configured hold speed`() {
        resolveLongPressInitialSpeed(dynamicSpeedEnabled = true, fixedHoldSpeed = 1.5f) shouldBe 2.0f
        resolveLongPressInitialSpeed(dynamicSpeedEnabled = false, fixedHoldSpeed = 1.5f) shouldBe 1.5f
        resolveLongPressInitialSpeed(dynamicSpeedEnabled = false, fixedHoldSpeed = 3.0f) shouldBe 3.0f
        resolveLongPressInitialSpeed(dynamicSpeedEnabled = false, fixedHoldSpeed = 9.0f) shouldBe 5.0f
    }

    @Test
    fun `fixed hold speed always resets on release while dynamic honors reset preference`() {
        shouldResetLongPressSpeedOnRelease(
            dynamicSpeedEnabled = false,
            hasDragged = true,
            resetOnRelease = false,
        ) shouldBe true

        shouldResetLongPressSpeedOnRelease(
            dynamicSpeedEnabled = true,
            hasDragged = true,
            resetOnRelease = false,
        ) shouldBe false

        shouldResetLongPressSpeedOnRelease(
            dynamicSpeedEnabled = true,
            hasDragged = false,
            resetOnRelease = false,
        ) shouldBe true

        shouldResetLongPressSpeedOnRelease(
            dynamicSpeedEnabled = true,
            hasDragged = true,
            resetOnRelease = true,
        ) shouldBe true
    }
}
