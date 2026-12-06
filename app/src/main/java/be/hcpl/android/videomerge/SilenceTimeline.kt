package be.hcpl.android.videomerge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
internal fun SilenceTimeline(preview: SilencePreview, clipKey: String) {
    val audioColor = MaterialTheme.colorScheme.primary
    val paddingColor = Color(0xFFE0A12E)
    val removedColor = MaterialTheme.colorScheme.error
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val description = stringResource(R.string.trim_preview_description)
    val positionDescription = stringResource(R.string.trim_timeline_position)
    var zoom by rememberSaveable(clipKey) { mutableIntStateOf(1) }
    var position by rememberSaveable(clipKey) { mutableFloatStateOf(0f) }
    val viewport = silenceTimelineViewport(preview.durationUs, zoom, position)
    val visibleUs = viewport.endUs - viewport.startUs
    val scrollableUs = preview.durationUs - visibleUs
    val startUs = viewport.startUs
    val endUs = viewport.endUs
    val samples = remember(preview, startUs, endUs) { silenceTimelineSamples(preview, startUs, endUs) }

    fun changeZoom(newZoom: Int) {
        val center = startUs + visibleUs / 2.0
        val newVisibleUs = (preview.durationUs / newZoom).coerceAtLeast(1L)
        val newScrollableUs = preview.durationUs - newVisibleUs
        position = if (newScrollableUs == 0L) 0f else
            ((center - newVisibleUs / 2.0) / newScrollableUs).toFloat().coerceIn(0f, 1f)
        zoom = newZoom
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { changeZoom(zoom / 2) }, enabled = zoom > 1) {
                Text(stringResource(R.string.trim_zoom_out))
            }
            Text(stringResource(R.string.trim_zoom_level, zoom), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            OutlinedButton(onClick = { changeZoom(zoom * 2) }, enabled = zoom < 64 && visibleUs > 20_000L) {
                Text(stringResource(R.string.trim_zoom_in))
            }
        }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(56.dp)
                .clip(RoundedCornerShape(4.dp))
                .pointerInput(zoom, scrollableUs) {
                    if (scrollableUs > 0) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            position = (position - dragAmount / size.width * visibleUs.toDouble() / scrollableUs).toFloat().coerceIn(0f, 1f)
                        }
                    }
                }
                .semantics { contentDescription = description },
        ) {
            drawRect(trackColor)
            val slotWidth = size.width / samples.size.coerceAtLeast(1)
            samples.forEachIndexed { index, sample ->
                val color = when (sample.state) {
                    SilenceWindowState.AUDIO -> audioColor
                    SilenceWindowState.PADDING -> paddingColor
                    SilenceWindowState.REMOVED -> removedColor
                }
                val barHeight = (sample.level * size.height).coerceAtLeast(2f)
                drawRect(
                    color = color,
                    topLeft = Offset(index * slotWidth, (size.height - barHeight) / 2f),
                    size = Size((slotWidth * 0.72f).coerceAtLeast(1f), barHeight),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTimelineTime(startUs, zoom > 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatTimelineTime(endUs, zoom > 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (zoom > 1) {
            Text(positionDescription, style = MaterialTheme.typography.labelSmall)
            Slider(
                value = position,
                onValueChange = { position = it },
                modifier = Modifier.semantics { contentDescription = positionDescription },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TimelineLegend(audioColor, stringResource(R.string.trim_preview_audio))
            TimelineLegend(paddingColor, stringResource(R.string.trim_preview_padding))
            TimelineLegend(removedColor, stringResource(R.string.trim_preview_removed))
        }
        if (!preview.hasAudibleAudio) {
            Text(stringResource(R.string.trim_preview_no_audio), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Text(
            stringResource(
                R.string.trim_preview_summary,
                preview.gapCount,
                preview.removedDurationUs / 1_000_000.0,
                preview.paddingDurationUs / 1_000_000.0,
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun formatTimelineTime(timeUs: Long, showMillis: Boolean): String {
    val timeMs = timeUs / 1_000
    return if (showMillis) String.format(Locale.ROOT, "%s.%03d", formatDuration(timeMs), timeMs % 1_000)
    else formatDuration(timeMs)
}

@Composable
internal fun SplitAudioTimeline(samples: List<Float>, durationUs: Long) {
    val audioColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val description = stringResource(R.string.split_audio_timeline_description)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier.fillMaxWidth().height(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .semantics { contentDescription = description },
        ) {
            drawRect(trackColor)
            val slotWidth = size.width / samples.size.coerceAtLeast(1)
            samples.forEachIndexed { index, level ->
                val barHeight = (level * size.height).coerceAtLeast(2f)
                drawRect(
                    color = audioColor,
                    topLeft = Offset(index * slotWidth, (size.height - barHeight) / 2f),
                    size = Size((slotWidth * 0.72f).coerceAtLeast(1f), barHeight),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatDuration(durationUs / 1_000), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TimelineLegend(color: Color, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).background(color, RoundedCornerShape(2.dp)))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}