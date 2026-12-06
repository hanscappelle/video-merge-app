package be.hcpl.android.videomerge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
