package eu.kanade.tachiyomi.ui.player.settings

import eu.kanade.tachiyomi.ui.player.LongPressGesture
import eu.kanade.tachiyomi.ui.player.SingleActionGesture
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

class GesturePreferences(
    private val preferenceStore: PreferenceStore,
) {
    // Sliders
    fun gestureVolumeBrightness() = preferenceStore.getBoolean(
        "pref_gesture_volume_brightness",
        true,
    )
    fun swapVolumeBrightness() = preferenceStore.getBoolean("pref_swap_volume_and_brightness", false)

    // Seeking

    fun gestureHorizontalSeek() = preferenceStore.getBoolean("pref_gesture_horizontal_seek", true)
    fun showSeekBar() = preferenceStore.getBoolean("pref_show_seekbar", false)
    fun defaultIntroLength() = preferenceStore.getInt("pref_default_intro_length", 85)
    fun skipLengthPreference() = preferenceStore.getInt("pref_skip_length_preference", 10)
    fun playerSmoothSeek() = preferenceStore.getBoolean("pref_player_smooth_seek", false)

    // Double tap

    fun leftDoubleTapGesture() = preferenceStore.getEnum("pref_left_double_tap", SingleActionGesture.Seek)
    fun centerDoubleTapGesture() = preferenceStore.getEnum("pref_center_double_tap", SingleActionGesture.PlayPause)
    fun rightDoubleTapGesture() = preferenceStore.getEnum("pref_right_double_tap", SingleActionGesture.Seek)

    // Long press

    fun longPressGesture() = preferenceStore.getEnum("pref_long_press_gesture", LongPressGesture.Screenshot)

    /**
     * Enables horizontal sliding during the long-press speed gesture to change presets dynamically.
     * When disabled, holding applies [longPressHoldSpeed] without changing on finger movement.
     */
    fun dynamicSpeedGesture() = preferenceStore.getBoolean("pref_dynamic_speed_gesture", true)

    /**
     * Fixed playback speed multiplier applied on long press when [dynamicSpeedGesture] is off.
     */
    fun longPressHoldSpeed() = preferenceStore.getFloat("pref_long_press_hold_speed", 2.0f)

    /**
     * Hold-to-speed mode for the long-press speed gesture: releasing restores the speed the
     * player had before the gesture, even after sliding to a preset. Off keeps the slid-to
     * speed (slide-to-set).
     */
    fun speedGestureResetOnRelease() = preferenceStore.getBoolean("pref_speed_gesture_reset_on_release", true)

    // Media controls

    fun mediaPreviousGesture() = preferenceStore.getEnum("pref_media_previous", SingleActionGesture.Switch)
    fun mediaPlayPauseGesture() = preferenceStore.getEnum("pref_media_playpause", SingleActionGesture.PlayPause)
    fun mediaNextGesture() = preferenceStore.getEnum("pref_media_next", SingleActionGesture.Switch)
}
