package be.hcpl.android.videomerge

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun MergeScreen(
    clips: List<VideoClip>,
    trimClip: VideoClip?,
    splitClip: VideoClip?,
    mixDestination: VideoClip?,
    mixSource: VideoClip?,
    mixSourceLevel: Float,
    compressionClip: VideoClip?,
    compressionResolution: CompressionResolution,
    compressionBitrate: CompressionBitrate,
    mode: EditorMode,
    splitDurationUs: Long?,
    splitPositionFraction: Float,
    splitPointsUs: List<Long>,
    splitLoading: Boolean,
    splitFailed: Boolean,
    fadeToBlack: Boolean,
    normalizeAudio: Boolean,
    normalizeTrimAudio: Boolean,
    thresholdDb: Float,
    beforeFrames: String,
    afterFrames: String,
    progress: Int?,
    analyzing: Boolean,
    silencePreview: SilencePreview?,
    previewLoading: Boolean,
    previewFailed: Boolean,
    onMode: (EditorMode) -> Unit,
    onThreshold: (Float) -> Unit,
    onFadeToBlack: (Boolean) -> Unit,
    onNormalizeAudio: (Boolean) -> Unit,
    onNormalizeTrimAudio: (Boolean) -> Unit,
    onBeforeFrames: (String) -> Unit,
    onAfterFrames: (String) -> Unit,
    onSplitPosition: (Float) -> Unit,
    onAddSplitPoint: () -> Unit,
    onRemoveSplitPoint: (Long) -> Unit,
    onChooseMixDestination: () -> Unit,
    onChooseMixSource: () -> Unit,
    onMixSourceLevel: (Float) -> Unit,
    onCompressionResolution: (CompressionResolution) -> Unit,
    onCompressionBitrate: (CompressionBitrate) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onExport: () -> Unit,
    onCancel: () -> Unit,
) {
    val exporting = progress != null
    val beforeValid = beforeFrames.toIntOrNull()?.let { it in 0..3000 } == true
    val afterValid = afterFrames.toIntOrNull()?.let { it in 0..3000 } == true
    val canExport = when (mode) {
        EditorMode.MERGE -> clips.size >= 2
        EditorMode.TRIM -> trimClip != null && beforeValid && afterValid
        EditorMode.SPLIT -> splitClip != null && splitDurationUs != null && splitPointsUs.isNotEmpty()
        EditorMode.MIX_AUDIO -> mixDestination != null && mixSource != null
        EditorMode.COMPRESS -> compressionClip != null
    }
    val selectedSplitPointUs = splitDurationUs?.let { (it * splitPositionFraction).toLong() }
    val canAddSplitPoint = splitDurationUs?.let { duration ->
        selectedSplitPointUs?.let { it in 1 until duration && it !in splitPointsUs } == true
    } == true
    Scaffold(
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                ScrollableTabRow(selectedTabIndex = mode.ordinal, edgePadding = 0.dp) {
                    EditorMode.entries.forEach { option ->
                        Tab(
                            selected = mode == option,
                            onClick = { onMode(option) },
                            enabled = !exporting,
                            text = {
                                Text(
                                    stringResource(
                                        when (option) {
                                            EditorMode.MERGE -> R.string.merge
                                            EditorMode.TRIM -> R.string.trim_silence
                                            EditorMode.SPLIT -> R.string.split_video
                                            EditorMode.MIX_AUDIO -> R.string.mix_audio
                                            EditorMode.COMPRESS -> R.string.compress_video
                                        },
                                    ),
                                )
                            },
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(if (mode == EditorMode.TRIM) R.string.analyzing_audio else R.string.preparing_videos))
                            if (mode == EditorMode.TRIM) AudioAnalysisAnimation()
                        }
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        Text(stringResource(R.string.export_progress, progress))
                        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (mode != EditorMode.MIX_AUDIO) {
                        OutlinedButton(onClick = onAdd, enabled = !exporting, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Text(stringResource(if (mode == EditorMode.MERGE) R.string.add_video else R.string.choose_video))
                        }
                    }
                    Button(
                        onClick = if (exporting) onCancel else onExport,
                        enabled = exporting || canExport,
                        modifier = Modifier.weight(if (mode == EditorMode.MIX_AUDIO) 2f else 1f),
                    ) {
                        Text(
                            stringResource(
                                if (exporting) R.string.cancel else when (mode) {
                                    EditorMode.MERGE -> R.string.merge
                                    EditorMode.TRIM -> R.string.trim
                                    EditorMode.SPLIT -> R.string.split_video
                                    EditorMode.MIX_AUDIO -> R.string.mix_audio
                                    EditorMode.COMPRESS -> R.string.compress_video
                                },
                            ),
                        )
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
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .toggleable(value = normalizeTrimAudio, enabled = !exporting, onValueChange = onNormalizeTrimAudio),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = normalizeTrimAudio, onCheckedChange = null, enabled = !exporting)
                            Text(stringResource(R.string.normalize_trim_audio))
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
                        when {
                            previewLoading -> Text(stringResource(R.string.trim_preview_loading), style = MaterialTheme.typography.bodySmall)
                            previewFailed -> Text(stringResource(R.string.trim_preview_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            silencePreview != null -> SilenceTimeline(silencePreview)
                        }
                    }
                }
            } else if (mode == EditorMode.SPLIT) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 16.dp)) {
                        if (splitClip != null) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                VideoPreview(splitClip.uri) { duration ->
                                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(splitClip.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(duration ?: "--:--", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            Text(stringResource(R.string.empty))
                        }
                        when {
                            splitLoading -> Text(stringResource(R.string.split_duration_loading), style = MaterialTheme.typography.bodySmall)
                            splitFailed -> Text(stringResource(R.string.split_duration_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            splitDurationUs != null -> {
                                Text(
                                    stringResource(R.string.split_selected_cut, formatDuration((splitDurationUs.toDouble() * splitPositionFraction / 1_000).toLong())),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Slider(
                                    value = splitPositionFraction,
                                    onValueChange = onSplitPosition,
                                    valueRange = 0f..1f,
                                    enabled = !exporting,
                                )
                                OutlinedButton(onClick = onAddSplitPoint, enabled = !exporting && canAddSplitPoint) {
                                    Icon(Icons.Default.Add, contentDescription = null)
                                    Text(stringResource(R.string.split_add_cut_point))
                                }
                                Text(stringResource(R.string.split_points_count, splitPointsUs.size), style = MaterialTheme.typography.titleSmall)
                                if (splitPointsUs.isEmpty()) {
                                    Text(stringResource(R.string.split_no_cut_points), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    splitPointsUs.forEach { point ->
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(formatDuration(point / 1_000), modifier = Modifier.weight(1f))
                                            IconButton(onClick = { onRemoveSplitPoint(point) }, enabled = !exporting) {
                                                Icon(Icons.Default.Close, stringResource(R.string.remove_split_point))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (mode == EditorMode.COMPRESS) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 16.dp)) {
                        if (compressionClip != null) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                VideoPreview(compressionClip.uri) { duration ->
                                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(compressionClip.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(duration ?: "--:--", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            Text(stringResource(R.string.empty))
                        }
                        Text(stringResource(R.string.compression_resolution), style = MaterialTheme.typography.titleSmall)
                        CompressionResolution.entries.forEach { option ->
                            val label = when (option) {
                                CompressionResolution.ORIGINAL -> stringResource(R.string.compression_original)
                                CompressionResolution.P1080 -> stringResource(R.string.compression_short_edge, 1080)
                                CompressionResolution.P720 -> stringResource(R.string.compression_short_edge, 720)
                                CompressionResolution.P480 -> stringResource(R.string.compression_short_edge, 480)
                            }
                            CompressionOption(label, compressionResolution == option, !exporting) { onCompressionResolution(option) }
                        }
                        Text(stringResource(R.string.compression_bitrate), style = MaterialTheme.typography.titleSmall)
                        CompressionBitrate.entries.forEach { option ->
                            val label = stringResource(when (option) {
                                CompressionBitrate.HIGH_COMPRESSION -> R.string.compression_bitrate_high
                                CompressionBitrate.MEDIUM -> R.string.compression_bitrate_medium
                                CompressionBitrate.LOW_COMPRESSION -> R.string.compression_bitrate_low
                            })
                            CompressionOption(label, compressionBitrate == option, !exporting) { onCompressionBitrate(option) }
                        }
                        Text(stringResource(R.string.compression_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (mode == EditorMode.MIX_AUDIO) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp), modifier = Modifier.padding(vertical = 24.dp)) {
                        AudioMixInput(
                            title = stringResource(R.string.mix_destination),
                            clip = mixDestination,
                            onChoose = onChooseMixDestination,
                        )
                        AudioMixInput(
                            title = stringResource(R.string.mix_source),
                            clip = mixSource,
                            onChoose = onChooseMixSource,
                        )
                        Text(stringResource(R.string.mix_balance, (mixSourceLevel * 100).toInt()), style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = mixSourceLevel,
                            onValueChange = onMixSourceLevel,
                            valueRange = 0f..1f,
                            steps = 9,
                            enabled = !exporting,
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.mix_destination_audio), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.mix_source_audio), style = MaterialTheme.typography.bodySmall)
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

@Composable
private fun CompressionOption(label: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(label)
    }
}

@Composable
private fun AudioAnalysisAnimation() {
    val transition = rememberInfiniteTransition(label = "audio-analysis")
    val levels = (0 until 4).map { index ->
        transition.animateFloat(
            initialValue = 0.2f,
            targetValue = if (index % 2 == 0) 1f else 0.7f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, delayMillis = index * 90),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "audio-level-$index",
        ).value
    }
    Row(
        modifier = Modifier.width(28.dp).height(24.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom,
    ) {
        levels.forEach { level ->
            Box(
                modifier = Modifier.width(4.dp).height(24.dp * level)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun AudioMixInput(title: String, clip: VideoClip?, onChoose: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (clip != null) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                VideoPreview(clip.uri) { duration ->
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(clip.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(duration ?: "--:--", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        OutlinedButton(onClick = onChoose) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text(stringResource(if (clip == null) R.string.choose_mix_video else R.string.change_mix_video))
        }
    }
}