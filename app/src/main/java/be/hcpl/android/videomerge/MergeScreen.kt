package be.hcpl.android.videomerge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun MergeScreen(
    clips: List<VideoClip>,
    trimClip: VideoClip?,
    mode: EditorMode,
    fadeToBlack: Boolean,
    normalizeAudio: Boolean,
    thresholdDb: Float,
    beforeFrames: String,
    afterFrames: String,
    progress: Int?,
    analyzing: Boolean,
    onMode: (EditorMode) -> Unit,
    onThreshold: (Float) -> Unit,
    onFadeToBlack: (Boolean) -> Unit,
    onNormalizeAudio: (Boolean) -> Unit,
    onBeforeFrames: (String) -> Unit,
    onAfterFrames: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onExport: () -> Unit,
    onCancel: () -> Unit,
) {
    val exporting = progress != null
    val beforeValid = beforeFrames.toIntOrNull()?.let { it in 0..3000 } == true
    val afterValid = afterFrames.toIntOrNull()?.let { it in 0..3000 } == true
    val canExport = if (mode == EditorMode.MERGE) clips.size >= 2 else trimClip != null && beforeValid && afterValid
    Scaffold(
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                TabRow(selectedTabIndex = mode.ordinal) {
                    EditorMode.entries.forEach { option ->
                        Tab(
                            selected = mode == option,
                            onClick = { onMode(option) },
                            enabled = !exporting,
                            text = { Text(stringResource(if (option == EditorMode.MERGE) R.string.merge else R.string.trim_silence)) },
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (progress != null) {
                    if (analyzing) {
                        Text(stringResource(if (mode == EditorMode.TRIM) R.string.analyzing_audio else R.string.preparing_videos))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        Text(stringResource(R.string.export_progress, progress))
                        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onAdd, enabled = !exporting, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(stringResource(if (mode == EditorMode.MERGE) R.string.add_video else R.string.choose_video))
                    }
                    Button(onClick = if (exporting) onCancel else onExport, enabled = exporting || canExport, modifier = Modifier.weight(1f)) {
                        Text(stringResource(if (exporting) R.string.cancel else if (mode == EditorMode.MERGE) R.string.merge else R.string.trim))
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 24.dp)) {
            if (mode == EditorMode.TRIM) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 16.dp)) {
                        if (trimClip != null) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                VideoPreview(trimClip.uri) { duration ->
                                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(trimClip.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(duration ?: "--:--", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            Text(stringResource(R.string.empty))
                        }
                        Text(stringResource(R.string.threshold_value, thresholdDb.toInt()), style = MaterialTheme.typography.titleSmall)
                        Slider(value = thresholdDb, onValueChange = onThreshold, valueRange = -60f..0f, steps = 59, enabled = !exporting)
                        Text(stringResource(R.string.minimum_silence), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = beforeFrames, onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) onBeforeFrames(it) },
                                label = { Text(stringResource(R.string.frames_before)) }, modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                                enabled = !exporting, isError = !beforeValid,
                            )
                            OutlinedTextField(
                                value = afterFrames, onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) onAfterFrames(it) },
                                label = { Text(stringResource(R.string.frames_after)) }, modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                                enabled = !exporting, isError = !afterValid,
                            )
                        }
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(value = fadeToBlack, enabled = !exporting, onValueChange = onFadeToBlack),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = fadeToBlack, onCheckedChange = null, enabled = !exporting)
                        Text(stringResource(R.string.fade_to_black))
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(value = normalizeAudio, enabled = !exporting, onValueChange = onNormalizeAudio),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = normalizeAudio, onCheckedChange = null, enabled = !exporting)
                        Text(stringResource(R.string.normalize_audio))
                    }
                }
                if (clips.isEmpty()) {
                    item { Text(stringResource(R.string.empty), modifier = Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                itemsIndexed(clips) { index, clip ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}.", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    VideoPreview(clip.uri) { duration ->
                        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(clip.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(duration ?: "--:--", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = { onMove(index, index - 1) }, enabled = !exporting && index > 0) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.move_up), modifier = Modifier.rotate(90f))
                    }
                    IconButton(onClick = { onMove(index, index + 1) }, enabled = !exporting && index < clips.lastIndex) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.move_down), modifier = Modifier.rotate(-90f))
                    }
                    IconButton(onClick = { onRemove(index) }, enabled = !exporting) {
                        Icon(Icons.Default.Close, stringResource(R.string.remove))
                    }
                }
                HorizontalDivider()
                }
            }
        }
    }
}