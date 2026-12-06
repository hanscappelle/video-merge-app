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

    @Test
    fun splitPreviewPositionFollowsSliderAndStaysInsideVideo() {
        assertEquals(0L, splitPreviewPositionUs(4_000_000, 0f))
        assertEquals(1_000_000L, splitPreviewPositionUs(4_000_000, 0.25f))
        assertEquals(3_999_999L, splitPreviewPositionUs(4_000_000, 1f))
        assertThrows(IllegalArgumentException::class.java) { splitPreviewPositionUs(0, 0f) }
        assertThrows(IllegalArgumentException::class.java) { splitPreviewPositionUs(1, Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { splitPreviewPositionUs(1, 1.1f) }
    }
}