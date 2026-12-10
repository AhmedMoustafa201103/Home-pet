package com.example.homepet.keyboard

import com.example.homepet.icons.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardGeometryTest {
    private val d = 3f                              // density
    private val portrait = Box(0, 0, 1080, 2400)
    private val landscape = Box(0, 0, 2400, 1080)

    private fun accepted(r: KeyboardCheck) = (r as KeyboardCheck.Accepted).candidate

    @Test fun normalDockedKeyboard_acceptedWithItsOwnTopEdge() {
        val c = accepted(KeyboardGeometry.check(Box(0, 1500, 1080, 2400), portrait, d))
        assertEquals(KeyboardKind.DOCKED, c.kind)
        assertEquals(1500, c.bounds.t)                       // the platform surface is exactly the detected top
        assertEquals(Box(0, 1500, 1080, 2400), c.bounds)
    }

    @Test fun landscapeDockedKeyboard_accepted() {
        val c = accepted(KeyboardGeometry.check(Box(0, 600, 2400, 1080), landscape, d))
        assertEquals(KeyboardKind.DOCKED, c.kind)
    }

    @Test fun floatingKeyboard_usesItsActualBoundsNotTheScreenWidth() {
        val c = accepted(KeyboardGeometry.check(Box(200, 900, 900, 1500), portrait, d))
        assertEquals(KeyboardKind.FLOATING, c.kind)
        assertEquals(Box(200, 900, 900, 1500), c.bounds)
    }

    @Test fun emptyOrOffscreenBounds_meanHidden_notBroken() {
        assertTrue(KeyboardGeometry.check(Box(0, 0, 0, 0), portrait, d) is KeyboardCheck.Hidden)
        assertTrue(KeyboardGeometry.check(Box(0, 2400, 1080, 3300), portrait, d) is KeyboardCheck.Hidden)
    }

    @Test fun halfSlidIn_isRejected_soAPlatformIsNeverBuiltOnATransientRect() {
        assertTrue(KeyboardGeometry.check(Box(0, 1900, 1080, 2800), portrait, d) is KeyboardCheck.Rejected)
    }

    @Test fun implausibleShapes_areRejected() {
        assertTrue(KeyboardGeometry.check(Box(0, 2300, 1080, 2400), portrait, d) is KeyboardCheck.Rejected)   // 33dp strip
        assertTrue(KeyboardGeometry.check(Box(0, 100, 1080, 2400), portrait, d) is KeyboardCheck.Rejected)    // full-screen IME
        assertTrue(KeyboardGeometry.check(Box(300, 1500, 600, 2000), portrait, d) is KeyboardCheck.Rejected)  // 100dp wide
        assertTrue(KeyboardGeometry.check(Box(0, 300, 1080, 900), portrait, d) is KeyboardCheck.Rejected)     // full-width panel at the top
    }

    @Test fun emptyScreen_isRejected() {
        assertTrue(KeyboardGeometry.check(Box(0, 1500, 1080, 2400), Box(0, 0, 0, 0), d) is KeyboardCheck.Rejected)
    }

    @Test fun jitterIsIgnored_realMovesAreNot() {
        val a = Box(0, 1500, 1080, 2400)
        assertTrue(KeyboardGeometry.sameGeometry(a, Box(0, 1503, 1080, 2400), 12))
        assertFalse(KeyboardGeometry.sameGeometry(a, Box(0, 1400, 1080, 2400), 12))   // suggestion row appeared: re-target
        assertTrue(KeyboardGeometry.sameGeometry(null, null, 12))
        assertFalse(KeyboardGeometry.sameGeometry(a, null, 12))
    }
}
