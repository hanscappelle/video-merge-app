package be.hcpl.android.videomerge

import android.net.Uri
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaFormat
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.ToInt16PcmAudioProcessor
import androidx.media3.effect.RgbMatrix
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.io.IOException

internal fun readVideoDurationUs(context: Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?: throw IOException("Could not read video duration.")
        if (duration <= 0 || duration > Long.MAX_VALUE / 1_000) throw IOException("Invalid video duration.")
        return duration * 1_000
    } finally {
        retriever.release()
    }
}

internal fun hasAudioTrack(context: Context, uri: Uri): Boolean {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        (0 until extractor.trackCount).any {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }
    } finally {
        extractor.release()
    }
}

internal class FadeToBlack(private val startUs: Long, private val durationUs: Long, private val fadeIn: Boolean, private val fadeOut: Boolean) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val fadeDuration = minOf(500_000L, durationUs / 2).coerceAtLeast(1L)
        val clipTimeUs = presentationTimeUs - startUs
        val start = if (fadeIn) (clipTimeUs.toFloat() / fadeDuration).coerceIn(0f, 1f) else 1f
        val end = if (fadeOut) ((durationUs - clipTimeUs).toFloat() / fadeDuration).coerceIn(0f, 1f) else 1f
        val brightness = minOf(start, end)
        return floatArrayOf(brightness, 0f, 0f, 0f, 0f, brightness, 0f, 0f, 0f, 0f, brightness, 0f, 0f, 0f, 0f, 1f)
    }
}

internal fun createVideoMergeComposition(
    uris: List<Uri>,
    fadeDurationsUs: List<Long>? = null,
    audioGains: List<Float>? = null,
    fadeOutAtEnd: Boolean = false,
    fadeBetweenClips: Boolean = true,
): Composition {
    require(uris.size >= 2)
    require(fadeDurationsUs == null || (fadeDurationsUs.size == uris.size && fadeDurationsUs.all { it > 0 }))
    require(audioGains == null || (audioGains.size == uris.size && audioGains.all { it.isFinite() && it > 0f }))
    var clipStartUs = 0L
    val items = uris.mapIndexed { index, uri ->
        val mixer = ChannelMixingAudioProcessor().apply {
            for (channels in 1..6) {
                putChannelMixingMatrix(ChannelMixingMatrix.createForConstantPower(channels, 2))
            }
        }
        val effects = if (fadeDurationsUs == null) emptyList() else listOf(
            FadeToBlack(
                clipStartUs,
                fadeDurationsUs[index],
                fadeIn = fadeBetweenClips && index > 0,
                fadeOut = (fadeBetweenClips && index < uris.lastIndex) || (fadeOutAtEnd && index == uris.lastIndex),
            )
        )
        if (fadeDurationsUs != null) clipStartUs = Math.addExact(clipStartUs, fadeDurationsUs[index])
        val audioProcessors = buildList {
            add(ToInt16PcmAudioProcessor())
            add(mixer)
            audioGains?.get(index)?.takeIf { it != 1f }?.let { add(PcmGainAudioProcessor(it)) }
        }
        EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setEffects(Effects(audioProcessors, effects))
            .build()
    }
    val sequence = EditedMediaItemSequence.Builder(items).experimentalSetForceAudioTrack(true).build()
    return Composition.Builder(sequence).build()
}

internal fun createAudioMixComposition(
    destinationUri: Uri,
    sourceUri: Uri,
    sourceDurationUs: Long,
    destinationGain: Float = 0.5f,
    sourceGain: Float = 0.5f,
    muteDestinationAudio: Boolean = false,
): Composition {
    require(sourceDurationUs > 0)
    require(destinationGain.isFinite() && destinationGain >= 0f && sourceGain.isFinite() && sourceGain >= 0f)
    fun audioEffects(gain: Float): Effects {
        val mixer = ChannelMixingAudioProcessor().apply {
            for (channels in 1..6) putChannelMixingMatrix(ChannelMixingMatrix.createForConstantPower(channels, 2))
        }
        return Effects(listOf(ToInt16PcmAudioProcessor(), mixer, PcmGainAudioProcessor(gain)), emptyList())
    }

    val destinationBuilder = EditedMediaItem.Builder(MediaItem.fromUri(destinationUri))
    if (muteDestinationAudio) {
        destinationBuilder.setRemoveAudio(true)
    } else {
        destinationBuilder.setEffects(audioEffects(destinationGain))
    }
    val destinationItem = destinationBuilder.build()
    val sourceMediaItem = MediaItem.Builder()
        .setUri(sourceUri)
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(0)
                .setEndPositionMs(sourceDurationUs / 1_000)
                .build(),
        )
        .build()
    val sourceItem = EditedMediaItem.Builder(sourceMediaItem)
        .setRemoveVideo(true)
        .setEffects(audioEffects(sourceGain))
        .build()
    val destinationSequence = EditedMediaItemSequence.Builder(destinationItem).experimentalSetForceAudioTrack(true).build()
    val sourceSequence = EditedMediaItemSequence.Builder(sourceItem).experimentalSetForceAudioTrack(true).build()
    return Composition.Builder(destinationSequence, sourceSequence).build()
}

internal fun createAudioProcessingComposition(uri: Uri, muteAudio: Boolean, audioGain: Float): Composition {
    require(audioGain.isFinite() && audioGain > 0f)
    val builder = EditedMediaItem.Builder(MediaItem.fromUri(uri))
    if (muteAudio) {
        builder.setRemoveAudio(true)
    } else if (audioGain != 1f) {
        builder.setEffects(Effects(listOf(ToInt16PcmAudioProcessor(), PcmGainAudioProcessor(audioGain)), emptyList()))
    }
    return Composition.Builder(EditedMediaItemSequence.Builder(builder.build()).build()).build()
}

internal fun createTrimComposition(uri: Uri, ranges: List<VideoRange>, audioGain: Float = 1f): Composition {
    require(ranges.isNotEmpty())
    require(audioGain.isFinite() && audioGain > 0f)
    val items = ranges.map { range ->
        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(range.startUs / 1_000)
            .setEndPositionMs(range.endUs / 1_000)
            .build()
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping).build()
        val builder = EditedMediaItem.Builder(item)
        if (audioGain != 1f) {
            builder.setEffects(Effects(listOf(ToInt16PcmAudioProcessor(), PcmGainAudioProcessor(audioGain)), emptyList()))
        }
        builder.build()
    }
    return Composition.Builder(EditedMediaItemSequence.Builder(items).build()).build()
}

internal fun calculateSplitRanges(durationUs: Long, splitPointsUs: List<Long>): List<VideoRange> {
    require(durationUs > 0)
    val points = splitPointsUs.distinct().sorted()
    require(points.all { it in 1 until durationUs })
    return (listOf(0L) + points + durationUs).zipWithNext { startUs, endUs -> VideoRange(startUs, endUs) }
}