package be.hcpl.android.videomerge

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun ShareChooser(
    count: Int,
    confirmTarget: SharedVideoTarget?,
    onChoose: (SharedVideoTarget) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (confirmTarget != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.share_replace_title)) },
            text = { Text(stringResource(R.string.share_replace_message)) },
            confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.share_replace)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_choose_tool)) },
        text = {
            Column(modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                if (count > 1) Text(stringResource(R.string.share_multiple_help), style = MaterialTheme.typography.bodyMedium)
                SharedVideoTarget.entries.forEach { target ->
                    val label = when (target) {
                        SharedVideoTarget.MERGE -> R.string.merge
                        SharedVideoTarget.TRIM -> R.string.trim_silence
                        SharedVideoTarget.SPLIT -> R.string.split_video
                        SharedVideoTarget.MIX_IMAGE -> R.string.share_mix_image
                        SharedVideoTarget.MIX_AUDIO -> R.string.share_mix_audio
                        SharedVideoTarget.COMPRESS -> R.string.compress_video
                        SharedVideoTarget.TEXT -> R.string.add_text
                    }
                    TextButton(
                        onClick = { onChoose(target) },
                        enabled = count == 1 || target == SharedVideoTarget.MERGE,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(label)) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
