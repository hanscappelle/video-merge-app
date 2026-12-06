package be.hcpl.android.videomerge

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
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class SilenceTrimInstrumentedTest {
    @Test
    fun splitPreviewReadsFramesAtDifferentPositions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "split-preview-input.mp4")
        try {
            instrumentation.context.assets.open("split-frame-fixture.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            val uri = Uri.fromFile(input)
            val early = loadVideoFrame(context, uri, splitPreviewPositionUs(2_000_000, 0.1f))
            val late = loadVideoFrame(context, uri, splitPreviewPositionUs(2_000_000, 0.8f))
            try {
                assertTrue("Different positions should show different frames", !early.sameAs(late))
                assertTrue(early.width <= 640 && early.height <= 360)
                assertTrue(late.width <= 640 && late.height <= 360)
            } finally {
                early.recycle()
                late.recycle()
            }
            val last = loadVideoFrame(context, uri, splitPreviewPositionUs(2_000_000, 1f))
            last.recycle()
        } finally {
            input.delete()
        }
    }

    @Test
    fun detectsSilenceAndExportsSynchronizedVideo() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "silence-test-input.mp4")
        val output = File(context.cacheDir, "silence-test-output.mp4")
        val done = CountDownLatch(1)
        val failure = AtomicReference<ExportException?>()
        try {
            instrumentation.context.assets.open("silence-fixture.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            val ranges = analyzeSilence(context, Uri.fromFile(input), -35f, 2, 2)
            assertEquals(2, ranges.size)
            assertTrue("Unexpected first cut: ${ranges[0]}", ranges[0].endUs in 1_000_000L..1_350_000L)
            assertTrue("Unexpected second cut: ${ranges[1]}", ranges[1].startUs in 2_650_000L..3_000_000L)
            val audioGain = calculateOutputNormalizationGain(analyzeAudioLevel(context, Uri.fromFile(input), ranges))
            lateinit var transformer: Transformer
            instrumentation.runOnMainSync {
                transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) { done.countDown() }
                    override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                        failure.set(exception)
                        done.countDown()
                    }
                }).build()
                transformer.start(createTrimComposition(Uri.fromFile(input), ranges, audioGain), output.absolutePath)
            }
            if (!done.await(90, TimeUnit.SECONDS)) {
                instrumentation.runOnMainSync { transformer.cancel() }
                throw AssertionError("Silence trim timed out")
            }
            failure.get()?.let { throw AssertionError("Silence trim failed", it) }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                assertTrue("Unexpected trimmed duration: $duration", duration in 1900..2700)
                assertEquals("yes", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                assertEquals("yes", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
            } finally {
                retriever.release()
            }
        } finally {
            input.delete()
            output.delete()
        }
    }

    @Test
    fun exportsManualSplitPartsAsSeparateVideos() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "manual-split-input.mp4")
        val outputs = listOf(
            File(context.cacheDir, "manual-split-part-1.mp4"),
            File(context.cacheDir, "manual-split-part-2.mp4"),
        )
        try {
            instrumentation.context.assets.open("silence-fixture.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            val uri = Uri.fromFile(input)
            val durationUs = readVideoDurationUs(context, uri)
            val ranges = calculateSplitRanges(durationUs, listOf(durationUs / 2))
            assertEquals(2, ranges.size)
            ranges.forEachIndexed { index, range ->
                val done = CountDownLatch(1)
                val failure = AtomicReference<ExportException?>()
                lateinit var transformer: Transformer
                instrumentation.runOnMainSync {
                    transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, result: ExportResult) { done.countDown() }
                        override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                            failure.set(exception)
                            done.countDown()
                        }
                    }).build()
                    transformer.start(createTrimComposition(uri, listOf(range)), outputs[index].absolutePath)
                }
                if (!done.await(90, TimeUnit.SECONDS)) {
                    instrumentation.runOnMainSync { transformer.cancel() }
                    throw AssertionError("Manual split part ${index + 1} timed out")
                }
                failure.get()?.let { throw AssertionError("Manual split part ${index + 1} failed", it) }
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(outputs[index].absolutePath)
                    val actualMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                    val expectedMs = (range.endUs - range.startUs) / 1_000
                    assertTrue("Unexpected part duration: $actualMs", kotlin.math.abs(actualMs - expectedMs) < 250)
                } finally {
                    retriever.release()
                }
            }
        } finally {
            input.delete()
            outputs.forEach(File::delete)
        }
    }

    @Test
    fun reportsVideoWithoutAudio() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "silence-test-no-audio.mp4")
        try {
            instrumentation.context.assets.open("merge-silent-portrait.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            assertThrows(IOException::class.java) { analyzeSilence(context, Uri.fromFile(input), -35f, 0, 0) }
        } finally {
            input.delete()
        }
    }
}