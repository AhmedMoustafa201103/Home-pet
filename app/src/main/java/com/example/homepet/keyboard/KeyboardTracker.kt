package com.example.homepet.keyboard

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityWindowInfo
import com.example.homepet.PetService
import com.example.homepet.Platform
import com.example.homepet.PlatformType
import com.example.homepet.World
import com.example.homepet.icons.Box
import com.example.homepet.icons.DetectionMethod

/**
 * Finds the on-screen keyboard through the accessibility window list (TYPE_INPUT_METHOD) and publishes it as
 * World.keyboardA11y. Runs inside the existing IconScanService; owns no service of its own.
 *
 * Event-driven: [request] is called from accessibility events only. Calls are coalesced (one evaluation per
 * DELAY_MS window), and at most ONE confirmation re-check is scheduled after a change (keyboard slide animation,
 * keyboard switch flicker). Nothing here polls, takes screenshots or reads node text: only window type + bounds.
 * Does nothing while the pet is not running.
 */
internal class KeyboardTracker(
    private val service: AccessibilityService,
    private val screen: () -> Rect,
    private val density: () -> Float
) {
    private val handler = Handler(Looper.getMainLooper())
    private var normalPending = false
    private var current: Box? = null             // bounds of the keyboard platform currently published

    private val normalTask = Runnable { normalPending = false; evaluate(isRecheck = false) }
    private val recheckTask = Runnable { evaluate(isRecheck = true) }

    /** A window change happened somewhere: look at the window list shortly (coalesced). */
    fun request(delayMs: Long = DELAY_MS) {
        if (normalPending) return
        normalPending = true
        handler.removeCallbacks(recheckTask)      // fresh event supersedes a waiting confirmation
        handler.postDelayed(normalTask, delayMs)
    }

    /** Stop everything and drop the published keyboard (service unbound). */
    fun reset() {
        handler.removeCallbacks(normalTask); handler.removeCallbacks(recheckTask)
        normalPending = false
        publish(null)
    }

    private fun evaluate(isRecheck: Boolean) {
        if (!PetService.running) { publish(null); return }     // nobody to tell: skip the IPC entirely
        val wins: List<AccessibilityWindowInfo> = try { service.windows } catch (e: Exception) { return }
        if (wins.isEmpty()) return                              // windows not available right now: keep what we had
        var best: KeyboardCandidate? = null
        var sawImeWindow = false
        var rejectedReason: String? = null
        val scr = screen()
        val screenBox = Box(scr.left, scr.top, scr.right, scr.bottom)
        val r = Rect()
        try {
            for (w in wins) {
                if (w.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
                w.getBoundsInScreen(r)
                when (val c = KeyboardGeometry.check(Box(r.left, r.top, r.right, r.bottom), screenBox, density())) {
                    is KeyboardCheck.Accepted -> {
                        sawImeWindow = true
                        if (best == null || c.candidate.bounds.area > best.bounds.area) best = c.candidate
                    }
                    is KeyboardCheck.Rejected -> { sawImeWindow = true; rejectedReason = c.reason }
                    KeyboardCheck.Hidden -> {}
                }
            }
        } finally {
            for (w in wins) release(w)                          // never hold on to window objects
        }

        val jitterPx = (KeyboardGeometry.JITTER_DP * density()).toInt()
        val found = best
        when {
            found != null -> {
                if (!KeyboardGeometry.sameGeometry(found.bounds, current, jitterPx)) {
                    publish(found)
                    if (!isRecheck) scheduleRecheck(SETTLE_MS)  // the keyboard may still be sliding: confirm once
                }
            }
            sawImeWindow -> {
                // A keyboard window exists but its geometry is not trustworthy: keep the previous valid platform.
                Log.d(TAG, "keyboard rejected: $rejectedReason")
                if (!isRecheck) scheduleRecheck(SETTLE_MS)
            }
            current != null -> {
                // No keyboard window. Confirm once before removing it, so a keyboard switch doesn't bounce the pet.
                if (isRecheck) publish(null) else scheduleRecheck(HIDE_CONFIRM_MS)
            }
        }
    }

    private fun scheduleRecheck(delayMs: Long) {
        handler.removeCallbacks(recheckTask)
        handler.postDelayed(recheckTask, delayMs)
    }

    private fun publish(c: KeyboardCandidate?) {
        current = c?.bounds
        World.keyboardA11y = c?.let {
            val b = it.bounds
            Platform(
                "keyboard", Rect(b.l, b.t, b.r, b.b),
                if (it.kind == KeyboardKind.DOCKED) 0.9f else 0.7f,
                DetectionMethod.ACCESSIBILITY_IME_WINDOW, PlatformType.KEYBOARD_GROUND
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun release(w: AccessibilityWindowInfo) { if (Build.VERSION.SDK_INT < 33) w.recycle() }

    private companion object {
        const val TAG = "MimoKeyboard"
        const val DELAY_MS = 120L          // coalesce the burst of window events a keyboard opening produces
        const val SETTLE_MS = 300L         // one confirmation after a change (slide animation)
        const val HIDE_CONFIRM_MS = 250L   // one confirmation before declaring the keyboard gone
    }
}
