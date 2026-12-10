package com.example.homepet

import android.graphics.Rect
import com.example.homepet.icons.DetectionMethod

/**
 * Kinds of surface the pet can stand on. SCREEN_GROUND is the display floor: it has no Platform object, it is the
 * pet's own floorY (PetService), kept here so every surface kind has one name. APP_ICON and KEYBOARD_GROUND are
 * Platform instances.
 */
enum class PlatformType { SCREEN_GROUND, APP_ICON, KEYBOARD_GROUND }

/**
 * A thing the pet can stand on (screen coordinates): one home screen icon, or the keyboard.
 * [rect] for an icon is the ICON's own bounds (never the label or the icon+label container); for the keyboard it is
 * the keyboard window's bounds. In both cases its top edge is the surface the feet land on.
 * [confidence]/[method] say how the rectangle was found (lower = estimated, see icons/IconDetector).
 */
class Platform(
    val label: String,
    val rect: Rect,
    val confidence: Float = 1f,
    val method: DetectionMethod = DetectionMethod.ACCESSIBILITY_IMAGE_NODE,
    val type: PlatformType = PlatformType.APP_ICON
)

object World {
    /** Home screen icons (written by IconScanService). Never contains the keyboard. */
    @Volatile var platforms: List<Platform> = emptyList()
    @Volatile var foreground: String = ""   // package in front (used by the conversation update later)

    /** Keyboard seen through accessibility windows (any app). Primary source. */
    @Volatile var keyboardA11y: Platform? = null
    /** Keyboard seen through IME insets of a Mimo Activity. Used only when [keyboardA11y] is null. */
    @Volatile var keyboardInsets: Platform? = null

    /** The keyboard platform the pet should use right now, or null when no reliable keyboard is visible. */
    val keyboard: Platform? get() = keyboardA11y ?: keyboardInsets
}
