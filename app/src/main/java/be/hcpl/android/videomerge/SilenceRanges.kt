package be.hcpl.android.videomerge

import kotlin.math.pow

internal data class AudioWindow(val startUs: Long, val endUs: Long, val rms: Double)
internal data class VideoRange(val startUs: Long, val endUs: Long)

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