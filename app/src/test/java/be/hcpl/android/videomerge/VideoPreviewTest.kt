package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoPreviewTest {
    @Test
    fun formatsClipDurations() {
        assertEquals("0:05", formatDuration(5_500))
        assertEquals("1:05", formatDuration(65_000))
        assertEquals("1:01:01", formatDuration(3_661_000))
    }

    @Test
    fun sumsDurationsBeforeFormatting() {
        assertEquals(0L, totalDurationMs(emptyList()))
        assertEquals("0:03", formatDuration(totalDurationMs(listOf(1_600, 1_600))))
        assertEquals("1:01:01", formatDuration(totalDurationMs(listOf(3_600_000, 61_000))))
    }

    @Test
    fun rejectsInvalidOrOverflowingDurations() {
        assertThrows(IllegalArgumentException::class.java) { totalDurationMs(listOf(-1)) }
        assertThrows(ArithmeticException::class.java) { totalDurationMs(listOf(Long.MAX_VALUE, 1)) }
    }
}