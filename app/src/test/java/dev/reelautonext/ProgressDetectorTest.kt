package dev.reelautonext

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressDetectorTest {
    private val dur = 21200L

    @Test
    fun normalReel_firesAtEndMargin() {
        val d = ProgressDetector()
        assertFalse(d.onProgress(1000, dur))
        assertFalse(d.onProgress(10000, dur))
        assertFalse(d.onProgress(20800, dur)) // 400 ms left
        assertTrue(d.onProgress(20950, dur)) // 250 ms left
    }

    @Test
    fun wrap_firesWhenPositionJumpsBack() {
        val d = ProgressDetector()
        assertFalse(d.onProgress(20534, dur))
        assertTrue(d.onProgress(439, dur))
    }

    @Test
    fun midReel_noFireIncludingSmallBackwardJitter() {
        val d = ProgressDetector()
        assertFalse(d.onProgress(1000, dur))
        assertFalse(d.onProgress(5000, dur))
        assertFalse(d.onProgress(4900, dur))
        assertFalse(d.onProgress(6000, dur))
        assertFalse(d.onProgress(15000, dur))
    }

    @Test
    fun manualBackwardScrub_doesNotFire() {
        val d = ProgressDetector()
        assertFalse(d.onProgress(1000, dur))
        assertFalse(d.onProgress(15000, dur))
        assertFalse(d.onProgress(2000, dur)) // user dragged back 13 s
        assertFalse(d.onProgress(19000, dur))
        assertFalse(d.onProgress(500, dur)) // dragged from 19 s to start: not near end, no fire
    }

    @Test
    fun firesOnlyOncePerReel() {
        val d = ProgressDetector()
        assertFalse(d.onProgress(1000, dur))
        assertTrue(d.onProgress(20950, dur))
        assertFalse(d.onProgress(21100, dur)) // still at end
        assertFalse(d.onProgress(300, dur)) // wrap after firing
        assertFalse(d.onProgress(20950, dur)) // end again
    }

    @Test
    fun newDuration_resetsAndFirstReadingDoesNotFire() {
        val d = ProgressDetector()
        assertFalse(d.onProgress(1000, dur))
        assertTrue(d.onProgress(20950, dur))
        // New reel (15 s). Small pos after a large one would look like a wrap without the reset.
        assertFalse(d.onProgress(100, 15000))
        assertFalse(d.onProgress(7000, 15000))
        assertTrue(d.onProgress(14800, 15000)) // fired flag was cleared by the new duration
    }

    @Test
    fun secondResolution_youtube_firesOnlyAtRestartOrFullEnd() {
        val yt = 74000L
        val d = ProgressDetector()
        assertFalse(d.onProgress(70000, yt))
        assertFalse(d.onProgress(72000, yt))
        assertFalse(d.onProgress(73000, yt)) // 1 s left: the 300 ms end margin must not fire a second early
        assertTrue(d.onProgress(0, yt)) // restarted: the short has finished

        val d2 = ProgressDetector()
        assertFalse(d2.onProgress(73000, yt))
        assertTrue(d2.onProgress(74000, yt)) // "1 minute 14 seconds of 1 minute 14 seconds"
    }

    @Test
    fun sparseYoutubeReadings_wrapStillFires() {
        val yt = 74000L
        val d = ProgressDetector()
        assertFalse(d.onProgress(60000, yt))
        assertFalse(d.onProgress(72000, yt)) // last reading 2 s before the end
        assertTrue(d.onProgress(1000, yt)) // next one already 1 s into the replay
    }

    @Test
    fun nonPositiveDuration_ignored() {
        val d = ProgressDetector()
        assertFalse(d.onProgress(1000, dur))
        assertFalse(d.onProgress(20950, 0))
        assertFalse(d.onProgress(20950, -1))
        // ignored readings did not replace the stored reel, so the real end still fires
        assertTrue(d.onProgress(20950, dur))
    }
}
