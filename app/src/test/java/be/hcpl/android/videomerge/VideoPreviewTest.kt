package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoPreviewTest {
    @Test
    fun formatsClipDurations() {
        assertEquals("0:05", formatDuration(5_500))
        assertEquals("1:05", formatDuration(65_000))
        assertEquals("1:01:01", formatDuration(3_661_000))
    }
}