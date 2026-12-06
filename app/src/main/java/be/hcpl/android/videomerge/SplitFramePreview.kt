package be.hcpl.android.videomerge

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

internal fun splitPreviewPositionUs(durationUs: Long, fraction: Float): Long {
    require(durationUs > 0 && fraction.isFinite() && fraction in 0f..1f)
    return (durationUs * fraction.toDouble()).toLong().coerceIn(0L, durationUs - 1)
}

internal fun loadSplitFrame(context: Context, uri: Uri, positionUs: Long): Bitmap {
    require(positionUs >= 0)
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST, 640, 360)
        } else {
            val original = retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST)
            original?.let {
                val scale = minOf(1f, 640f / it.width, 360f / it.height)
                val scaled = Bitmap.createScaledBitmap(
                    it, (it.width * scale).toInt().coerceAtLeast(1), (it.height * scale).toInt().coerceAtLeast(1), true,
                )
                if (scaled !== it) it.recycle()
                scaled
            }
        }
        return frame ?: throw IOException("Could not decode the selected video frame.")
    } finally {
        retriever.release()
    }
}

private data class SplitFrame(val bitmap: Bitmap, val positionUs: Long)

@OptIn(FlowPreview::class)
@Composable
internal fun SplitFramePreview(uri: Uri, positionUs: Long) {
    val context = LocalContext.current
    val currentPosition by rememberUpdatedState(positionUs)
    var frame by remember(uri) { mutableStateOf<SplitFrame?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }

    LaunchedEffect(uri) {
        snapshotFlow { currentPosition }
            .debounce(150)
            .collectLatest { requestedPosition ->
                try {
                    val bitmap = withContext(Dispatchers.IO) { loadSplitFrame(context, uri, requestedPosition) }
                    frame = SplitFrame(bitmap, requestedPosition)
                    failed = false
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: IOException) {
                    Log.w("VideoMerge", "Could not load split frame preview.", exception)
                    frame = null
                    failed = true
                } catch (exception: RuntimeException) {
                    Log.w("VideoMerge", "Could not load split frame preview.", exception)
                    frame = null
                    failed = true
                }
            }
    }

    Column {
        Box(
            modifier = Modifier.fillMaxWidth().height(180.dp).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val displayedFrame = frame
            if (displayedFrame != null) {
                Image(
                    bitmap = displayedFrame.bitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.split_frame_description),
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text(stringResource(if (failed) R.string.split_frame_failed else R.string.split_frame_loading))
            }
        }
        val displayedFrame = frame
        val status = when {
            displayedFrame == null && failed -> stringResource(R.string.split_frame_failed)
            displayedFrame == null -> stringResource(R.string.split_frame_loading)
            displayedFrame.positionUs != positionUs -> stringResource(R.string.split_frame_updating)
            else -> {
                val millis = displayedFrame.positionUs / 1_000
                stringResource(R.string.split_frame_time, String.format(Locale.ROOT, "%s.%03d", formatDuration(millis), millis % 1_000))
            }
        }
        Box(
            modifier = Modifier.fillMaxWidth().height(24.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
