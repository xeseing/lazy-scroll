package dev.reelautonext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActiveTrackerTest {
    private val yt = "com.google.android.youtube"
    private val ig = "com.instagram.android"

    @Test
    fun entersImmediately() {
        val t = ActiveTracker()
        assertNull(t.update(null, 0))
        assertEquals(yt, t.update(yt, 100))
    }

    @Test
    fun singleMiss_staysActive() {
        val t = ActiveTracker()
        t.update(yt, 0)
        assertEquals(yt, t.update(null, 1000))
        assertEquals(yt, t.update(yt, 2000)) // re-confirmed: miss count cleared
        assertEquals(yt, t.update(null, 3000))
        assertEquals(yt, t.update(yt, 4000))
    }

    @Test
    fun leavesAfterTwoMissesAtLeastOneSecondApart() {
        val t = ActiveTracker()
        t.update(yt, 0)
        assertEquals(yt, t.update(null, 1000))
        assertEquals(yt, t.update(null, 1350)) // too soon: still one miss
        assertEquals(yt, t.update(null, 1700))
        assertNull(t.update(null, 2000)) // second miss, 1 s after the first
    }

    @Test
    fun deviceFlappingPattern_neverLeaves() {
        // Device log: null / YT alternating every 1-2 s.
        val t = ActiveTracker()
        t.update(yt, 0)
        for (i in 0 until 10) {
            assertEquals(yt, t.update(null, 2000L * i + 1000))
            assertEquals(yt, t.update(yt, 2000L * i + 2000))
        }
    }

    @Test
    fun switchingAppsIsImmediate() {
        val t = ActiveTracker()
        t.update(ig, 0)
        assertEquals(yt, t.update(yt, 100))
    }

    @Test
    fun clearLeavesImmediately() {
        val t = ActiveTracker()
        t.update(ig, 0)
        t.clear()
        assertNull(t.active)
        assertNull(t.update(null, 100))
    }
}
