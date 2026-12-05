package be.hcpl.android.videomerge

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

internal data class VideoDetails(val thumbnail: Bitmap?, val durationMs: Long?)

internal fun loadVideoDetails(context: Context, uri: Uri): VideoDetails {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        val thumbnail = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST, 144, 96)
            } else {
                val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)
                frame?.let {
                    val scaled = Bitmap.createScaledBitmap(it, 144, 96, true)
                    if (scaled !== it) it.recycle()
                    scaled
                }
            }
        } catch (_: RuntimeException) {
            null
        }
        VideoDetails(thumbnail, duration)
    } catch (_: Exception) {
        VideoDetails(null, null)
    } finally {
        retriever.release()
    }
}

@Composable
internal fun VideoPreview(uri: Uri, content: @Composable (String?) -> Unit) {
    val context = LocalContext.current
    val details by produceState<VideoDetails?>(initialValue = null, uri) {
        value = null
        value = withContext(Dispatchers.IO) { loadVideoDetails(context, uri) }
    }
    Box(modifier = Modifier.size(width = 64.dp, height = 48.dp).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val thumbnail = details?.thumbnail
        if (thumbnail != null) {
            Image(bitmap = thumbnail.asImageBitmap(), contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    content(details?.durationMs?.let(::formatDuration))
}

internal fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0) / 1000)
    val hours = totalSeconds / 3600
    val minutes = totalSeconds / 60 % 60
    val seconds = totalSeconds % 60
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}

internal fun totalDurationMs(durationsMs: List<Long>): Long =
    durationsMs.fold(0L) { total, duration ->
        require(duration >= 0)
        Math.addExact(total, duration)
    }