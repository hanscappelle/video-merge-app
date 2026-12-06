package be.hcpl.android.videomerge

internal fun <T> analyzeSplitPreview(
    readDuration: () -> Long,
    onDuration: (Long) -> Unit,
    analyzeAudio: () -> T,
): T {
    val duration = readDuration()
    onDuration(duration)
    return analyzeAudio()
}
