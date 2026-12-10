package com.example.homepet.keyboard

import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.homepet.Platform
import com.example.homepet.PlatformType
import com.example.homepet.World
import com.example.homepet.icons.Box
import com.example.homepet.icons.DetectionMethod
import kotlin.math.abs

/**
 * FALLBACK keyboard source for a Mimo-owned Activity (e.g. the character editor), used only when the accessibility
 * window source has nothing. WindowInsets describe the keyboard relative to THIS window, so they are turned into
 * screen coordinates only when the window's bottom edge is the display's bottom edge (full-screen, not split-screen,
 * freeform or floating); otherwise nothing is reported. The result still goes through KeyboardGeometry.check.
 * It never describes a keyboard opened over another app.
 */
object InsetsKeyboardReporter {
    fun attach(activity: Activity) {
        val decor = activity.window.decorView
        ViewCompat.setOnApplyWindowInsetsListener(decor) { v, insets ->
            report(activity, v, insets)
            ViewCompat.onApplyWindowInsets(v, insets)     // keep the system's normal handling; we only observe
        }
    }

    /** Call when the Activity stops: its keyboard can no longer be on screen under us. */
    fun detach() { World.keyboardInsets = null }

    private fun report(activity: Activity, v: View, insets: WindowInsetsCompat) {
        World.keyboardInsets = compute(activity, v, insets)
    }

    @Suppress("DEPRECATION")
    private fun compute(activity: Activity, v: View, insets: WindowInsetsCompat): Platform? {
        if (!insets.isVisible(WindowInsetsCompat.Type.ime())) return null
        val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        if (imeBottom <= 0 || v.width <= 0 || v.height <= 0) return null

        val wm = activity.windowManager
        val display: Rect = if (Build.VERSION.SDK_INT >= 30) Rect(wm.maximumWindowMetrics.bounds)
        else DisplayMetrics().let { wm.defaultDisplay.getRealMetrics(it); Rect(0, 0, it.widthPixels, it.heightPixels) }

        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val density = activity.resources.displayMetrics.density
        val windowBottom = loc[1] + v.height
        // Coordinate-system check: IME insets are measured from this window's bottom edge, so they only equal
        // "distance from the screen bottom" when that edge is the display's bottom edge.
        if (abs(windowBottom - display.bottom) > (2f * density).toInt()) return null

        val raw = Box(loc[0], windowBottom - imeBottom, loc[0] + v.width, windowBottom)
        val ok = KeyboardGeometry.check(raw, Box(display.left, display.top, display.right, display.bottom), density)
        val c = (ok as? KeyboardCheck.Accepted)?.candidate ?: return null
        val b = c.bounds
        return Platform("keyboard", Rect(b.l, b.t, b.r, b.b), 0.8f, DetectionMethod.WINDOW_INSETS, PlatformType.KEYBOARD_GROUND)
    }
}
