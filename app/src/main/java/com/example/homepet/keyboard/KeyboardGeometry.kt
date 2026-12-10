package com.example.homepet.keyboard

import com.example.homepet.icons.Box

enum class KeyboardKind { DOCKED, FLOATING }

class KeyboardCandidate(val bounds: Box, val kind: KeyboardKind)

/** Outcome of checking one input-method window's bounds. */
sealed class KeyboardCheck {
    /** Plausible keyboard: safe to stand on. */
    class Accepted(val candidate: KeyboardCandidate) : KeyboardCheck()
    /** Empty or entirely off-screen bounds: the keyboard is not showing (some devices keep a hidden IME window). */
    object Hidden : KeyboardCheck()
    /** Bounds exist but cannot be trusted (mid-animation, full-screen IME, implausible size...). Keep the old state. */
    class Rejected(val reason: String) : KeyboardCheck()
}

/**
 * Pure geometry rules for "is this rectangle a keyboard I may stand on". No Android classes, so it runs in plain JVM
 * unit tests. All inputs are in the same coordinate space: screen pixels (the space of getBoundsInScreen and of the
 * pet's overlay window), so no conversion or fixed offset is applied here.
 */
object KeyboardGeometry {
    const val MIN_HEIGHT_DP = 64f
    const val MIN_WIDTH_DP = 160f
    const val MAX_HEIGHT_FRACTION = 0.65f        // taller = full-screen / extracted IME, not a platform
    const val DOCKED_WIDTH_FRACTION = 0.90f      // at least this wide = docked (full-width) keyboard
    const val DOCKED_BOTTOM_ZONE = 0.25f         // docked keyboards sit in the lower quarter of the screen
    const val MIN_VISIBLE_FRACTION = 0.95f       // less visible than this = still sliding in/out or stale
    const val JITTER_DP = 4f                     // smaller edge movements are noise, not a new keyboard position

    fun check(raw: Box, screen: Box, density: Float): KeyboardCheck {
        if (screen.isEmpty()) return KeyboardCheck.Rejected("no screen bounds")
        if (raw.isEmpty()) return KeyboardCheck.Hidden
        val vis = raw.intersect(screen)
        if (vis.isEmpty()) return KeyboardCheck.Hidden
        if (vis.area < raw.area * MIN_VISIBLE_FRACTION) return KeyboardCheck.Rejected("partly off-screen (animating or stale)")
        if (vis.h < MIN_HEIGHT_DP * density) return KeyboardCheck.Rejected("too short for a keyboard")
        if (vis.w < MIN_WIDTH_DP * density) return KeyboardCheck.Rejected("too narrow for a keyboard")
        if (vis.h > screen.h * MAX_HEIGHT_FRACTION) return KeyboardCheck.Rejected("too tall (full-screen input window)")
        val docked = vis.w >= screen.w * DOCKED_WIDTH_FRACTION
        if (docked && vis.b < screen.b - screen.h * DOCKED_BOTTOM_ZONE)
            return KeyboardCheck.Rejected("full-width window that does not sit at the bottom")
        return KeyboardCheck.Accepted(KeyboardCandidate(vis, if (docked) KeyboardKind.DOCKED else KeyboardKind.FLOATING))
    }

    /** True when both are absent, or every edge moved by no more than [jitterPx]. */
    fun sameGeometry(a: Box?, b: Box?, jitterPx: Int): Boolean {
        if (a == null || b == null) return a == null && b == null
        return kotlin.math.abs(a.l - b.l) <= jitterPx && kotlin.math.abs(a.t - b.t) <= jitterPx &&
            kotlin.math.abs(a.r - b.r) <= jitterPx && kotlin.math.abs(a.b - b.b) <= jitterPx
    }
}
