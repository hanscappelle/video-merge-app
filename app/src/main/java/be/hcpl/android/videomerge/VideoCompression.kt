package be.hcpl.android.videomerge

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Size
import androidx.media3.effect.GlMatrixTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.VideoEncoderSettings
import kotlin.math.roundToInt

internal enum class CompressionResolution(val shortEdge: Int?) {
    ORIGINAL(null), P1080(1080), P720(720), P480(480)
}

internal enum class CompressionBitrate(val bitsPerSecond: Int) {
    HIGH_COMPRESSION(1_000_000), MEDIUM(2_500_000), LOW_COMPRESSION(5_000_000)
}

internal fun compressionTargetBitrate(width: Int, height: Int, resolution: CompressionResolution, quality: CompressionBitrate): Int {
    val (outputWidth, outputHeight) = compressedDimensions(width, height, resolution.shortEdge)
    val shortEdge = minOf(outputWidth, outputHeight).toDouble()
    val scaled = quality.bitsPerSecond * (shortEdge / 720.0) * (shortEdge / 720.0)
    return scaled.coerceIn(250_000.0, 20_000_000.0).roundToInt()
}

internal fun compressedDimensions(width: Int, height: Int, shortEdge: Int?): Pair<Int, Int> {
    require(width > 0 && height > 0)
    require(shortEdge == null || shortEdge >= 2)
    if (shortEdge == null || minOf(width, height) <= shortEdge) return width to height
    val scale = shortEdge.toDouble() / minOf(width, height)
    fun dimension(value: Int): Int = minOf((value * scale / 2).roundToInt() * 2, value / 2 * 2).coerceAtLeast(2)
    return dimension(width) to dimension(height)
}

private class LimitResolution(private val shortEdge: Int) : GlMatrixTransformation {
    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val (width, height) = compressedDimensions(inputWidth, inputHeight, shortEdge)
        return Size(width, height)
    }

    override fun getGlMatrixArray(presentationTimeUs: Long): FloatArray =
        floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
}

internal fun createCompressionComposition(uri: Uri, resolution: CompressionResolution): Composition {
    val effects = resolution.shortEdge?.let { listOf(LimitResolution(it)) }.orEmpty()
    val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))
        .setEffects(Effects(emptyList(), effects))
        .build()
    return Composition.Builder(EditedMediaItemSequence.Builder(item).build()).build()
}

internal fun compressionEncoderFactory(context: Context, bitrate: Int): DefaultEncoderFactory =
    DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
        .setEnableFallback(false)
        .build()

internal const val COMPRESSION_VIDEO_MIME_TYPE = MimeTypes.VIDEO_H264
