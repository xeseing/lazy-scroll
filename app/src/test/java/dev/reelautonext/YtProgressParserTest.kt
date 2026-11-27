package dev.reelautonext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YtProgressParserTest {
    @Test
    fun minutesAndSeconds() =
        assertEquals(3000L to 74000L, YtProgressParser.parse("0 minutes 3 seconds of 1 minute 14 seconds"))

    @Test
    fun singularUnitsAtEnd() =
        assertEquals(60000L to 60000L, YtProgressParser.parse("1 minute 0 seconds of 1 minute 0 seconds"))

    @Test
    fun secondsOnly() = assertEquals(5000L to 30000L, YtProgressParser.parse("5 seconds of 30 seconds"))

    @Test
    fun hours() = assertEquals(
        3_723_000L to 7_200_000L,
        YtProgressParser.parse("1 hour 2 minutes 3 seconds of 2 hours 0 minutes 0 seconds"),
    )

    @Test
    fun garbageAndEmpty_areNull() {
        assertNull(YtProgressParser.parse(""))
        assertNull(YtProgressParser.parse("like this video along with 27K other people"))
        assertNull(YtProgressParser.parse("minutes of seconds"))
        assertNull(YtProgressParser.parse("3 seconds of 0 seconds")) // zero duration
        assertNull(YtProgressParser.parse("3 seconds"))
    }
}
