package be.hcpl.android.videomerge

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class AudioLevel(val rms: Double, val peak: Double)

internal fun analyzeAudioLevel(context: Context, uri: Uri, retainedRanges: List<VideoRange>? = null): AudioLevel? {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    var sumSquares = 0.0
    var peak = 0.0
    var sampleCount = 0L
    try {
        extractor.setDataSource(context, uri, null)
        val audioTrack = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        val inputFormat = extractor.getTrackFormat(audioTrack)
        val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: throw IOException("Could not read the audio format.")
        extractor.selectTrack(audioTrack)
        val codec = MediaCodec.createDecoderByType(mime)
        decoder = codec
        codec.configure(inputFormat, null, null, 0)
        codec.start()
        var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding = android.media.AudioFormat.ENCODING_PCM_16BIT
        var inputEnded = false
        var outputEnded = false
        var retainedRangeIndex = 0
        val info = MediaCodec.BufferInfo()
        while (!outputEnded) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (!inputEnded) {
                val inputIndex = codec.dequeueInputBuffer(10_000)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex) ?: throw IOException("Could not access audio input.")
                    val size = extractor.readSampleData(inputBuffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
            if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val outputFormat = codec.outputFormat
                sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channelCount = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    encoding = outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }
            } else if (outputIndex >= 0) {
                val outputBuffer = codec.getOutputBuffer(outputIndex)
                if (outputBuffer != null && info.size > 0) {
                    outputBuffer.order(ByteOrder.nativeOrder())
                    outputBuffer.position(info.offset)
                    outputBuffer.limit(info.offset + info.size)
                    val bytesPerSample = when (encoding) {
                        android.media.AudioFormat.ENCODING_PCM_8BIT -> 1
                        android.media.AudioFormat.ENCODING_PCM_16BIT -> 2
                        android.media.AudioFormat.ENCODING_PCM_FLOAT,
                        android.media.AudioFormat.ENCODING_PCM_32BIT -> 4
                        android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                        else -> throw IOException("Unsupported decoded audio format.")
                    }
                    var frame = 0L
                    while (outputBuffer.remaining() >= bytesPerSample * channelCount) {
                        val timeUs = maxOf(0, info.presentationTimeUs + frame * 1_000_000L / sampleRate)
                        while (retainedRanges != null && retainedRangeIndex < retainedRanges.size && retainedRanges[retainedRangeIndex].endUs <= timeUs) {
                            retainedRangeIndex++
                        }
                        val includeFrame = retainedRanges == null ||
                            (retainedRangeIndex < retainedRanges.size && timeUs in retainedRanges[retainedRangeIndex].startUs until retainedRanges[retainedRangeIndex].endUs)
                        repeat(channelCount) {
                            val sample = when (encoding) {
                                android.media.AudioFormat.ENCODING_PCM_8BIT -> ((outputBuffer.get().toInt() and 0xff) - 128) / 128.0
                                android.media.AudioFormat.ENCODING_PCM_16BIT -> outputBuffer.short / 32768.0
                                android.media.AudioFormat.ENCODING_PCM_FLOAT -> outputBuffer.float.toDouble()
                                android.media.AudioFormat.ENCODING_PCM_32BIT -> outputBuffer.int / 2147483648.0
                                android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                    val low = outputBuffer.get().toInt() and 0xff
                                    val middle = outputBuffer.get().toInt() and 0xff
                                    val high = outputBuffer.get().toInt()
                                    ((high shl 16) or (middle shl 8) or low) / 8388608.0
                                }
                                else -> throw IOException("Unsupported decoded audio format.")
                            }
                            if (includeFrame) {
                                sumSquares += sample * sample
                                peak = maxOf(peak, abs(sample))
                                sampleCount++
                            }
                        }
                        frame++
                    }
                }
                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(outputIndex, false)
            }
        }
    } finally {
        decoder?.release()
        extractor.release()
    }
    return if (sampleCount == 0L) null else AudioLevel(sqrt(sumSquares / sampleCount), peak)
}

internal fun calculateOutputNormalizationGain(level: AudioLevel?): Float {
    if (level == null || level.rms <= 0.00001) return 1f
    val targetRms = 0.1
    val requestedGain = targetRms / level.rms
    val peakLimitedGain = if (level.peak > 0.0) 0.98 / level.peak else requestedGain
    return minOf(requestedGain, 4.0, peakLimitedGain).toFloat()
}

internal fun calculateAudioNormalizationGains(levels: List<AudioLevel?>): List<Float> {
    val audibleLevels = levels.filter { it != null && it.rms > 0.00001 }.map { it!! }
    if (audibleLevels.isEmpty()) return List(levels.size) { 1f }
    val targetRms = exp(audibleLevels.map { ln(it.rms) }.average())
    return levels.map { level ->
        if (level == null || level.rms <= 0.00001) {
            1f
        } else {
            val requestedGain = targetRms / level.rms
            val peakLimitedGain = if (level.peak > 0.0) 0.98 / level.peak else requestedGain
            minOf(requestedGain, 4.0, peakLimitedGain).toFloat()
        }
    }
}

internal class PcmGainAudioProcessor(private val gain: Float) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        val outputBuffer = replaceOutputBuffer(inputBuffer.remaining())
        while (inputBuffer.remaining() >= Short.SIZE_BYTES) {
            val sample = (inputBuffer.short * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outputBuffer.putShort(sample.toShort())
        }
        outputBuffer.flip()
    }
}