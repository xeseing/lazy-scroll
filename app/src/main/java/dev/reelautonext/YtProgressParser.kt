package dev.reelautonext

/**
 * Parses YouTube Shorts' time-bar description, e.g. "0 minutes 3 seconds of 1 minute 14 seconds" -> (3000, 74000).
 * Pure Kotlin so it runs in JVM unit tests. English UI only; anything else gives null (no auto-skip, never a false one).
 */
object YtProgressParser {
    private val UNITS = listOf(
        Regex("""(\d+)\s*hour""", RegexOption.IGNORE_CASE) to 3_600_000L,
        Regex("""(\d+)\s*minute""", RegexOption.IGNORE_CASE) to 60_000L,
        Regex("""(\d+)\s*second""", RegexOption.IGNORE_CASE) to 1_000L,
    )

    /** (posMs, durMs), or null if the text doesn't look like "<time> of <time>" with a positive duration. */
    fun parse(desc: String): Pair<Long, Long>? {
        val parts = desc.split(" of ", ignoreCase = true)
        if (parts.size != 2) return null
        val pos = toMs(parts[0]) ?: return null
        val dur = toMs(parts[1]) ?: return null
        return if (dur > 0) pos to dur else null
    }

    private fun toMs(s: String): Long? {
        var found = false
        var total = 0L
        for ((re, unitMs) in UNITS) {
            val n = re.find(s)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            found = true
            total += n * unitMs
        }
        return if (found) total else null
    }
}
