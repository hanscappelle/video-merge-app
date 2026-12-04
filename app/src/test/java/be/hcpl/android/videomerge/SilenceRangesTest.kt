package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Test

class SilenceRangesTest {
    private val frames = (0L..11L).map { it * 100_000 }

    @Test
    fun preservesRequestedFramesAroundSilence() {
        val windows = listOf(
            AudioWindow(0, 400_000, 0.1),
            AudioWindow(400_000, 900_000, 0.0),
            AudioWindow(900_000, 1_200_000, 0.1),
        )
        assertEquals(
            listOf(VideoRange(0, 500_000), VideoRange(700_000, 1_200_000)),
            calculateKeptRanges(windows, frames, 1_200_000, -35f, 1, 2),
        )
    }

    @Test
    fun keepsShortPausesAndReportsFullySilentVideos() {
        val shortPause = listOf(AudioWindow(0, 200_000, 0.1), AudioWindow(200_000, 400_000, 0.0), AudioWindow(400_000, 1_200_000, 0.1))
        assertEquals(listOf(VideoRange(0, 1_200_000)), calculateKeptRanges(shortPause, frames, 1_200_000, -35f, 0, 0))
        assertEquals(emptyList<VideoRange>(), calculateKeptRanges(listOf(AudioWindow(0, 1_200_000, 0.0)), frames, 1_200_000, -35f, 0, 0))
    }

    @Test
    fun usesActualFrameTimestampsForPadding() {
        val variableFrames = listOf(0L, 80_000L, 210_000L, 400_000L, 600_000L, 850_000L, 1_000_000L)
        val windows = listOf(AudioWindow(0, 210_000, 0.1), AudioWindow(210_000, 850_000, 0.0), AudioWindow(850_000, 1_200_000, 0.1))
        assertEquals(
            listOf(VideoRange(0, 400_000), VideoRange(600_000, 1_200_000)),
            calculateKeptRanges(windows, variableFrames, 1_200_000, -35f, 1, 1),
        )
    }

    @Test
    fun normalizesClipRmsWithPeakHeadroomAndLeavesSilentClipsAlone() {
        val gains = calculateAudioNormalizationGains(
            listOf(AudioLevel(0.1, 0.8), AudioLevel(0.4, 0.4), AudioLevel(0.0, 0.0), null),
        )
        assertEquals(0.98 / 0.8, gains[0].toDouble(), 0.001)
        assertEquals(0.5, gains[1].toDouble(), 0.001)
        assertEquals(1f, gains[2])
        assertEquals(1f, gains[3])
    }
}