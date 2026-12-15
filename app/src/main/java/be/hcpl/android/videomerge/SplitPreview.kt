package be.hcpl.android.videomerge

internal const val MAX_AUTOMATIC_SPLIT_PARTS = 1000

internal fun parseSplitSeconds(value: String, allowZero: Boolean): Long? =
    value.toLongOrNull()?.takeIf { it in (if (allowZero) 0L else 1L)..86_400L }

internal fun automaticSplitRanges(durationUs: Long, sectionSeconds: String, gapSeconds: String): List<VideoRange>? {
    val sectionUs = (parseSplitSeconds(sectionSeconds, false) ?: return null) * 1_000_000
    val gapUs = (parseSplitSeconds(gapSeconds, true) ?: return null) * 1_000_000
    require(durationUs > 0)
    val cycleUs = sectionUs + gapUs
    val count = (durationUs - 1) / cycleUs + 1
    if (count > MAX_AUTOMATIC_SPLIT_PARTS) return null
    return List(count.toInt()) { index ->
        val start = index * cycleUs
        VideoRange(start, start + minOf(sectionUs, durationUs - start))
    }
}

internal fun <T> analyzeSplitPreview(
    readDuration: () -> Long,
    onDuration: (Long) -> Unit,
    analyzeAudio: () -> T,
): T {
    val duration = readDuration()
    onDuration(duration)
    return analyzeAudio()
}
