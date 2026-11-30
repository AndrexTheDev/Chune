package com.chune.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DecodedInstrumental(
    val title: String,
    val interleavedSamples: FloatArray,
    val numFrames: Int,
    val channels: Int,
    val sampleRate: Int,
    val durationSec: Float,
    val waveformPeaks: List<Float>
)

/**
 * InstrumentalDecoder
 * Decodes user-selected instrumental backing tracks (MP3, WAV, M4A/AAC, FLAC, OGG)
 * from Android Storage Access Framework Content URIs into stereo float PCM,
 * plus computes a normalized 72-bar waveform envelope for instant UI scrubbing.
 */
object InstrumentalDecoder {

    private const val MAX_DURATION_SECONDS = 600 // Cap at 10 minutes (~220 MB RAM max)
    private const val WAVEFORM_BARS = 72

    suspend fun decodeFromUri(context: Context, uri: Uri): Result<DecodedInstrumental> =
        withContext(Dispatchers.IO) {
            runCatching {
                val displayName = resolveFileName(context, uri)
                val extractor = MediaExtractor()

                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    extractor.setDataSource(pfd.fileDescriptor)
                } ?: error("Unable to open selected audio file")

                var audioTrackIndex = -1
                var trackFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        trackFormat = fmt
                        break
                    }
                }

                if (audioTrackIndex < 0 || trackFormat == null) {
                    extractor.release()
                    error("Selected file does not contain a supported audio track")
                }

                extractor.selectTrack(audioTrackIndex)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
                var sampleRate = trackFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
                var channels = trackFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 2)

                val codec = MediaCodec.createDecoderByType(mime)
                codec.configure(trackFormat, null, null, 0)
                codec.start()

                val maxFramesAllowed = sampleRate * MAX_DURATION_SECONDS
                val chunks = ArrayList<FloatArray>(256)
                var totalFloats = 0

                val bufferInfo = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false

                try {
                    while (!sawOutputEos) {
                        if (!sawInputEos) {
                            val inIdx = codec.dequeueInputBuffer(10_000L)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)!!
                                inBuf.clear()
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    sawInputEos = true
                                } else {
                                    val pts = extractor.sampleTime
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                    extractor.advance()
                                }
                            }
                        }

                        val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                        when {
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val outFmt = codec.outputFormat
                                sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                                channels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                                    .coerceIn(1, 2)
                            }

                            outIdx >= 0 -> {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                val pcmEncoding = codec.outputFormat.getIntegerOrDefault(
                                    MediaFormat.KEY_PCM_ENCODING,
                                    AudioFormat.ENCODING_PCM_16BIT
                                )
                                val rawChannels = codec.outputFormat.getIntegerOrDefault(
                                    MediaFormat.KEY_CHANNEL_COUNT,
                                    channels
                                ).coerceAtLeast(1)

                                if (outBuf != null && bufferInfo.size > 0) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    val decodedFloats = extractPcmToFloat(outBuf, pcmEncoding, rawChannels, channels)
                                    if (decodedFloats.isNotEmpty()) {
                                        chunks.add(decodedFloats)
                                        totalFloats += decodedFloats.size
                                    }
                                }

                                codec.releaseOutputBuffer(outIdx, false)

                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    sawOutputEos = true
                                }
                                if (totalFloats / channels >= maxFramesAllowed) {
                                    sawOutputEos = true
                                }
                            }
                        }
                    }
                } finally {
                    runCatching { codec.stop() }
                    runCatching { codec.release() }
                    runCatching { extractor.release() }
                }

                if (totalFloats < channels * 64) {
                    error("Decoded audio track is empty")
                }

                val merged = FloatArray(totalFloats)
                var cursor = 0
                for (c in chunks) {
                    System.arraycopy(c, 0, merged, cursor, c.size)
                    cursor += c.size
                }

                val numFrames = totalFloats / channels
                val peaks = buildWaveformSummary(merged, numFrames, channels, WAVEFORM_BARS)

                DecodedInstrumental(
                    title = displayName,
                    interleavedSamples = merged,
                    numFrames = numFrames,
                    channels = channels,
                    sampleRate = sampleRate,
                    durationSec = numFrames.toFloat() / sampleRate.toFloat(),
                    waveformPeaks = peaks
                )
            }
        }

    private fun extractPcmToFloat(
        buffer: ByteBuffer,
        pcmEncoding: Int,
        sourceChannels: Int,
        targetChannels: Int
    ): FloatArray {
        val leBuf = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val fb = leBuf.asFloatBuffer()
                val totalSamples = fb.remaining()
                val frames = totalSamples / sourceChannels
                val out = FloatArray(frames * targetChannels)
                for (f in 0 until frames) {
                    val ch0 = fb.get(f * sourceChannels).coerceIn(-1f, 1f)
                    val ch1 = if (sourceChannels > 1) fb.get(f * sourceChannels + 1).coerceIn(-1f, 1f) else ch0
                    if (targetChannels == 1) {
                        out[f] = 0.5f * (ch0 + ch1)
                    } else {
                        out[f * 2] = ch0
                        out[f * 2 + 1] = ch1
                    }
                }
                out
            }

            else -> {
                // Default standard ENCODING_PCM_16BIT
                val sb = leBuf.asShortBuffer()
                val totalSamples = sb.remaining()
                val frames = totalSamples / sourceChannels
                val out = FloatArray(frames * targetChannels)
                val invScale = 1.0f / 32768.0f
                for (f in 0 until frames) {
                    val ch0 = sb.get(f * sourceChannels) * invScale
                    val ch1 = if (sourceChannels > 1) sb.get(f * sourceChannels + 1) * invScale else ch0
                    if (targetChannels == 1) {
                        out[f] = 0.5f * (ch0 + ch1)
                    } else {
                        out[f * 2] = ch0
                        out[f * 2 + 1] = ch1
                    }
                }
                out
            }
        }
    }

    internal fun buildWaveformSummary(
        interleaved: FloatArray,
        numFrames: Int,
        channels: Int,
        bars: Int
    ): List<Float> {
        if (numFrames <= 0 || bars <= 0) return List(bars.coerceAtLeast(1)) { 0.15f }
        val rawPeaks = FloatArray(bars)
        var maxGlobal = 0.01f

        for (b in 0 until bars) {
            val startFrame = (b.toLong() * numFrames / bars).toInt()
            val endFrame = min(numFrames, (((b + 1).toLong() * numFrames) / bars).toInt().coerceAtLeast(startFrame + 1))
            val stride = max(1, (endFrame - startFrame) / 64)
            var peak = 0f
            var f = startFrame
            while (f < endFrame) {
                val sample = abs(interleaved[f * channels])
                if (sample > peak) peak = sample
                f += stride
            }
            rawPeaks[b] = peak
            if (peak > maxGlobal) maxGlobal = peak
        }

        return rawPeaks.map { (it / maxGlobal).coerceIn(0.10f, 1.0f) }
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0)
                        if (!name.isNullOrBlank()) {
                            return name.substringBeforeLast('.')
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
            ?: "Instrumental Beat"
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default
}
