package dev.reelautonext

import kotlin.math.abs

/**
 * Decides when a reel has finished from its playback position (Instagram's scrubber SeekBar).
 * Pure Kotlin (no Android) so it runs in JVM unit tests. Returns true when the app should swipe.
 */
class ProgressDetector(
    private val endMarginMs: Long = 300,
    private val newReelDurDeltaMs: Long = 50,
) {
    private var prevPos = 0L
    private var prevDur = -1L // -1 = no previous reading
    private var fired = false

    fun reset() {
        prevPos = 0L
        prevDur = -1L
        fired = false
    }

    fun onProgress(posMs: Long, durMs: Long): Boolean {
        if (durMs <= 0) return false
        if (prevDur < 0 || abs(durMs - prevDur) > newReelDurDeltaMs) {
            // First reading, or a different duration = new reel: just remember it.
            reset()
            prevPos = posMs
            prevDur = durMs
            return false
        }
        // Restarted: last reading was near the end and this one is near the start (we missed the last few hundred ms).
        // Requiring both edges keeps a manual backward scrub from counting as a loop.
        // Edge scales with length (1.5-3 s, at most a third) so YouTube's whole-second, possibly sparse readings
        // (e.g. 72 s -> 1 s on a 74 s short) still count, while a 19 s -> 0.5 s scrub on a 21 s reel does not.
        val edge = (durMs / 10).coerceIn(1500L, 3000L).coerceAtMost(durMs / 3)
        val wrapped = prevPos >= durMs - edge && posMs <= edge
        prevPos = posMs
        prevDur = durMs
        if (fired) return false
        if (posMs >= durMs - endMarginMs || wrapped) {
            fired = true
            return true
        }
        return false
    }
}
