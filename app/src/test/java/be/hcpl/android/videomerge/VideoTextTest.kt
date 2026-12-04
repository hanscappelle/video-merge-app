package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoTextTest {
    @Test
    fun parsesWholeSecondDurationsWithinAllowedRange() {
        assertEquals(1_000_000L, parseOverlayDurationUs("1"))
        assertEquals(86_400_000_000L, parseOverlayDurationUs("86400"))
        listOf("", "0", "-1", "1.5", "86401", "99999999999999999999999").forEach {
            assertNull(parseOverlayDurationUs(it))
        }
    }
}
