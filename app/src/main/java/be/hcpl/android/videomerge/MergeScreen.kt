package be.hcpl.android.videomerge

import android.util.Log
import android.text.format.Formatter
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
internal fun MergeScreen(
    clips: List<VideoClip>,
    trimClip: VideoClip?,
    splitClip: VideoClip?,
    mixDestination: VideoClip?,
    mixSource: VideoClip?,
    mixSourceLevel: Float,
    mixMuteAudio: Boolean,
    mixNormalizeAudio: Boolean,
    compressionClip: VideoClip?,
    compressionResolution: CompressionResolution,
    compressionBitrate: CompressionBitrate,
    textClip: VideoClip?,
    overlayText: String,
    textPlacement: TextPlacement,
    textFullDuration: Boolean,
    textSeconds: String,
    mode: EditorMode,
    splitDurationUs: Long?,
    splitPositionFraction: Float,
    splitPointsUs: List<Long>,
    splitAudioSamples: List<Float>,
    splitAudioFailed: Boolean,
    splitAutomatic: Boolean,
    splitSectionSeconds: String,
    splitGapSeconds: String,
    splitLoading: Boolean,
    splitFailed: Boolean,
    fadeToBlack: Boolean,
    fadeOutAtEnd: Boolean,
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
    onFadeOutAtEnd: (Boolean) -> Unit,
    onNormalizeAudio: (Boolean) -> Unit,
    onNormalizeTrimAudio: (Boolean) -> Unit,
    onBeforeFrames: (String) -> Unit,
    onAfterFrames: (String) -> Unit,
    onSplitPosition: (Float) -> Unit,
    onAddSplitPoint: () -> Unit,
    onRemoveSplitPoint: (Long) -> Unit,
    onSplitAutomatic: (Boolean) -> Unit,
    onSplitSectionSeconds: (String) -> Unit,
    onSplitGapSeconds: (String) -> Unit,
    onChooseMixDestination: () -> Unit,
    onChooseMixSource: () -> Unit,
    onMixSourceLevel: (Float) -> Unit,
    onMixMuteAudio: (Boolean) -> Unit,
    onMixNormalizeAudio: (Boolean) -> Unit,
    onCompressionResolution: (CompressionResolution) -> Unit,
    onCompressionBitrate: (CompressionBitrate) -> Unit,
    onOverlayText: (String) -> Unit,
    onTextPlacement: (TextPlacement) -> Unit,
    onTextFullDuration: (Boolean) -> Unit,
    onTextSeconds: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onExport: () -> Unit,
    onCancel: () -> Unit,
) {
    val exporting = progress != null
    var helpExpanded by rememberSaveable { mutableStateOf(false) }
    var splitFramePreviewEnabled by rememberSaveable { mutableStateOf(true) }
    var textPreviewEnabled by rememberSaveable { mutableStateOf(true) }
    val beforeValid = beforeFrames.toIntOrNull()?.let { it in 0..3000 } == true
    val afterValid = afterFrames.toIntOrNull()?.let { it in 0..3000 } == true
    val automaticRanges = splitDurationUs?.let { automaticSplitRanges(it, splitSectionSeconds, splitGapSeconds) }
    val canExport = when (mode) {
        EditorMode.MERGE -> clips.size >= 2
        EditorMode.TRIM -> trimClip != null && beforeValid && afterValid
        EditorMode.SPLIT -> splitClip != null && splitDurationUs != null &&
            if (splitAutomatic) automaticRanges != null else splitPointsUs.isNotEmpty()
        EditorMode.MIX_AUDIO -> (mixDestination != null && mixSource != null) ||
            ((mixDestination != null || mixSource != null) && (mixMuteAudio || mixNormalizeAudio))
        EditorMode.COMPRESS -> compressionClip != null
        EditorMode.TEXT -> textClip != null && overlayText.isNotBlank() && (textFullDuration || parseOverlayDurationUs(textSeconds) != null)
    }
    val selectedSplitPointUs = splitDurationUs?.let { (it * splitPositionFraction).toLong() }
    val canAddSplitPoint = splitDurationUs?.let { duration ->
        selectedSplitPointUs?.let { it in 1 until duration && it !in splitPointsUs } == true
    } == true
    val splitMarkerColor = Color(0xFFFFEB3B)
    val splitMarkerOutlineColor = Color.Black
    Scaffold(
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                Column(modifier = Modifier.padding(top = 8.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    EditorMode.entries.chunked(3).forEach { options ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            options.forEach { option ->
                                val selected = mode == option
                                Box(
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                            RoundedCornerShape(8.dp),
                                        )
                                        .selectable(selected = selected, enabled = !exporting, role = Role.Tab, onClick = { onMode(option) })
                                        .padding(horizontal = 4.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            painter = painterResource(when (option) {
                                                EditorMode.MERGE -> R.drawable.ic_tool_merge
                                                EditorMode.TRIM -> R.drawable.ic_tool_trim_silence
                                                EditorMode.SPLIT -> R.drawable.ic_tool_split
                                                EditorMode.MIX_AUDIO -> R.drawable.ic_tool_mix_audio
                                                EditorMode.COMPRESS -> R.drawable.ic_tool_reduce_size
                                                EditorMode.TEXT -> R.drawable.ic_tool_text
                                            }),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                            tint = color,
                                        )
                                        Text(
                                            stringResource(when (option) {
                                                EditorMode.MERGE -> R.string.merge
                                                EditorMode.TRIM -> R.string.trim_silence
                                                EditorMode.SPLIT -> R.string.split_video
                                                EditorMode.MIX_AUDIO -> R.string.mix_audio
                                                EditorMode.COMPRESS -> R.string.compress_video
                                                EditorMode.TEXT -> R.string.add_text
                                            }),
                                            textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = color,
                                        )
                                    }
                                }
                            }
                        }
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
                                    EditorMode.TEXT -> R.string.add_text
                                },
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 24.dp)) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Column {
                        TextButton(onClick = { helpExpanded = !helpExpanded }) {
                            Text(
                                text = if (helpExpanded) "\u2212" else "+",
                                modifier = Modifier.padding(end = 8.dp).clearAndSetSemantics {},
                            )
                            Text(stringResource(if (helpExpanded) R.string.hide_help else R.string.show_help))
                        }
                        if (helpExpanded) {
                            Text(
                                text = stringResource(when (mode) {
                                    EditorMode.MERGE -> R.string.merge_info
                                    EditorMode.TRIM -> R.string.trim_info
                                    EditorMode.SPLIT -> R.string.split_info
                                    EditorMode.MIX_AUDIO -> R.string.mix_info
                                    EditorMode.COMPRESS -> R.string.compress_info
                                    EditorMode.TEXT -> R.string.text_info
                                }),
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (mode == EditorMode.TEXT) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 16.dp)) {
                        if (textClip != null) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                VideoPreview(textClip.uri) { duration ->
                                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(textClip.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(duration ?: "--:--", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            Text(stringResource(R.string.empty))
                        }
                        OutlinedTextField(
                            value = overlayText,
                            onValueChange = { if (it.length <= MAX_OVERLAY_TEXT_LENGTH && '\n' !in it && '\r' !in it) onOverlayText(it) },
                            label = { Text(stringResource(R.string.text_input)) },
                            supportingText = { Text(stringResource(R.string.text_character_count, overlayText.length, MAX_OVERLAY_TEXT_LENGTH)) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !exporting,
                            singleLine = true,
                        )
                        Text(stringResource(R.string.text_placement), style = MaterialTheme.typography.titleSmall)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SelectionOption(
                                stringResource(R.string.text_centered_large),
                                textPlacement == TextPlacement.CENTERED,
                                !exporting,
                                Modifier.weight(1f),
                            ) { onTextPlacement(TextPlacement.CENTERED) }
                            SelectionOption(
                                stringResource(R.string.text_bottom_left_small),
                                textPlacement == TextPlacement.BOTTOM_LEFT,
                                !exporting,
                                Modifier.weight(1f),
                            ) { onTextPlacement(TextPlacement.BOTTOM_LEFT) }
                        }
                        if (textClip != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .toggleable(value = textPreviewEnabled, enabled = !exporting, onValueChange = { textPreviewEnabled = it }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = textPreviewEnabled, onCheckedChange = null, enabled = !exporting)
                                Text(stringResource(R.string.text_preview_enabled))
                            }
                            if (textPreviewEnabled) TextPreview(textClip.uri, overlayText, textPlacement)
                        }
                        Text(stringResource(R.string.text_duration), style = MaterialTheme.typography.titleSmall)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SelectionOption(
                                stringResource(R.string.text_full_duration),
                                textFullDuration,
                                !exporting,
                                Modifier.weight(1f),
                            ) { onTextFullDuration(true) }
                            SelectionOption(
                                stringResource(R.string.text_timed_duration),
                                !textFullDuration,
                                !exporting,
                                Modifier.weight(1f),
                            ) { onTextFullDuration(false) }
                        }
                        if (!textFullDuration) {
                            OutlinedTextField(
                                value = textSeconds,
                                onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) onTextSeconds(it) },
                                label = { Text(stringResource(R.string.text_seconds)) },
                                supportingText = { Text(stringResource(R.string.text_seconds_help)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                enabled = !exporting,
                                isError = parseOverlayDurationUs(textSeconds) == null,
                            )
                        }
                    }
                }
            } else if (mode == EditorMode.TRIM) {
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
                            previewLoading -> AnalysisLoading(stringResource(R.string.trim_preview_loading))
                            previewFailed -> Text(stringResource(R.string.trim_preview_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            silencePreview != null && trimClip != null -> SilenceTimeline(silencePreview, trimClip.uri.toString())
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
                        if (splitClip != null) {
                            Column(Modifier.selectableGroup()) {
                                SelectionOption(stringResource(R.string.split_manual), !splitAutomatic, !exporting) { onSplitAutomatic(false) }
                                SelectionOption(stringResource(R.string.split_automatic), splitAutomatic, !exporting) { onSplitAutomatic(true) }
                            }
                        }
                        if (splitClip != null && !splitAutomatic) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .toggleable(value = splitFramePreviewEnabled, enabled = !exporting, onValueChange = { splitFramePreviewEnabled = it }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = splitFramePreviewEnabled, onCheckedChange = null, enabled = !exporting)
                                Text(stringResource(R.string.split_frame_enabled))
                            }
                        }
                        when {
                            splitFailed -> Text(stringResource(R.string.split_duration_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            splitDurationUs != null -> {
                                if (splitAutomatic) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = splitSectionSeconds,
                                            onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) onSplitSectionSeconds(it) },
                                            label = { Text(stringResource(R.string.split_section_seconds)) },
                                            modifier = Modifier.weight(1f), singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            enabled = !exporting, isError = parseSplitSeconds(splitSectionSeconds, false) == null,
                                        )
                                        OutlinedTextField(
                                            value = splitGapSeconds,
                                            onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) onSplitGapSeconds(it) },
                                            label = { Text(stringResource(R.string.split_gap_seconds)) },
                                            modifier = Modifier.weight(1f), singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            enabled = !exporting, isError = parseSplitSeconds(splitGapSeconds, true) == null,
                                        )
                                    }
                                    Text(stringResource(R.string.split_automatic_help), style = MaterialTheme.typography.bodySmall)
                                    Text(stringResource(R.string.split_original_duration, formatDuration(splitDurationUs / 1_000)))
                                    if (automaticRanges != null) {
                                        val retainedUs = automaticRanges.sumOf { it.endUs - it.startUs }
                                        Text(stringResource(R.string.split_result_duration, formatDuration(retainedUs / 1_000), automaticRanges.size))
                                        Text(stringResource(R.string.split_duration_estimate), style = MaterialTheme.typography.bodySmall)
                                    } else if (parseSplitSeconds(splitSectionSeconds, false) != null && parseSplitSeconds(splitGapSeconds, true) != null) {
                                        Text(stringResource(R.string.split_too_many_parts, MAX_AUTOMATIC_SPLIT_PARTS), color = MaterialTheme.colorScheme.error)
                                    }
                                } else {
                                    if (splitClip != null && splitFramePreviewEnabled) {
                                        SplitFramePreview(splitClip.uri, splitPreviewPositionUs(splitDurationUs, splitPositionFraction))
                                    }
                                    when {
                                        splitLoading -> AnalysisLoading(stringResource(R.string.split_audio_loading))
                                        splitAudioFailed -> Text(
                                            stringResource(R.string.split_audio_failed),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        splitAudioSamples.isEmpty() -> Text(
                                            stringResource(R.string.split_audio_unavailable),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        else -> SplitAudioTimeline(splitAudioSamples, splitDurationUs)
                                    }
                                    Text(
                                        stringResource(R.string.split_selected_cut, formatDuration((splitDurationUs.toDouble() * splitPositionFraction / 1_000).toLong())),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Slider(
                                        value = splitPositionFraction,
                                        onValueChange = onSplitPosition,
                                        valueRange = 0f..1f,
                                        enabled = !exporting,
                                        modifier = Modifier.fillMaxWidth().drawWithContent {
                                            drawContent()
                                            val duration = splitDurationUs ?: return@drawWithContent
                                            val inset = 10.dp.toPx()
                                            val trackWidth = size.width - 2 * inset
                                            if (trackWidth > 0) {
                                                val markerHeight = 14.dp.toPx()
                                                val centerY = size.height / 2
                                                splitPointsUs.forEach { point ->
                                                    val fraction = (point.toDouble() / duration).toFloat().coerceIn(0f, 1f)
                                                    val x = inset + trackWidth * fraction
                                                    drawLine(
                                                        color = splitMarkerOutlineColor,
                                                        start = Offset(x, centerY - markerHeight / 2),
                                                        end = Offset(x, centerY + markerHeight / 2),
                                                        strokeWidth = 4.dp.toPx(),
                                                    )
                                                    drawLine(
                                                        color = splitMarkerColor,
                                                        start = Offset(x, centerY - markerHeight / 2),
                                                        end = Offset(x, centerY + markerHeight / 2),
                                                        strokeWidth = 2.dp.toPx(),
                                                    )
                                                }
                                            }
                                        },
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
                            splitLoading -> AnalysisLoading(stringResource(R.string.split_duration_loading))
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
                        if (compressionClip != null) {
                            key(compressionClip.uri) {
                                CompressionEstimates(compressionClip.uri, compressionResolution, compressionBitrate)
                            }
                        }
                        Text(stringResource(R.string.compression_resolution), style = MaterialTheme.typography.titleSmall)
                        CompressionResolution.entries.forEach { option ->
                            val label = when (option) {
                                CompressionResolution.ORIGINAL -> stringResource(R.string.compression_original)
                                CompressionResolution.P1080 -> stringResource(R.string.compression_short_edge, 1080)
                                CompressionResolution.P720 -> stringResource(R.string.compression_short_edge, 720)
                                CompressionResolution.P480 -> stringResource(R.string.compression_short_edge, 480)
                            }
                            SelectionOption(label, compressionResolution == option, !exporting) { onCompressionResolution(option) }
                        }
                        Text(stringResource(R.string.compression_bitrate), style = MaterialTheme.typography.titleSmall)
                        CompressionBitrate.entries.forEach { option ->
                            val label = stringResource(when (option) {
                                CompressionBitrate.HIGH_COMPRESSION -> R.string.compression_bitrate_high
                                CompressionBitrate.MEDIUM -> R.string.compression_bitrate_medium
                                CompressionBitrate.LOW_COMPRESSION -> R.string.compression_bitrate_low
                            })
                            SelectionOption(label, compressionBitrate == option, !exporting) { onCompressionBitrate(option) }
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
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(value = mixMuteAudio, enabled = !exporting, onValueChange = onMixMuteAudio),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = mixMuteAudio, onCheckedChange = null, enabled = !exporting)
                            Text(stringResource(R.string.mix_mute_audio))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(value = mixNormalizeAudio, enabled = !exporting, onValueChange = onMixNormalizeAudio),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = mixNormalizeAudio, onCheckedChange = null, enabled = !exporting)
                            Text(stringResource(R.string.mix_normalize_audio))
                        }
                        if (mixDestination != null && mixSource != null) {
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
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(value = fadeToBlack, enabled = !exporting, onValueChange = onFadeToBlack),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = fadeToBlack, onCheckedChange = null, enabled = !exporting)
                        Text(stringResource(R.string.fade_to_black))
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(value = fadeOutAtEnd, enabled = !exporting, onValueChange = onFadeOutAtEnd),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = fadeOutAtEnd, onCheckedChange = null, enabled = !exporting)
                        Text(stringResource(R.string.fade_to_black_at_end))
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(value = normalizeAudio, enabled = !exporting, onValueChange = onNormalizeAudio),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = normalizeAudio, onCheckedChange = null, enabled = !exporting)
                        Text(stringResource(R.string.normalize_audio))
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MergeDuration(clips, Modifier.weight(1f).padding(end = 8.dp))
                        OutlinedButton(onClick = onClear, enabled = !exporting && clips.isNotEmpty()) {
                            Text(stringResource(R.string.clear_all))
                        }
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

private sealed interface MergeDurationState {
    data object Loading : MergeDurationState
    data object Failed : MergeDurationState
    data class Ready(val durationMs: Long) : MergeDurationState
}

@Composable
private fun AnalysisLoading(message: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(message, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MergeDuration(clips: List<VideoClip>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uris = clips.map { it.uri }
    val state by produceState<MergeDurationState>(MergeDurationState.Loading, uris) {
        value = MergeDurationState.Loading
        value = withContext(Dispatchers.IO) {
            try {
                MergeDurationState.Ready(totalDurationMs(uris.map { readVideoDurationUs(context, it) / 1_000 }))
            } catch (exception: IOException) {
                Log.w("MergeDuration", "Could not read video duration", exception)
                MergeDurationState.Failed
            } catch (exception: SecurityException) {
                Log.w("MergeDuration", "Could not read video duration", exception)
                MergeDurationState.Failed
            } catch (exception: IllegalArgumentException) {
                Log.w("MergeDuration", "Could not read video duration", exception)
                MergeDurationState.Failed
            } catch (exception: IllegalStateException) {
                Log.w("MergeDuration", "Could not read video duration", exception)
                MergeDurationState.Failed
            } catch (exception: ArithmeticException) {
                Log.w("MergeDuration", "Total video duration is too large", exception)
                MergeDurationState.Failed
            }
        }
    }
    when (val current = state) {
        MergeDurationState.Loading -> Text(stringResource(R.string.merge_duration_loading), modifier = modifier)
        MergeDurationState.Failed -> Text(stringResource(R.string.merge_duration_failed), modifier = modifier, color = MaterialTheme.colorScheme.error)
        is MergeDurationState.Ready -> Text(stringResource(R.string.merge_duration, formatDuration(current.durationMs)), modifier = modifier)
    }
}

private sealed interface CompressionEstimateState {
    data object Loading : CompressionEstimateState
    data object Failed : CompressionEstimateState
    data class Ready(val info: CompressionSourceInfo) : CompressionEstimateState
}

@Composable
private fun CompressionEstimates(uri: android.net.Uri, resolution: CompressionResolution, bitrate: CompressionBitrate) {
    val context = LocalContext.current
    val state by produceState<CompressionEstimateState>(CompressionEstimateState.Loading, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                CompressionEstimateState.Ready(readCompressionSourceInfo(context, uri))
            } catch (exception: IOException) {
                Log.w("CompressionEstimate", "Could not read video metadata", exception)
                CompressionEstimateState.Failed
            } catch (exception: SecurityException) {
                Log.w("CompressionEstimate", "Could not read video metadata", exception)
                CompressionEstimateState.Failed
            } catch (exception: IllegalArgumentException) {
                Log.w("CompressionEstimate", "Could not read video metadata", exception)
                CompressionEstimateState.Failed
            } catch (exception: IllegalStateException) {
                Log.w("CompressionEstimate", "Could not read video metadata", exception)
                CompressionEstimateState.Failed
            }
        }
    }
    when (val current = state) {
        CompressionEstimateState.Loading -> Text(stringResource(R.string.compression_estimate_loading))
        CompressionEstimateState.Failed -> Text(stringResource(R.string.compression_estimate_failed), color = MaterialTheme.colorScheme.error)
        is CompressionEstimateState.Ready -> {
            val info = current.info
            val originalSize = info.originalSizeBytes?.let { Formatter.formatShortFileSize(context, it) }
                ?: stringResource(R.string.compression_size_unknown)
            val targetBitrate = compressionTargetBitrate(info.width, info.height, resolution, bitrate)
            val target = Formatter.formatShortFileSize(context, estimateCompressionBytes(info.durationUs, targetBitrate, info.audioBitrate))
            Text(stringResource(R.string.compression_original_size, originalSize), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(if (info.audioBitrate == null) R.string.compression_estimate_video_only else R.string.compression_estimate_target, target),
                style = MaterialTheme.typography.titleSmall,
            )
            CompressionBitrate.entries.forEach { option ->
                val label = stringResource(when (option) {
                    CompressionBitrate.HIGH_COMPRESSION -> R.string.compression_bitrate_high
                    CompressionBitrate.MEDIUM -> R.string.compression_bitrate_medium
                    CompressionBitrate.LOW_COMPRESSION -> R.string.compression_bitrate_low
                })
                val optionBitrate = compressionTargetBitrate(info.width, info.height, resolution, option)
                val size = Formatter.formatShortFileSize(context, estimateCompressionBytes(info.durationUs, optionBitrate, info.audioBitrate))
                Text(stringResource(R.string.compression_estimate_option, label, size), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.compression_estimate_explanation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SelectionOption(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)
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