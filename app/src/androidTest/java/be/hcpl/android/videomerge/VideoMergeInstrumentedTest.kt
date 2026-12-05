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
class VideoMergeInstrumentedTest {
    @Test
    fun requiresAtLeastTwoClips() {
        assertThrows(IllegalArgumentException::class.java) { createVideoMergeComposition(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { createVideoMergeComposition(listOf(Uri.EMPTY)) }
    }

    @Test
    fun fadesThroughBlackBetweenClips() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val red = File(context.cacheDir, "fade-test-red.mp4")
        val blue = File(context.cacheDir, "fade-test-blue.mp4")
        val output = File(context.cacheDir, "fade-test-output.mp4")
        val endOnlyOutput = File(context.cacheDir, "fade-test-end-only-output.mp4")
        val done = CountDownLatch(1)
        val failure = AtomicReference<ExportException?>()
        try {
            instrumentation.context.assets.open("letterbox-fixture.mp4").use { asset -> red.outputStream().use { asset.copyTo(it) } }
            instrumentation.context.assets.open("merge-silent-portrait.mp4").use { asset -> blue.outputStream().use { asset.copyTo(it) } }
            lateinit var transformer: Transformer
            instrumentation.runOnMainSync {
                transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) { done.countDown() }
                    override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                        failure.set(exception)
                        done.countDown()
                    }
                }).build()
                transformer.start(createVideoMergeComposition(listOf(Uri.fromFile(red), Uri.fromFile(blue)), listOf(2_000_000, 2_000_000)), output.absolutePath)
            }
            if (!done.await(90, TimeUnit.SECONDS)) {
                instrumentation.runOnMainSync { transformer.cancel() }
                throw AssertionError("Fade export timed out")
            }
            failure.get()?.let { throw AssertionError("Fade export failed", it) }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                fun pixel(timeUs: Long): Int {
                    val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: throw AssertionError("Missing frame")
                    return try { frame.getPixel(frame.width / 2, frame.height / 2) } finally { frame.recycle() }
                }
                assertTrue("First clip should be visible", Color.red(pixel(1_000_000)) > 180)
                assertTrue("First clip should fade out", Color.red(pixel(1_900_000)) < 120)
                assertTrue("Second clip should fade in", Color.blue(pixel(2_100_000)) < 120)
                assertTrue("Second clip should be visible", Color.blue(pixel(3_000_000)) > 180)
            } finally {
                retriever.release()
            }

            val endOnlyDone = CountDownLatch(1)
            val endOnlyFailure = AtomicReference<ExportException?>()
            lateinit var endOnlyTransformer: Transformer
            instrumentation.runOnMainSync {
                endOnlyTransformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) { endOnlyDone.countDown() }
                    override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                        endOnlyFailure.set(exception)
                        endOnlyDone.countDown()
                    }
                }).build()
                endOnlyTransformer.start(
                    createVideoMergeComposition(
                        listOf(Uri.fromFile(red), Uri.fromFile(blue)),
                        listOf(2_000_000, 2_000_000),
                        fadeOutAtEnd = true,
                        fadeBetweenClips = false,
                    ),
                    endOnlyOutput.absolutePath,
                )
            }
            if (!endOnlyDone.await(90, TimeUnit.SECONDS)) {
                instrumentation.runOnMainSync { endOnlyTransformer.cancel() }
                throw AssertionError("Fade-to-black-at-end export timed out")
            }
            endOnlyFailure.get()?.let { throw AssertionError("Fade-to-black-at-end export failed", it) }
            val endOnlyRetriever = MediaMetadataRetriever()
            try {
                endOnlyRetriever.setDataSource(endOnlyOutput.absolutePath)
                fun pixel(timeUs: Long): Int {
                    val frame = endOnlyRetriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: throw AssertionError("Missing frame")
                    return try { frame.getPixel(frame.width / 2, frame.height / 2) } finally { frame.recycle() }
                }
                assertTrue("First clip should not fade between clips", Color.red(pixel(1_900_000)) > 180)
                assertTrue("Last clip should fade to black", Color.blue(pixel(3_900_000)) < 120)
            } finally {
                endOnlyRetriever.release()
            }
        } finally {
            red.delete()
            blue.delete()
            output.delete()
            endOnlyOutput.delete()
        }
    }

    @Test
    fun mergesThreeClipsInOrderWithMixedOrientationAndAudio() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val portrait = File(context.cacheDir, "merge-test-portrait.mp4")
        val landscape = File(context.cacheDir, "merge-test-landscape.mp4")
        val stereo = File(context.cacheDir, "merge-test-stereo.mp4")
        val output = File(context.cacheDir, "merge-test-output.mp4")
        val done = CountDownLatch(1)
        val failure = AtomicReference<ExportException?>()
        try {
            instrumentation.context.assets.open("merge-silent-portrait.mp4").use { input ->
                portrait.outputStream().use { input.copyTo(it) }
            }
            instrumentation.context.assets.open("letterbox-fixture.mp4").use { input ->
                landscape.outputStream().use { input.copyTo(it) }
            }
            instrumentation.context.assets.open("merge-stereo-portrait.mp4").use { input ->
                stereo.outputStream().use { input.copyTo(it) }
            }
            lateinit var transformer: Transformer
            instrumentation.runOnMainSync {
                transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, result: ExportResult) {
                            done.countDown()
                        }

                        override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                            failure.set(exception)
                            done.countDown()
                        }
                    }).build()
                transformer.start(
                    createVideoMergeComposition(listOf(Uri.fromFile(portrait), Uri.fromFile(landscape), Uri.fromFile(stereo))),
                    output.absolutePath,
                )
            }
            if (!done.await(90, TimeUnit.SECONDS)) {
                instrumentation.runOnMainSync { transformer.cancel() }
                throw AssertionError("Video merge timed out")
            }
            failure.get()?.let { throw AssertionError("Video merge failed", it) }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                assertTrue("Unexpected duration: $duration", duration in 5700..6300)
                assertEquals("yes", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                listOf(1_000_000L, 3_000_000L, 5_000_000L).forEachIndexed { index, timeUs ->
                    val frame = retriever.getFrameAtTime(timeUs) ?: throw AssertionError("Missing frame at $timeUs")
                    try {
                        val color = frame.getPixel(frame.width / 2, frame.height / 2)
                        if (index == 1) assertTrue("Middle clip is not red", Color.red(color) > 180)
                        else assertTrue("Clip $index is not blue", Color.blue(color) > 180)
                    } finally {
                        frame.recycle()
                    }
                }
            } finally {
                retriever.release()
            }
        } finally {
            portrait.delete()
            landscape.delete()
            stereo.delete()
            output.delete()
        }
    }

    @Test
    fun mixesSourceAudioOverDestinationAndKeepsDestinationVideo() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val destination = File(context.cacheDir, "audio-mix-destination.mp4")
        val source = File(context.cacheDir, "audio-mix-source.mp4")
        val output = File(context.cacheDir, "audio-mix-output.mp4")
        val done = CountDownLatch(1)
        val failure = AtomicReference<ExportException?>()
        try {
            instrumentation.context.assets.open("silence-fixture.mp4").use { asset ->
                destination.outputStream().use { asset.copyTo(it) }
            }
            instrumentation.context.assets.open("merge-stereo-portrait.mp4").use { asset ->
                source.outputStream().use { asset.copyTo(it) }
            }
            val destinationUri = Uri.fromFile(destination)
            val sourceUri = Uri.fromFile(source)
            assertTrue(hasAudioTrack(context, destinationUri))
            assertTrue(hasAudioTrack(context, sourceUri))
            val expectedDurationUs = readVideoDurationUs(context, destinationUri)
            val sourceDurationUs = minOf(expectedDurationUs, readVideoDurationUs(context, sourceUri))
            lateinit var transformer: Transformer
            instrumentation.runOnMainSync {
                transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) { done.countDown() }
                    override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                        failure.set(exception)
                        done.countDown()
                    }
                }).build()
                transformer.start(createAudioMixComposition(destinationUri, sourceUri, sourceDurationUs, 0.3f, 0.7f), output.absolutePath)
            }
            if (!done.await(90, TimeUnit.SECONDS)) {
                instrumentation.runOnMainSync { transformer.cancel() }
                throw AssertionError("Audio mix export timed out")
            }
            failure.get()?.let { throw AssertionError("Audio mix export failed", it) }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                assertTrue("Unexpected destination duration: $durationMs", kotlin.math.abs(durationMs * 1_000 - expectedDurationUs) < 250_000)
                assertEquals("yes", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                assertEquals("yes", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
            } finally {
                retriever.release()
            }
        } finally {
            destination.delete()
            source.delete()
            output.delete()
        }
    }
}