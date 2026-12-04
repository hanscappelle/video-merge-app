package be.hcpl.android.videomerge

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.IOException

internal data class CompressionSourceInfo(
    val durationUs: Long,
    val originalSizeBytes: Long?,
    val width: Int,
    val height: Int,
    // Zero means no audio track; null means that its bitrate is unknown.
    val audioBitrate: Int?,
)

internal fun estimateCompressionBytes(durationUs: Long, videoBitrate: Int, audioBitrate: Int?): Long {
    require(durationUs > 0 && videoBitrate > 0 && (audioBitrate == null || audioBitrate >= 0))
    val bytes = durationUs.toDouble() / 1_000_000 * (videoBitrate.toLong() + (audioBitrate ?: 0)) / 8
    require(bytes <= Long.MAX_VALUE.toDouble())
    return bytes.toLong()
}

internal fun readCompressionSourceInfo(context: Context, uri: Uri): CompressionSourceInfo {
    val retriever = MediaMetadataRetriever()
    val (durationUs, width, height) = try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?.takeIf { it > 0 && it <= Long.MAX_VALUE / 1_000 } ?: throw IOException("Could not read video duration.")
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            ?.takeIf { it > 0 } ?: throw IOException("Could not read video width.")
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            ?.takeIf { it > 0 } ?: throw IOException("Could not read video height.")
        Triple(durationMs * 1_000, width, height)
    } finally {
        retriever.release()
    }
    val extractor = MediaExtractor()
    val audioBitrate = try {
        extractor.setDataSource(context, uri, null)
        val audioTrack = (0 until extractor.trackCount)
            .map { extractor.getTrackFormat(it) }
            .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        when {
            audioTrack == null -> 0
            !audioTrack.containsKey(MediaFormat.KEY_BIT_RATE) -> null
            else -> audioTrack.getInteger(MediaFormat.KEY_BIT_RATE).takeIf { it > 0 }
        }
    } finally {
        extractor.release()
    }
    return CompressionSourceInfo(durationUs, readOriginalSize(context, uri), width, height, audioBitrate)
}

private fun readOriginalSize(context: Context, uri: Uri): Long? {
    try {
        if (uri.scheme == "file") return uri.path?.let { File(it).length().takeIf { size -> size > 0 } }
        val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.getLong(index).takeIf { it > 0 } else null
        }
        if (size != null) return size
        return context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { length -> length > 0 } }
    } catch (exception: IOException) {
        Log.w("CompressionEstimate", "Could not read original file size", exception)
    } catch (exception: SecurityException) {
        Log.w("CompressionEstimate", "Could not read original file size", exception)
    } catch (exception: IllegalArgumentException) {
        Log.w("CompressionEstimate", "Could not read original file size", exception)
    }
    return null
}
