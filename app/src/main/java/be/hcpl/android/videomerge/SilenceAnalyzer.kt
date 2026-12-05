package be.hcpl.android.videomerge

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.sqrt

private const val WINDOW_US = 20_000L

internal fun analyzeSilenceData(
    context: Context,
    uri: Uri,
    includeVideoFrames: Boolean = true,
    requireAudioTrack: Boolean = true,
): SilenceAnalysis {
    val videoExtractor = MediaExtractor()
    val frames = mutableListOf<Long>()
    val durationUs: Long
    try {
        videoExtractor.setDataSource(context, uri, null)
        val videoTrack = (0 until videoExtractor.trackCount).firstOrNull {
            videoExtractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        } ?: throw IOException("The selected file has no video track.")
        val format = videoExtractor.getTrackFormat(videoTrack)
        if (!format.containsKey(MediaFormat.KEY_DURATION)) throw IOException("Could not read the video duration.")
        durationUs = format.getLong(MediaFormat.KEY_DURATION)
        if (includeVideoFrames) {
            videoExtractor.selectTrack(videoTrack)
            while (videoExtractor.sampleTime >= 0) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                frames.add(videoExtractor.sampleTime)
                videoExtractor.advance()
            }
        }
    } finally {
        videoExtractor.release()
    }

    val audioExtractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        audioExtractor.setDataSource(context, uri, null)
        val audioTrack = (0 until audioExtractor.trackCount).firstOrNull {
            audioExtractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: if (requireAudioTrack) {
            throw IOException("The selected video has no audio track.")
        } else {
            return SilenceAnalysis(emptyList(), frames, durationUs)
        }
        val inputFormat = audioExtractor.getTrackFormat(audioTrack)
        val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: throw IOException("Could not read the audio format.")
        audioExtractor.selectTrack(audioTrack)
        val codec = MediaCodec.createDecoderByType(mime)
        decoder = codec
        codec.configure(inputFormat, null, null, 0)
        codec.start()
        var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var inputEnded = false
        var outputEnded = false
        val info = MediaCodec.BufferInfo()
        val windows = mutableListOf<AudioWindow>()
        var currentWindow = 0L
        var sumSquares = 0.0
        var sampleCount = 0L

        fun finishWindow() {
            val start = currentWindow * WINDOW_US
            if (start < durationUs) {
                windows.add(AudioWindow(start, minOf(start + WINDOW_US, durationUs), if (sampleCount == 0L) 0.0 else sqrt(sumSquares / sampleCount)))
            }
            currentWindow++
            sumSquares = 0.0
            sampleCount = 0
        }

        while (!outputEnded) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (!inputEnded) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val buffer = codec.getInputBuffer(index) ?: throw IOException("Could not access audio input.")
                    val size = audioExtractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, audioExtractor.sampleTime, 0)
                        audioExtractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, 10_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val format = codec.outputFormat
                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
            } else if (index >= 0) {
                val buffer = codec.getOutputBuffer(index) ?: throw IOException("Could not access decoded audio.")
                buffer.order(ByteOrder.nativeOrder())
                buffer.position(info.offset)
                buffer.limit(info.offset + info.size)
                val bytesPerSample = when (encoding) {
                    AudioFormat.ENCODING_PCM_8BIT -> 1
                    AudioFormat.ENCODING_PCM_16BIT -> 2
                    AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                    else -> throw IOException("Unsupported decoded audio format.")
                }
                var frame = 0L
                while (buffer.remaining() >= bytesPerSample * channels) {
                    val timeUs = maxOf(0, info.presentationTimeUs + frame * 1_000_000L / sampleRate)
                    val window = timeUs / WINDOW_US
                    while (currentWindow < window && currentWindow * WINDOW_US < durationUs) finishWindow()
                    repeat(channels) {
                        val sample = when (encoding) {
                            AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 0xff) - 128) / 128.0
                            AudioFormat.ENCODING_PCM_16BIT -> buffer.short / 32768.0
                            AudioFormat.ENCODING_PCM_FLOAT -> buffer.float.toDouble()
                            AudioFormat.ENCODING_PCM_32BIT -> buffer.int / 2147483648.0
                            else -> {
                                val low = buffer.get().toInt() and 0xff
                                val middle = buffer.get().toInt() and 0xff
                                val high = buffer.get().toInt()
                                ((high shl 16) or (middle shl 8) or low) / 8388608.0
                            }
                        }
                        if (timeUs < durationUs) {
                            sumSquares += sample * sample
                            sampleCount++
                        }
                    }
                    frame++
                }
                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(index, false)
            }
        }
        while (currentWindow * WINDOW_US < durationUs) finishWindow()
        return SilenceAnalysis(windows, frames, durationUs)
    } finally {
        decoder?.release()
        audioExtractor.release()
    }
}

internal fun analyzeSilence(
    context: Context,
    uri: Uri,
    thresholdDb: Float,
    beforeFrames: Int,
    afterFrames: Int,
): List<VideoRange> = calculateSilencePreview(
    analyzeSilenceData(context, uri), thresholdDb, beforeFrames, afterFrames,
).retainedRanges