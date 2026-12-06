package be.hcpl.android.videomerge

import kotlin.math.log10
import kotlin.math.pow

internal data class AudioWindow(val startUs: Long, val endUs: Long, val rms: Double)
internal data class VideoRange(val startUs: Long, val endUs: Long)
internal data class SilenceAnalysis(val windows: List<AudioWindow>, val frameTimesUs: List<Long>, val durationUs: Long)
internal enum class SilenceWindowState { AUDIO, PADDING, REMOVED }
internal data class SilenceTimelineSample(val level: Float, val state: SilenceWindowState)
internal data class SilencePreview(
    val durationUs: Long,
    val retainedRanges: List<VideoRange>,
    val windows: List<AudioWindow>,
    val states: List<SilenceWindowState>,
    val gapCount: Int,
    val removedDurationUs: Long,
    val paddingDurationUs: Long,
    val hasAudibleAudio: Boolean,
)

internal fun calculateAudioTimelineSamples(windows: List<AudioWindow>, maxSamples: Int = 480): List<Float> {
    require(maxSamples > 0)
    if (windows.isEmpty()) return emptyList()
    val sampleCount = minOf(maxSamples, windows.size)
    return (0 until sampleCount).map { sampleIndex ->
        val start = sampleIndex * windows.size / sampleCount
        val end = (sampleIndex + 1) * windows.size / sampleCount
        var maxRms = 0.0
        for (index in start until end) maxRms = maxOf(maxRms, windows[index].rms)
        if (maxRms <= 0.0) 0.04f else ((20.0 * log10(maxRms) + 60.0) / 60.0).toFloat().coerceIn(0.04f, 1f)
    }
}

internal fun calculateSilencePreview(
    analysis: SilenceAnalysis,
    thresholdDb: Float,
    beforeFrames: Int,
    afterFrames: Int,
): SilencePreview {
    val retained = calculateKeptRanges(
        analysis.windows, analysis.frameTimesUs, analysis.durationUs, thresholdDb, beforeFrames, afterFrames,
    )
    val threshold = 10.0.pow(thresholdDb / 20.0)
    val states = ArrayList<SilenceWindowState>(analysis.windows.size)
    var retainedIndex = 0
    var gapCount = 0
    var inRemovedGap = false
    var paddingDurationUs = 0L
    analysis.windows.forEach { window ->
        while (retainedIndex < retained.size && retained[retainedIndex].endUs <= window.startUs) retainedIndex++
        val midpoint = (window.startUs + window.endUs) / 2
        val isRetained = retainedIndex < retained.size && midpoint in retained[retainedIndex].startUs until retained[retainedIndex].endUs
        val isQuiet = window.rms < threshold
        val state = when {
            !isRetained -> SilenceWindowState.REMOVED
            isQuiet -> SilenceWindowState.PADDING
            else -> SilenceWindowState.AUDIO
        }
        if (state == SilenceWindowState.REMOVED && !inRemovedGap) gapCount++
        inRemovedGap = state == SilenceWindowState.REMOVED
        if (state == SilenceWindowState.PADDING) paddingDurationUs += window.endUs - window.startUs
        states.add(state)
    }

    val retainedDurationUs = retained.sumOf { it.endUs - it.startUs }
    return SilencePreview(
        durationUs = analysis.durationUs,
        retainedRanges = retained,
        windows = analysis.windows,
        states = states,
        gapCount = gapCount,
        removedDurationUs = (analysis.durationUs - retainedDurationUs).coerceAtLeast(0),
        paddingDurationUs = paddingDurationUs,
        hasAudibleAudio = analysis.windows.any { it.rms >= threshold },
    )
}

internal fun silenceTimelineSamples(
    preview: SilencePreview,
    startUs: Long,
    endUs: Long,
    maxSamples: Int = 480,
): List<SilenceTimelineSample> {
    require(startUs >= 0 && endUs > startUs && endUs <= preview.durationUs && maxSamples > 0)
    val windows = preview.windows
    val first = windows.binarySearch { if (it.endUs <= startUs) -1 else 1 }.let { -it - 1 }
    val last = windows.binarySearch { if (it.startUs < endUs) -1 else 1 }.let { -it - 1 }
    val count = last - first
    val sampleCount = minOf(maxSamples, count)
    val samples = (0 until sampleCount).map { sampleIndex ->
        val start = first + (sampleIndex.toLong() * count / sampleCount).toInt()
        val end = first + ((sampleIndex + 1L) * count / sampleCount).toInt()
        var maxRms = 0.0
        var audioCount = 0
        var paddingCount = 0
        var removedCount = 0
        for (index in start until end) {
            maxRms = maxOf(maxRms, windows[index].rms)
            when (preview.states[index]) {
                SilenceWindowState.AUDIO -> audioCount++
                SilenceWindowState.PADDING -> paddingCount++
                SilenceWindowState.REMOVED -> removedCount++
            }
        }
        val state = when {
            removedCount >= paddingCount && removedCount >= audioCount -> SilenceWindowState.REMOVED
            paddingCount >= audioCount -> SilenceWindowState.PADDING
            else -> SilenceWindowState.AUDIO
        }
        val level = if (maxRms <= 0.0) 0f else ((20.0 * log10(maxRms) + 60.0) / 60.0).toFloat().coerceIn(0.04f, 1f)
        SilenceTimelineSample(level, state)
    }
    return samples
}

internal fun silenceTimelineViewport(durationUs: Long, zoom: Int, position: Float): VideoRange {
    require(durationUs > 0 && zoom >= 1 && position.isFinite() && position in 0f..1f)
    val visibleUs = (durationUs / zoom).coerceAtLeast(1L)
    val scrollableUs = durationUs - visibleUs
    val startUs = (scrollableUs * position.toDouble()).toLong().coerceIn(0L, scrollableUs)
    return VideoRange(startUs, startUs + visibleUs)
}

internal fun calculateKeptRanges(
    windows: List<AudioWindow>,
    frameTimesUs: List<Long>,
    durationUs: Long,
    thresholdDb: Float,
    beforeFrames: Int,
    afterFrames: Int,
    minimumSilenceUs: Long = 300_000,
): List<VideoRange> {
    require(durationUs > 0 && thresholdDb.isFinite() && beforeFrames >= 0 && afterFrames >= 0)
    require(windows.isNotEmpty() && frameTimesUs.isNotEmpty())
    val threshold = 10.0.pow(thresholdDb / 20.0)
    if (windows.none { it.rms >= threshold }) return emptyList()
    val frames = frameTimesUs.filter { it in 0 until durationUs }.distinct().sorted()
    require(frames.isNotEmpty())

    fun frameIndex(timeUs: Long): Int {
        val index = frames.binarySearch(timeUs)
        return if (index >= 0) index else -index - 1
    }
    fun frameTime(index: Int): Long = frames.getOrElse(index) { durationUs }

    val retained = mutableListOf<VideoRange>()
    var keptStart = 0L
    var silenceStart: Long? = null
    fun removeSilence(start: Long, end: Long) {
        if (end - start < minimumSilenceUs) return
        val firstRemoved = (frameIndex(start) + beforeFrames).coerceAtMost(frames.size)
        val afterRemoved = (frameIndex(end) - afterFrames).coerceAtLeast(0)
        val removeStart = frameTime(firstRemoved)
        val removeEnd = frameTime(afterRemoved)
        if (removeEnd > removeStart) {
            if (removeStart > keptStart) retained.add(VideoRange(keptStart, removeStart))
            keptStart = maxOf(keptStart, removeEnd)
        }
    }
    windows.forEach { window ->
        if (window.rms < threshold) {
            if (silenceStart == null) silenceStart = window.startUs.coerceAtLeast(0)
        } else {
            silenceStart?.let { removeSilence(it, window.startUs.coerceAtMost(durationUs)) }
            silenceStart = null
        }
    }
    silenceStart?.let { removeSilence(it, durationUs) }
    if (keptStart < durationUs) retained.add(VideoRange(keptStart, durationUs))
    return retained
}