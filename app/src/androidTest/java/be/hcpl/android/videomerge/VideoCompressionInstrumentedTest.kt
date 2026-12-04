package be.hcpl.android.videomerge

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class VideoCompressionInstrumentedTest {
    @Test
    fun readsOriginalSizeDurationAndSilentAudioTrack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "compression-info-silent.mp4")
        try {
            instrumentation.context.assets.open("merge-silent-portrait.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            val info = readCompressionSourceInfo(context, Uri.fromFile(input))
            assertEquals(input.length(), info.originalSizeBytes)
            assertTrue(info.durationUs in 1_900_000..2_100_000)
            assertEquals(0, info.audioBitrate)
        } finally {
            input.delete()
        }
    }

    @Test
    fun compressesVideoWithAudioAndLimitsResolution() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = File(context.cacheDir, "compression-fixture.mp4")
        val input = File(context.cacheDir, "compression-input.mp4")
        val output = File(context.cacheDir, "compression-output.mp4")
        try {
            instrumentation.context.assets.open("letterbox-fixture.mp4").use { asset ->
                fixture.outputStream().use { asset.copyTo(it) }
            }
            val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(fixture)))
                .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(720))))
                .build()
            val largeComposition = Composition.Builder(EditedMediaItemSequence.Builder(item).build()).build()
            export(largeComposition, input, CompressionBitrate.LOW_COMPRESSION)
            export(createCompressionComposition(Uri.fromFile(input), CompressionResolution.P480), output, CompressionBitrate.HIGH_COMPRESSION)

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                assertEquals(640, retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt())
                assertEquals(480, retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt())
                assertEquals("yes", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                assertTrue(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() in 1900..2100)
            } finally {
                retriever.release()
            }
        } finally {
            fixture.delete()
            input.delete()
            output.delete()
        }
    }

    private fun export(composition: Composition, output: File, bitrate: CompressionBitrate) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val done = CountDownLatch(1)
        val failure = AtomicReference<ExportException?>()
        lateinit var transformer: Transformer
        instrumentation.runOnMainSync {
            val encoderFactory = compressionEncoderFactory(instrumentation.targetContext, bitrate.bitsPerSecond)
            assertTrue(encoderFactory.videoNeedsEncoding())
            transformer = Transformer.Builder(instrumentation.targetContext)
                .setVideoMimeType(COMPRESSION_VIDEO_MIME_TYPE)
                .setEncoderFactory(encoderFactory)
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
            throw AssertionError("Compression export timed out")
        }
        failure.get()?.let { throw AssertionError("Compression export failed", it) }
    }
}
