package be.hcpl.android.videomerge

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException

private sealed interface PreviewFrame {
    data object Loading : PreviewFrame
    data object Failed : PreviewFrame
    data class Ready(val bitmap: Bitmap) : PreviewFrame
}

@Composable
internal fun TextPreview(uri: Uri, text: String, placement: TextPlacement) {
    val context = LocalContext.current
    val frame by produceState<PreviewFrame>(PreviewFrame.Loading, uri) {
        value = PreviewFrame.Loading
        try {
            value = PreviewFrame.Ready(withContext(Dispatchers.IO) { loadVideoFrame(context, uri, 0) })
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: IOException) {
            Log.w("VideoMerge", "Could not load text preview frame.", exception)
            value = PreviewFrame.Failed
        } catch (exception: RuntimeException) {
            Log.w("VideoMerge", "Could not load text preview frame.", exception)
            value = PreviewFrame.Failed
        }
    }
    val preview by produceState<PreviewFrame>(PreviewFrame.Loading, frame, text, placement) {
        val current = frame
        if (current !is PreviewFrame.Ready) {
            value = current
        } else {
            delay(100)
            try {
                value = PreviewFrame.Ready(withContext(Dispatchers.Default) { renderTextPreview(current.bitmap, text, placement) })
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: RuntimeException) {
                Log.w("VideoMerge", "Could not render text preview.", exception)
                value = PreviewFrame.Failed
            }
        }
    }
    Box(
        modifier = Modifier.fillMaxWidth().height(180.dp).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        when (val current = preview) {
            is PreviewFrame.Ready -> Image(
                bitmap = current.bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.text_preview_description),
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Fit,
            )
            PreviewFrame.Failed -> Text(stringResource(R.string.text_preview_failed))
            PreviewFrame.Loading -> Text(stringResource(R.string.text_preview_loading))
        }
    }
}
