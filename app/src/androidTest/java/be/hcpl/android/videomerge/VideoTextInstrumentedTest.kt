package be.hcpl.android.videomerge

import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class VideoTextInstrumentedTest {
    @Test
    fun rejectsInvalidTextAndDuration() {
        assertThrows(IllegalArgumentException::class.java) { createTextComposition(Uri.EMPTY, " ") }
        assertThrows(IllegalArgumentException::class.java) { createTextComposition(Uri.EMPTY, "x".repeat(101)) }
        assertThrows(IllegalArgumentException::class.java) { createTextComposition(Uri.EMPTY, "text", 0) }
    }

    @Test
    fun centeredTextAppearsForSelectedDurationAndAudioIsPreserved() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "text-test-input.mp4")
        val timed = File(context.cacheDir, "text-test-timed.mp4")
        val full = File(context.cacheDir, "text-test-full.mp4")
        val bottomRight = File(context.cacheDir, "text-test-bottom-right.mp4")
        try {
            instrumentation.context.assets.open("letterbox-fixture.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            export(createTextComposition(Uri.fromFile(input), "TEST", 1_000_000), timed)
            export(createTextComposition(Uri.fromFile(input), "TEST"), full)
            export(
                createTextComposition(Uri.fromFile(input), "TEST", placement = TextPlacement.BOTTOM_RIGHT),
                bottomRight,
            )
            fun whitePixels(file: File, timeUs: Long, bottomRight: Boolean = false): Int {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    assertEquals("yes", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                    val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: throw AssertionError("Missing video frame")
                    return try {
                        var count = 0
                        val yRange = if (bottomRight) frame.height * 3 / 5 until frame.height * 19 / 20
                            else frame.height * 3 / 10 until frame.height * 7 / 10
                        val xRange = if (bottomRight) frame.width * 3 / 5 until frame.width * 19 / 20
                            else frame.width / 5 until frame.width * 4 / 5
                        for (y in yRange) {
                            for (x in xRange) {
                                val color = frame.getPixel(x, y)
                                if (Color.red(color) > 200 && Color.green(color) > 200 && Color.blue(color) > 200) count++
                            }
                        }
                        count
                    } finally {
                        frame.recycle()
                    }
                } finally {
                    retriever.release()
                }
            }
            val early = whitePixels(timed, 500_000)
            val late = whitePixels(timed, 1_500_000)
            val fullLate = whitePixels(full, 1_500_000)
            val bottomRightPixels = whitePixels(bottomRight, 500_000, bottomRight = true)
            assertTrue("Text should be visible before the cutoff: $early vs $late", early > late + 40)
            assertTrue("Text should remain for the full-duration option: $fullLate vs $late", fullLate > late + 40)
            assertTrue("Small text should be visible in the bottom-right corner: $bottomRightPixels", bottomRightPixels > 40)
        } finally {
            input.delete()
            timed.delete()
            full.delete()
            bottomRight.delete()
        }
    }

    private fun export(composition: Composition, output: File) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val done = CountDownLatch(1)
        val failure = AtomicReference<ExportException?>()
        lateinit var transformer: Transformer
        instrumentation.runOnMainSync {
            transformer = Transformer.Builder(instrumentation.targetContext)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) { done.countDown() }
                    override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                        failure.set(exception)
                        done.countDown()
                    }
                }).build()
            transformer.start(composition, output.absolutePath)
        }
        if (!done.await(90, TimeUnit.SECONDS)) {
            instrumentation.runOnMainSync { transformer.cancel() }
            throw AssertionError("Text export timed out")
        }
        failure.get()?.let { throw AssertionError("Text export failed", it) }
    }
}
