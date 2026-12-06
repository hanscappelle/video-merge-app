package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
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

    @Test
    fun normalizesTrimOutputToTargetWithoutClipping() {
        assertEquals(2f, calculateOutputNormalizationGain(AudioLevel(0.05, 0.25)), 0.001f)
        assertEquals(0.98f / 0.9f, calculateOutputNormalizationGain(AudioLevel(0.05, 0.9)), 0.001f)
        assertEquals(1f, calculateOutputNormalizationGain(null))
    }

    @Test
    fun previewShowsRemovedGapsAndQuietPadding() {
        val windows = (0 until 60).map { index ->
            val start = index * 20_000L
            AudioWindow(start, start + 20_000, if (start in 400_000 until 900_000) 0.0 else 0.1)
        }
        val analysis = SilenceAnalysis(windows, frames, 1_200_000)
        val preview = calculateSilencePreview(analysis, -35f, 1, 2)
        assertEquals(1, preview.gapCount)
        assertEquals(200_000L, preview.removedDurationUs)
        assertEquals(300_000L, preview.paddingDurationUs)
        assertTrue(preview.hasAudibleAudio)
        assertTrue(silenceTimelineSamples(preview, 0, preview.durationUs).isNotEmpty())
    }

    @Test
    fun zoomedTimelineResamplesOriginalWindowsWithoutChangingCuts() {
        val windows = (0 until 1_000).map { index ->
            val start = index * 20_000L
            AudioWindow(start, start + 20_000, if (index in 400 until 450) 0.0 else 0.1)
        }
        val analysis = SilenceAnalysis(windows, (0 until 200).map { it * 100_000L }, 20_000_000L)
        val preview = calculateSilencePreview(analysis, -35f, 0, 0)
        val full = silenceTimelineSamples(preview, 0, preview.durationUs)
        val zoomed = silenceTimelineSamples(preview, 8_000_000, 10_000_000)
        assertEquals(480, full.size)
        assertEquals(100, zoomed.size)
        assertTrue(zoomed.take(50).all { it.state == SilenceWindowState.REMOVED })
        assertTrue(zoomed.drop(50).all { it.state == SilenceWindowState.AUDIO })
        assertEquals(listOf(VideoRange(0, 8_000_000), VideoRange(9_000_000, 20_000_000)), preview.retainedRanges)
        assertEquals(1, silenceTimelineSamples(preview, 19_999_999, 20_000_000).size)
        assertEquals(2, silenceTimelineSamples(preview, 7_999_999, 8_000_001).size)
        assertThrows(IllegalArgumentException::class.java) { silenceTimelineSamples(preview, 1, 1) }
    }

    @Test
    fun zoomViewportCoversFullClipAndScrollsToBothEdges() {
        assertEquals(VideoRange(0, 20_000_000), silenceTimelineViewport(20_000_000, 1, 0.5f))
        assertEquals(VideoRange(0, 5_000_000), silenceTimelineViewport(20_000_000, 4, 0f))
        assertEquals(VideoRange(7_500_000, 12_500_000), silenceTimelineViewport(20_000_000, 4, 0.5f))
        assertEquals(VideoRange(15_000_000, 20_000_000), silenceTimelineViewport(20_000_000, 4, 1f))
        assertEquals(VideoRange(0, 1), silenceTimelineViewport(1, 64, 1f))
        assertThrows(IllegalArgumentException::class.java) { silenceTimelineViewport(20, 0, 0f) }
    }

    @Test
    fun audioTimelineSamplesDownsampleToPeakLevels() {
        val windows = listOf(
            AudioWindow(0, 20_000, 0.001),
            AudioWindow(20_000, 40_000, 0.1),
            AudioWindow(40_000, 60_000, 0.01),
            AudioWindow(60_000, 80_000, 0.2),
        )
        val samples = calculateAudioTimelineSamples(windows, maxSamples = 2)
        assertEquals(2, samples.size)
        assertEquals(2f / 3f, samples[0], 0.001f)
        assertEquals((20.0 * kotlin.math.log10(0.2) + 60.0).toFloat() / 60f, samples[1], 0.001f)
        assertTrue(calculateAudioTimelineSamples(emptyList()).isEmpty())
    }

    @Test
    fun createsSequentialSegmentsFromManualCutPoints() {
        assertEquals(
            listOf(VideoRange(0, 2_000_000), VideoRange(2_000_000, 5_000_000), VideoRange(5_000_000, 8_000_000)),
            calculateSplitRanges(8_000_000, listOf(5_000_000, 2_000_000)),
        )
    }
}