package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class SplitPreviewTest {
    @Test
    fun automaticSectionsRemoveGapsAndKeepPartialEnding() {
        val ranges = automaticSplitRanges(25_500_000, "10", "3")!!
        assertEquals(listOf(VideoRange(0, 10_000_000), VideoRange(13_000_000, 23_000_000)), ranges)
        assertEquals(20_000_000L, ranges.sumOf { it.endUs - it.startUs })
        assertEquals(
            listOf(VideoRange(0, 10_000_000), VideoRange(13_000_000, 17_500_000)),
            automaticSplitRanges(17_500_000, "10", "3"),
        )
    }

    @Test
    fun automaticSectionsHandleBoundariesAndZeroGap() {
        assertEquals(listOf(VideoRange(0, 5_000_000)), automaticSplitRanges(5_000_000, "10", "3"))
        assertEquals(listOf(VideoRange(0, 10_000_000)), automaticSplitRanges(13_000_000, "10", "3"))
        assertEquals(
            listOf(VideoRange(0, 10_000_000), VideoRange(10_000_000, 20_000_000)),
            automaticSplitRanges(20_000_000, "10", "0"),
        )
    }

    @Test
    fun automaticSectionsRejectInvalidInputAndExcessiveParts() {
        assertNull(automaticSplitRanges(10_000_000, "0", "1"))
        assertNull(automaticSplitRanges(10_000_000, "1", "-1"))
        assertNull(automaticSplitRanges(10_000_000, "86401", "0"))
        assertNull(automaticSplitRanges(10_000_000, "1", ""))
        assertEquals(1000, automaticSplitRanges(1_000_000_000, "1", "0")!!.size)
        assertNull(automaticSplitRanges(1_000_001_000, "1", "0"))
    }

    @Test
    fun publishesDurationBeforeAudioAnalysisFinishes() {
        val executor = Executors.newSingleThreadExecutor()
        val audioStarted = CountDownLatch(1)
        val finishAudio = CountDownLatch(1)
        val duration = AtomicLong()
        try {
            val result = executor.submit<List<Float>> {
                analyzeSplitPreview(
                    readDuration = { 10_000_000L },
                    onDuration = duration::set,
                    analyzeAudio = {
                        audioStarted.countDown()
                        check(finishAudio.await(5, TimeUnit.SECONDS))
                        listOf(0.5f)
                    },
                )
            }
            assertTrue(audioStarted.await(5, TimeUnit.SECONDS))
            assertEquals(10_000_000L, duration.get())
            assertFalse(result.isDone)
            finishAudio.countDown()
            assertEquals(listOf(0.5f), result.get(5, TimeUnit.SECONDS))
        } finally {
            finishAudio.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun durationFailureDoesNotStartAudioAnalysis() {
        var audioStarted = false
        assertThrows(IOException::class.java) {
            analyzeSplitPreview(
                readDuration = { throw IOException("duration") },
                onDuration = { throw AssertionError("Unexpected duration") },
                analyzeAudio = { audioStarted = true },
            )
        }
        assertFalse(audioStarted)
    }
}
