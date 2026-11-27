package dev.reelautonext

/**
 * Hysteresis for "which app's player is on screen". Pure Kotlin so it runs in JVM unit tests.
 * Entering (or switching apps) is immediate; leaving needs [leaveMisses] misses at least [minGapMs] apart,
 * so one bad read (a PiP window taking focus, a view id briefly hidden) doesn't reset the detectors.
 */
class ActiveTracker(
    private val leaveMisses: Int = 2,
    private val minGapMs: Long = 1000,
) {
    var active: String? = null
        private set
    private var misses = 0
    private var lastMissAt = 0L

    /** [seenPkg] = package whose player was just confirmed on screen, or null for a miss. Returns the active package. */
    fun update(seenPkg: String?, nowMs: Long): String? {
        if (seenPkg != null) {
            active = seenPkg
            misses = 0
            return active
        }
        if (active == null) return null
        if (misses == 0 || nowMs - lastMissAt >= minGapMs) {
            misses++
            lastMissAt = nowMs
        }
        if (misses >= leaveMisses) clear()
        return active
    }

    /** Leave immediately (feature turned off). */
    fun clear() {
        active = null
        misses = 0
    }
}
