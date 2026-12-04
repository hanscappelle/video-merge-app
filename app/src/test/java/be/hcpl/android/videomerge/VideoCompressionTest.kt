package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoCompressionTest {
    @Test
    fun scalesShortEdgeWithoutChangingOrientation() {
        assertEquals(1280 to 720, compressedDimensions(1920, 1080, 720))
        assertEquals(720 to 1280, compressedDimensions(1080, 1920, 720))
        assertEquals(640 to 480, compressedDimensions(1920, 1440, 480))
        assertEquals(854 to 480, compressedDimensions(1920, 1080, 480))
    }

    @Test
    fun retainsOriginalOrSmallerDimensions() {
        assertEquals(320 to 240, compressedDimensions(320, 240, 720))
        assertEquals(1920 to 1080, compressedDimensions(1920, 1080, null))
        assertThrows(IllegalArgumentException::class.java) { compressedDimensions(0, 240, 720) }
        assertThrows(IllegalArgumentException::class.java) { compressedDimensions(320, 240, 0) }
    }

    @Test
    fun compressionLevelsRequestIncreasingBitrates() {
        assertEquals(1_000_000, CompressionBitrate.HIGH_COMPRESSION.bitsPerSecond)
        assertEquals(2_500_000, CompressionBitrate.MEDIUM.bitsPerSecond)
        assertEquals(5_000_000, CompressionBitrate.LOW_COMPRESSION.bitsPerSecond)
    }

    @Test
    fun estimatesVideoAndAudioUsingDurationAndBitrate() {
        assertEquals(15_960_000L, estimateCompressionBytes(120_000_000, 1_000_000, 64_000))
        assertEquals(37_500_000L, estimateCompressionBytes(120_000_000, 2_500_000, 0))
        assertEquals(75_000_000L, estimateCompressionBytes(120_000_000, 5_000_000, null))
        assertEquals(187_500L, estimateCompressionBytes(1_500_000, 1_000_000, 0))
        assertThrows(IllegalArgumentException::class.java) { estimateCompressionBytes(0, 1_000_000, 0) }
        assertThrows(IllegalArgumentException::class.java) { estimateCompressionBytes(1, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { estimateCompressionBytes(1, 1, -1) }
    }

    @Test
    fun resolutionAndCompressionDetermineRequestedBitrateAndEstimate() {
        val medium720 = compressionTargetBitrate(1920, 1080, CompressionResolution.P720, CompressionBitrate.MEDIUM)
        val medium480 = compressionTargetBitrate(1920, 1080, CompressionResolution.P480, CompressionBitrate.MEDIUM)
        val medium1080 = compressionTargetBitrate(1920, 1080, CompressionResolution.P1080, CompressionBitrate.MEDIUM)
        assertEquals(2_500_000, medium720)
        assertEquals(1_111_111, medium480)
        assertEquals(5_625_000, medium1080)
        assertEquals(16_666_665L, estimateCompressionBytes(120_000_000, medium480, 0))
        assertEquals(37_500_000L, estimateCompressionBytes(120_000_000, medium720, 0))
        assertEquals(5_000_000, compressionTargetBitrate(1080, 1920, CompressionResolution.P720, CompressionBitrate.LOW_COMPRESSION))
        assertEquals(250_000, compressionTargetBitrate(320, 240, CompressionResolution.P480, CompressionBitrate.HIGH_COMPRESSION))
        assertEquals(
            compressionTargetBitrate(640, 480, CompressionResolution.ORIGINAL, CompressionBitrate.MEDIUM),
            compressionTargetBitrate(640, 480, CompressionResolution.P720, CompressionBitrate.MEDIUM),
        )
        assertEquals(20_000_000, compressionTargetBitrate(7680, 4320, CompressionResolution.ORIGINAL, CompressionBitrate.LOW_COMPRESSION))
    }
}
