package com.chune.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * TakeExporter (Milestone 4.3)
 * Hardware-accelerated Android MediaCodec + MediaMuxer studio exporter:
 *   1. High-bitrate 256 kbps AAC (.m4a) audio export (~10x smaller than WAV for instant messaging)
 *   2. 1-Tap Neon Visualizer Video (.mp4, 720x1280 vertical H.264 + AAC) featuring Chune's
 *      signature midnight-navy/magenta/chrome aesthetic, reactive circular waveform & track badge for
 *      TikTok / Instagram Reels / YouTube Shorts!
 */
object TakeExporter {

    private data class WavHeaderInfo(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val dataOffset: Long,
        val dataLength: Long
    )

    suspend fun exportToM4aAac(context: Context, wavFile: File, titleBase: String): Result<File> =
        withContext(Dispatchers.Default) {
            runCatching {
                val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val cleanName = titleBase.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val outM4a = File(exportsDir, "${cleanName}_256k.m4a")
                if (outM4a.exists()) outM4a.delete()

                val hdr = parseWavHeader(wavFile)
                encodeWavToM4aInternal(wavFile, hdr, outM4a)
                outM4a
            }
        }

    suspend fun exportDawStemBundleZip(
        context: Context,
        titleBase: String,
        masterMixWav: File,
        dryStemWav: File,
        tuned24BitStemWav: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val cleanName = titleBase.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val outZip = File(exportsDir, "${cleanName}_DAW_Stems.zip")
            if (outZip.exists()) outZip.delete()

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                val entries = listOf(
                    "01_${cleanName}_Dry_Vocal.wav" to dryStemWav,
                    "02_${cleanName}_Tuned_Vocal_24bit.wav" to tuned24BitStemWav,
                    "03_${cleanName}_Master_Mix.wav" to masterMixWav
                )
                val buffer = ByteArray(16384)
                for ((entryName, srcFile) in entries) {
                    if (!srcFile.exists()) continue
                    zos.putNextEntry(ZipEntry(entryName))
                    srcFile.inputStream().use { input ->
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            zos.write(buffer, 0, n)
                        }
                    }
                    zos.closeEntry()
                }
            }
            outZip
        }
    }

    suspend fun exportNeonVisualizerMp4(
        context: Context,
        wavFile: File,
        title: String,
        presetBadge: String,
        keyBadge: String
    ): Result<File> = withContext(Dispatchers.Default) {
        runCatching {
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val cleanName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val tempM4a = File(exportsDir, "${cleanName}_tmp_audio.m4a")
            val outMp4 = File(exportsDir, "${cleanName}_ChuneNeon.mp4")
            if (tempM4a.exists()) tempM4a.delete()
            if (outMp4.exists()) outMp4.delete()

            val hdr = parseWavHeader(wavFile)
            // Step 1: Encode crystal-clear 256 kbps AAC track
            encodeWavToM4aInternal(wavFile, hdr, tempM4a)

            // Extract per-frame RMS envelope @ 24 FPS (capped at 60 seconds for fast social clip export)
            val fps = 24
            val bytesPerFrame = hdr.channels * (hdr.bitsPerSample / 8)
            val totalAudioFrames = (hdr.dataLength / bytesPerFrame.coerceAtLeast(1)).toInt()
            val maxDurationSec = min(totalAudioFrames.toFloat() / hdr.sampleRate.toFloat(), 60f)
            val totalVideoFrames = max(12, (maxDurationSec * fps).toInt())
            val envelopePerVideoFrame = extractFrameEnvelope(wavFile, hdr, totalVideoFrames)

            // Step 2: Encode 720x1280 H.264 YUV420Flexible Neon Visualizer frames + mux AAC audio!
            val width = 720
            val height = 1280
            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 3_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }

            val videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoEncoder.start()

            val audioExtractor = MediaExtractor()
            audioExtractor.setDataSource(tempM4a.absolutePath)
            var audioInTrack = -1
            var audioFormat: MediaFormat? = null
            for (t in 0 until audioExtractor.trackCount) {
                val f = audioExtractor.getTrackFormat(t)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioInTrack = t
                    audioFormat = f
                    break
                }
            }
            if (audioInTrack >= 0) audioExtractor.selectTrack(audioInTrack)

            val muxer = MediaMuxer(outMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxVideoTrack = -1
            val muxAudioTrack = if (audioFormat != null) muxer.addTrack(audioFormat) else -1
            var muxerStarted = false

            val bufferInfo = MediaCodec.BufferInfo()
            var frameIdx = 0
            var sawInputEos = false
            var sawOutputEos = false

            val hudTitle = title.replace('_', ' ').trim().uppercase( java.util.Locale.US ).take(24)
            val hudSubBadge = listOf(presetBadge.trim(), keyBadge.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" - ")
                .uppercase(java.util.Locale.US)
                .take(28)

            try {
                while (!sawOutputEos) {
                    if (!sawInputEos) {
                        val inIdx = videoEncoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            if (frameIdx >= totalVideoFrames) {
                                videoEncoder.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEos = true
                            } else {
                                val inImg = videoEncoder.getInputImage(inIdx)
                                val ptsUs = (frameIdx.toLong() * 1_000_000L) / fps.toLong()
                                val env = envelopePerVideoFrame[frameIdx]
                                if (inImg != null) {
                                    renderNeonYuvFrame(
                                        inImg, width, height, frameIdx, env, hudTitle, hudSubBadge
                                    )
                                    videoEncoder.queueInputBuffer(
                                        inIdx, 0, width * height * 3 / 2, ptsUs, 0
                                    )
                                } else {
                                    val buf = videoEncoder.getInputBuffer(inIdx)!!
                                    buf.clear()
                                    val yuvBytes = width * height * 3 / 2
                                    val raw = ByteArray(yuvBytes)
                                    fillFallbackNeonNv12(
                                        raw, width, height, frameIdx, env, hudTitle, hudSubBadge
                                    )
                                    buf.put(raw, 0, min(buf.remaining(), raw.size))
                                    videoEncoder.queueInputBuffer(inIdx, 0, raw.size, ptsUs, 0)
                                }
                                frameIdx++
                            }
                        }
                    }

                    val outIdx = videoEncoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxVideoTrack = muxer.addTrack(videoEncoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val encoded = videoEncoder.getOutputBuffer(outIdx)
                            if (encoded != null && bufferInfo.size > 0 && muxerStarted &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(muxVideoTrack, encoded, bufferInfo)
                            }
                            videoEncoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                    }
                }

                // Copy AAC audio samples up to maxDurationSec into MP4 muxer
                if (muxerStarted && muxAudioTrack >= 0 && audioInTrack >= 0) {
                    val copyBuf = ByteBuffer.allocate(65536)
                    val audioInfo = MediaCodec.BufferInfo()
                    val maxPtsUs = (maxDurationSec * 1_000_000f).toLong()
                    while (true) {
                        copyBuf.clear()
                        val size = audioExtractor.readSampleData(copyBuf, 0)
                        if (size < 0) break
                        val pts = audioExtractor.sampleTime
                        if (pts > maxPtsUs) break
                        val extractorFlags = audioExtractor.sampleFlags
                        val codecFlags = if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        audioInfo.set(0, size, pts, codecFlags)
                        muxer.writeSampleData(muxAudioTrack, copyBuf, audioInfo)
                        audioExtractor.advance()
                    }
                }
            } finally {
                runCatching { videoEncoder.stop() }
                runCatching { videoEncoder.release() }
                runCatching { audioExtractor.release() }
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
                runCatching { tempM4a.delete() }
            }

            outMp4
        }
    }

    private fun parseWavHeader(wavFile: File): WavHeaderInfo {
        RandomAccessFile(wavFile, "r").use { raf ->
            require(raf.length() > 44L) { "WAV file is empty" }
            val hdr = ByteArray(12)
            raf.readFully(hdr)
            var sr = 48000
            var ch = 2
            var bits = 16
            var dataOffset = 44L
            var dataLen = (raf.length() - 44L).coerceAtLeast(0L)

            val chunkHdr = ByteArray(8)
            while (raf.filePointer + 8 <= raf.length()) {
                raf.readFully(chunkHdr)
                val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                val size = ByteBuffer.wrap(chunkHdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                if (id == "fmt ") {
                    val fmtBytes = ByteArray(min(size.toInt(), 40))
                    raf.readFully(fmtBytes)
                    val bb = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
                    ch = bb.getShort(2).toInt().coerceIn(1, 2)
                    sr = bb.getInt(4).coerceIn(8000, 96000)
                    bits = bb.getShort(14).toInt()
                    val rem = size - fmtBytes.size + (size and 1L)
                    if (rem > 0) raf.seek(raf.filePointer + rem)
                } else if (id == "data") {
                    dataOffset = raf.filePointer
                    dataLen = min(size, raf.length() - dataOffset)
                    break
                } else {
                    raf.seek(raf.filePointer + size + (size and 1L))
                }
            }
            return WavHeaderInfo(sr, ch, bits, dataOffset, dataLen)
        }
    }

    private fun encodeWavToM4aInternal(wavFile: File, hdr: WavHeaderInfo, outM4a: File) {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            hdr.sampleRate,
            hdr.channels
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32768)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIdx = -1
        var muxStarted = false
        val info = MediaCodec.BufferInfo()

        RandomAccessFile(wavFile, "r").use { raf ->
            raf.seek(hdr.dataOffset)
            var bytesRemaining = hdr.dataLength
            var framesSubmitted = 0L
            var sawInEos = false
            var sawOutEos = false
            val readChunk = ByteArray(8192)

            try {
                while (!sawOutEos) {
                    if (!sawInEos) {
                        val inIdx = encoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)!!
                            inBuf.clear()
                            if (bytesRemaining <= 0L) {
                                encoder.queueInputBuffer(
                                    inIdx, 0, 0,
                                    (framesSubmitted * 1_000_000L) / hdr.sampleRate,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInEos = true
                            } else {
                                if (hdr.bitsPerSample == 24) {
                                    // Convert 24-bit PCM -> 16-bit PCM in-flight for hardware AAC encoder
                                    val maxSamples = min(inBuf.remaining() / 2, 2048)
                                    val bytesToRead = min(bytesRemaining, (maxSamples * 3).toLong()).toInt()
                                    val aligned = (bytesToRead / 3) * 3
                                    val actual = raf.read(readChunk, 0, aligned)
                                    if (actual <= 0) {
                                        bytesRemaining = 0L
                                    } else {
                                        bytesRemaining -= actual
                                        val samples = actual / 3
                                        for (s in 0 until samples) {
                                            // Upper 16 bits of little-endian 24-bit PCM sit at +1 and +2
                                            inBuf.put(readChunk[s * 3 + 1])
                                            inBuf.put(readChunk[s * 3 + 2])
                                        }
                                        val pts = (framesSubmitted * 1_000_000L) / hdr.sampleRate
                                        framesSubmitted += samples / hdr.channels
                                        encoder.queueInputBuffer(inIdx, 0, samples * 2, pts, 0)
                                    }
                                } else {
                                    val toRead = min(bytesRemaining, min(inBuf.remaining(), readChunk.size).toLong()).toInt()
                                    val actual = raf.read(readChunk, 0, toRead)
                                    if (actual <= 0) {
                                        bytesRemaining = 0L
                                    } else {
                                        bytesRemaining -= actual
                                        inBuf.put(readChunk, 0, actual)
                                        val pts = (framesSubmitted * 1_000_000L) / hdr.sampleRate
                                        framesSubmitted += (actual / 2) / hdr.channels
                                        encoder.queueInputBuffer(inIdx, 0, actual, pts, 0)
                                    }
                                }
                            }
                        }
                    }

                    val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            trackIdx = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxStarted = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && muxStarted &&
                                (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                muxer.writeSampleData(trackIdx, outBuf, info)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutEos = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
                if (muxStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        }
    }

    private fun extractFrameEnvelope(wavFile: File, hdr: WavHeaderInfo, numVideoFrames: Int): FloatArray {
        val out = FloatArray(numVideoFrames) { 0.05f }
        RandomAccessFile(wavFile, "r").use { raf ->
            val bytesPerSample = (hdr.bitsPerSample / 8).coerceIn(2, 4)
            val channels = hdr.channels.coerceIn(1, 2)
            val frameAlign = (bytesPerSample * channels).toLong()
            val stepBytes = max(frameAlign.toInt(), (hdr.dataLength / numVideoFrames.coerceAtLeast(1)).toInt())
            val bufSize = ((min(stepBytes, 4096) / frameAlign.toInt()) * frameAlign.toInt())
                .coerceAtLeast(frameAlign.toInt())
            val buf = ByteArray(bufSize)
            for (f in 0 until numVideoFrames) {
                val rawRel = (f.toLong() * hdr.dataLength) / numVideoFrames.coerceAtLeast(1)
                val alignedRel = (rawRel / frameAlign) * frameAlign
                val pos = hdr.dataOffset + alignedRel
                if (pos >= raf.length()) break
                raf.seek(pos)
                val maxReadable = min(buf.size.toLong(), (hdr.dataOffset + hdr.dataLength) - pos).toInt()
                if (maxReadable < frameAlign) break
                val n = raf.read(buf, 0, maxReadable)
                if (n <= 0) break
                val peak = computePcmPeakNormalized(buf, n, hdr.bitsPerSample, channels)
                out[f] = (peak * 1.45f).coerceIn(0.05f, 1.0f)
            }
        }
        return out
    }

    /**
     * Pure-Kotlin little-endian signed 16/24/32-bit PCM peak detector (M2.9.2).
     * Strictly frame-aligned so low-amplitude LSB toggles never masquerade as full-scale MSB spikes!
     */
    internal fun computePcmPeakNormalized(
        buf: ByteArray,
        validBytes: Int,
        bitsPerSample: Int,
        channels: Int
    ): Float {
        val bps = (bitsPerSample / 8).coerceIn(2, 4)
        val ch = channels.coerceIn(1, 2)
        val frameBytes = bps * ch
        val limit = (min(validBytes, buf.size) / frameBytes) * frameBytes
        var peak = 0f
        var idx = 0
        while (idx + frameBytes <= limit) {
            for (c in 0 until ch) {
                val base = idx + c * bps
                val amp = when (bps) {
                    2 -> {
                        val lo = buf[base].toInt() and 0xFF
                        val hi = buf[base + 1].toInt() // Signed MSB sign-extends
                        val s16 = (hi shl 8) or lo
                        abs(s16.toFloat()) / 32768f
                    }
                    3 -> {
                        val b0 = buf[base].toInt() and 0xFF
                        val b1 = buf[base + 1].toInt() and 0xFF
                        val b2 = buf[base + 2].toInt() // Signed MSB sign-extends
                        val s24 = b0 or (b1 shl 8) or (b2 shl 16)
                        abs(s24.toFloat()) / 8388608f
                    }
                    else -> {
                        val b0 = buf[base].toInt() and 0xFF
                        val b1 = buf[base + 1].toInt() and 0xFF
                        val b2 = buf[base + 2].toInt() and 0xFF
                        val b3 = buf[base + 3].toInt()
                        val s32 = b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                        abs(s32.toDouble() / 2147483648.0).toFloat()
                    }
                }
                if (amp > peak) peak = amp
            }
            idx += frameBytes
        }
        return peak.coerceIn(0f, 1f)
    }

    /**
     * Direct zero-GC YUV420 Image renderer using Chune's midnight-navy background,
     * logo magenta pulse ring (limited-range YUV 121/139/202) and silver-lilac core (190/139/126).
     */
    private fun renderNeonYuvFrame(
        image: android.media.Image,
        width: Int,
        height: Int,
        frameIdx: Int,
        envelope: Float,
        hudTitle: String,
        hudSubBadge: String
    ) {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride

        val cx = width / 2f
        val cy = height / 2f
        val outerR = 155f + envelope * 85f
        val innerR = 72f + envelope * 36f
        val phase = frameIdx * 0.14f

        // Fill midnight navy studio background (Y=10, U=134, V=125).
        for (y in 0 until height) {
            val rowPos = y * yRowStride
            for (x in 0 until width) {
                yBuf.put(rowPos + x, 10.toByte())
            }
        }
        for (uvY in 0 until height / 2) {
            val rowPos = uvY * uvRowStride
            for (uvX in 0 until width / 2) {
                val idx = rowPos + uvX * uvPixelStride
                if (idx < uBuf.limit()) uBuf.put(idx, 134.toByte())
                if (idx < vBuf.limit()) vBuf.put(idx, 125.toByte())
            }
        }

        // Draw 360-degree reactive magenta and silver-lilac vocal rings.
        val minY = max(0, (cy - outerR - 24).toInt())
        val maxY = min(height - 1, (cy + outerR + 24).toInt())
        val minX = max(0, (cx - outerR - 24).toInt())
        val maxX = min(width - 1, (cx + outerR + 24).toInt())

        for (py in minY..maxY step 2) {
            for (px in minX..maxX step 2) {
                val dx = px - cx
                val dy = py - cy
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                val angle = kotlin.math.atan2(dy, dx)
                val wave = sin(angle * 6f + phase) * 14f * envelope + cos(angle * 3f - phase) * 8f * envelope

                val isOuterRing = abs(dist - (outerR + wave)) < 11f
                val isInnerCore = abs(dist - innerR) < 7f

                if (isOuterRing || isInnerCore) {
                    val luma = if (isOuterRing) 121 else 190
                    val cb = if (isOuterRing) 139 else 139
                    val cr = if (isOuterRing) 202 else 126

                    for (sy in 0..1) {
                        for (sx in 0..1) {
                            val yy = py + sy
                            val xx = px + sx
                            if (yy < height && xx < width) {
                                yBuf.put(yy * yRowStride + xx, luma.toByte())
                            }
                        }
                    }
                    val uvIdx = (py / 2) * uvRowStride + (px / 2) * uvPixelStride
                    if (uvIdx < uBuf.limit()) uBuf.put(uvIdx, cb.toByte())
                    if (uvIdx < vBuf.limit()) vBuf.put(uvIdx, cr.toByte())
                }
            }
        }

        // Render crisp 5x7 Neon Studio HUD Typography (Top Brand + Bottom Track & Preset/Key Badge)
        drawCenteredTextOnImage(
            yBuf, uBuf, vBuf, yRowStride, uvRowStride, uvPixelStride,
            width, height, topY = 148, scale = 6, text = "CHUNE STUDIO",
            luma = 121, cb = 139, cr = 202 // Logo magenta
        )
        if (hudTitle.isNotEmpty()) {
            drawCenteredTextOnImage(
                yBuf, uBuf, vBuf, yRowStride, uvRowStride, uvPixelStride,
                width, height, topY = height - 252, scale = 4, text = hudTitle,
                luma = 235, cb = 128, cr = 128 // Crisp Studio White
            )
        }
        if (hudSubBadge.isNotEmpty()) {
            drawCenteredTextOnImage(
                yBuf, uBuf, vBuf, yRowStride, uvRowStride, uvPixelStride,
                width, height, topY = height - 196, scale = 3, text = hudSubBadge,
                luma = 190, cb = 139, cr = 126 // Silver-lilac logo highlight
            )
        }
    }

    private fun fillFallbackNeonNv12(
        raw: ByteArray,
        width: Int,
        height: Int,
        frameIdx: Int,
        env: Float,
        hudTitle: String,
        hudSubBadge: String
    ) {
        val ySize = width * height
        java.util.Arrays.fill(raw, 0, ySize, 10.toByte())
        for (i in ySize until raw.size step 2) {
            raw[i] = 134.toByte()
            if (i + 1 < raw.size) raw[i + 1] = 125.toByte()
        }
        val r = (140f + env * 70f + sin(frameIdx * 0.2f) * 8f).toInt()
        val cx = width / 2
        val cy = height / 2
        for (deg in 0 until 360) {
            val rad = Math.toRadians(deg.toDouble())
            val x = (cx + r * cos(rad)).toInt().coerceIn(0, width - 2)
            val y = (cy + r * sin(rad)).toInt().coerceIn(0, height - 2)
            raw[y * width + x] = 121.toByte()
            raw[y * width + x + 1] = 121.toByte()
            val uvBase = ySize + (y / 2) * width + (x / 2) * 2
            if (uvBase + 1 < raw.size) {
                raw[uvBase] = 139.toByte()
                raw[uvBase + 1] = 202.toByte()
            }
        }
        drawCenteredTextOnNv12(raw, width, height, 148, 6, "CHUNE STUDIO", 121, 139, 202)
        if (hudTitle.isNotEmpty()) {
            drawCenteredTextOnNv12(raw, width, height, height - 252, 4, hudTitle, 235, 128, 128)
        }
        if (hudSubBadge.isNotEmpty()) {
            drawCenteredTextOnNv12(raw, width, height, height - 196, 3, hudSubBadge, 190, 139, 126)
        }
    }

    /**
     * Compact 5x7 uppercase studio bitmap font (5 columns x 7 rows packed into 35 bits, row-major MSB-first).
     * Pure Kotlin & zero allocations — testable directly on JVM unit tests!
     */
    internal fun glyph5x7(ch: Char): Long = when (ch.uppercaseChar()) {
        'A' -> 0b01110_10001_10001_11111_10001_10001_10001L
        'B' -> 0b11110_10001_10001_11110_10001_10001_11110L
        'C' -> 0b01110_10001_10000_10000_10000_10001_01110L
        'D' -> 0b11100_10010_10001_10001_10001_10010_11100L
        'E' -> 0b11111_10000_10000_11110_10000_10000_11111L
        'F' -> 0b11111_10000_10000_11110_10000_10000_10000L
        'G' -> 0b01110_10001_10000_10111_10001_10001_01110L
        'H' -> 0b10001_10001_10001_11111_10001_10001_10001L
        'I' -> 0b01110_00100_00100_00100_00100_00100_01110L
        'J' -> 0b00111_00010_00010_00010_10010_10010_01100L
        'K' -> 0b10001_10010_10100_11000_10100_10010_10001L
        'L' -> 0b10000_10000_10000_10000_10000_10000_11111L
        'M' -> 0b10001_11011_10101_10101_10001_10001_10001L
        'N' -> 0b10001_11001_10101_10011_10001_10001_10001L
        'O' -> 0b01110_10001_10001_10001_10001_10001_01110L
        'P' -> 0b11110_10001_10001_11110_10000_10000_10000L
        'Q' -> 0b01110_10001_10001_10001_10101_10010_01101L
        'R' -> 0b11110_10001_10001_11110_10100_10010_10001L
        'S' -> 0b01111_10000_10000_01110_00001_00001_11110L
        'T' -> 0b11111_00100_00100_00100_00100_00100_00100L
        'U' -> 0b10001_10001_10001_10001_10001_10001_01110L
        'V' -> 0b10001_10001_10001_10001_10001_01010_00100L
        'W' -> 0b10001_10001_10001_10101_10101_11011_10001L
        'X' -> 0b10001_10001_01010_00100_01010_10001_10001L
        'Y' -> 0b10001_10001_01010_00100_00100_00100_00100L
        'Z' -> 0b11111_00001_00010_00100_01000_10000_11111L
        '0' -> 0b01110_10001_10011_10101_11001_10001_01110L
        '1' -> 0b00100_01100_00100_00100_00100_00100_01110L
        '2' -> 0b01110_10001_00001_00110_01000_10000_11111L
        '3' -> 0b11110_00001_00001_01110_00001_00001_11110L
        '4' -> 0b00010_00110_01010_10010_11111_00010_00010L
        '5' -> 0b11111_10000_10000_11110_00001_00001_11110L
        '6' -> 0b01110_10000_10000_11110_10001_10001_01110L
        '7' -> 0b11111_00001_00010_00100_01000_01000_01000L
        '8' -> 0b01110_10001_10001_01110_10001_10001_01110L
        '9' -> 0b01110_10001_10001_01111_00001_00001_01110L
        '#' -> 0b01010_01010_11111_01010_11111_01010_01010L
        '&' -> 0b01100_10010_10100_01000_10101_10010_01101L
        '/' -> 0b00001_00010_00010_00100_01000_01000_10000L
        '-' -> 0b00000_00000_00000_11111_00000_00000_00000L
        '+' -> 0b00000_00100_00100_11111_00100_00100_00000L
        '.' -> 0b00000_00000_00000_00000_00000_01100_01100L
        else -> 0L
    }

    private fun drawCenteredTextOnImage(
        yBuf: ByteBuffer,
        uBuf: ByteBuffer,
        vBuf: ByteBuffer,
        yRowStride: Int,
        uvRowStride: Int,
        uvPixelStride: Int,
        width: Int,
        height: Int,
        topY: Int,
        scale: Int,
        text: String,
        luma: Int,
        cb: Int,
        cr: Int
    ) {
        if (text.isEmpty()) return
        val charAdvance = 6 * scale
        val totalW = text.length * charAdvance - scale
        val startX = ((width - totalW) / 2).coerceAtLeast(8)

        for (idx in text.indices) {
            val bits = glyph5x7(text[idx])
            if (bits == 0L) continue
            val gx0 = startX + idx * charAdvance
            for (row in 0 until 7) {
                for (col in 0 until 5) {
                    val shift = (6 - row) * 5 + (4 - col)
                    if (((bits ushr shift) and 1L) == 0L) continue
                    for (sy in 0 until scale) {
                        val py = topY + row * scale + sy
                        if (py !in 0 until height) continue
                        val rowOffset = py * yRowStride
                        for (sx in 0 until scale) {
                            val px = gx0 + col * scale + sx
                            if (px !in 0 until width) continue
                            yBuf.put(rowOffset + px, luma.toByte())
                            if ((sy and 1) == 0 && (sx and 1) == 0) {
                                val uvIdx = (py / 2) * uvRowStride + (px / 2) * uvPixelStride
                                if (uvIdx < uBuf.limit()) uBuf.put(uvIdx, cb.toByte())
                                if (uvIdx < vBuf.limit()) vBuf.put(uvIdx, cr.toByte())
                            }
                        }
                    }
                }
            }
        }
    }

    internal fun drawCenteredTextOnNv12(
        raw: ByteArray,
        width: Int,
        height: Int,
        topY: Int,
        scale: Int,
        text: String,
        luma: Int,
        cb: Int,
        cr: Int
    ) {
        if (text.isEmpty()) return
        val ySize = width * height
        val charAdvance = 6 * scale
        val totalW = text.length * charAdvance - scale
        val startX = ((width - totalW) / 2).coerceAtLeast(8)

        for (idx in text.indices) {
            val bits = glyph5x7(text[idx])
            if (bits == 0L) continue
            val gx0 = startX + idx * charAdvance
            for (row in 0 until 7) {
                for (col in 0 until 5) {
                    val shift = (6 - row) * 5 + (4 - col)
                    if (((bits ushr shift) and 1L) == 0L) continue
                    for (sy in 0 until scale) {
                        val py = topY + row * scale + sy
                        if (py !in 0 until height) continue
                        for (sx in 0 until scale) {
                            val px = gx0 + col * scale + sx
                            if (px !in 0 until width) continue
                            raw[py * width + px] = luma.toByte()
                            val uvBase = ySize + (py / 2) * width + (px / 2) * 2
                            if (uvBase + 1 < raw.size) {
                                raw[uvBase] = cb.toByte()
                                raw[uvBase + 1] = cr.toByte()
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Pure-Kotlin Standard MIDI File (SMF Format 0, 480 PPQ) encoder for Chune v4.0 Pro Mode.
     * Converts flat `[midiNote, velocity, startMs, durationMs, ...]` tuples extracted by C++17
     * `ChuneDspPipeline::extractVocalMidiNotes` into a DAW-ready `.mid` file with BPM Tempo Meta-Event!
     */
    fun buildStandardMidiBytes(
        flatNoteQuads: IntArray,
        bpm: Float = 120f,
        trackName: String = "Chune Vocal Melody"
    ): ByteArray {
        val safeBpm = bpm.coerceIn(40f, 240f)
        val ppq = 480
        val microsPerBeat = (60_000_000.0 / safeBpm.toDouble()).toInt().coerceIn(200_000, 1_500_000)

        data class RawMidiEvent(
            val tick: Int,
            val isNoteOn: Boolean,
            val note: Int,
            val velocity: Int
        )

        val midiEvents = ArrayList<RawMidiEvent>((flatNoteQuads.size / 2).coerceAtLeast(4))
        var idx = 0
        while (idx + 3 < flatNoteQuads.size) {
            val note = flatNoteQuads[idx].coerceIn(0, 127)
            val vel = flatNoteQuads[idx + 1].coerceIn(1, 127)
            val startMs = flatNoteQuads[idx + 2].coerceAtLeast(0)
            val durMs = flatNoteQuads[idx + 3].coerceAtLeast(30)

            val startTick = ((startMs.toDouble() * safeBpm.toDouble() * ppq.toDouble()) / 60_000.0).toInt()
            val durTicks = ((durMs.toDouble() * safeBpm.toDouble() * ppq.toDouble()) / 60_000.0).toInt().coerceAtLeast(24)
            midiEvents.add(RawMidiEvent(startTick, true, note, vel))
            midiEvents.add(RawMidiEvent(startTick + durTicks, false, note, 0))
            idx += 4
        }

        // Sort chronologically; on identical tick, emit Note-Off BEFORE Note-On so legato repeats retrigger cleanly!
        midiEvents.sortWith(compareBy<RawMidiEvent> { it.tick }.thenBy { it.isNoteOn })

        val trackOut = java.io.ByteArrayOutputStream(512 + midiEvents.size * 6)

        fun writeVarLen(value: Int) {
            var v = value.coerceAtLeast(0)
            var buffer = v and 0x7F
            while ((v ushr 7) > 0) {
                v = v ushr 7
                buffer = (buffer shl 8) or ((v and 0x7F) or 0x80)
            }
            while (true) {
                trackOut.write(buffer and 0xFF)
                if ((buffer and 0x80) != 0) {
                    buffer = buffer ushr 8
                } else {
                    break
                }
            }
        }

        // 1. Track Name Meta Event (Delta = 0, FF 03 len bytes)
        val nameBytes = trackName.take(48).toByteArray(Charsets.US_ASCII)
        writeVarLen(0)
        trackOut.write(0xFF)
        trackOut.write(0x03)
        writeVarLen(nameBytes.size)
        trackOut.write(nameBytes)

        // 2. Set Tempo Meta Event (Delta = 0, FF 51 03 tt tt tt)
        writeVarLen(0)
        trackOut.write(0xFF)
        trackOut.write(0x51)
        trackOut.write(0x03)
        trackOut.write((microsPerBeat ushr 16) and 0xFF)
        trackOut.write((microsPerBeat ushr 8) and 0xFF)
        trackOut.write(microsPerBeat and 0xFF)

        // 3. Channel 1 Note-On (0x90) / Note-Off (0x80) events
        var prevTick = 0
        for (ev in midiEvents) {
            val delta = (ev.tick - prevTick).coerceAtLeast(0)
            prevTick = ev.tick
            writeVarLen(delta)
            trackOut.write(if (ev.isNoteOn) 0x90 else 0x80)
            trackOut.write(ev.note and 0x7F)
            trackOut.write(ev.velocity and 0x7F)
        }

        // 4. End of Track Meta Event (Delta = 24, FF 2F 00)
        writeVarLen(24)
        trackOut.write(0xFF)
        trackOut.write(0x2F)
        trackOut.write(0x00)

        val trackBytes = trackOut.toByteArray()
        val smf = ByteBuffer.allocate(14 + 8 + trackBytes.size).order(ByteOrder.BIG_ENDIAN)
        // MThd header (Format 0, 1 track, 480 PPQ)
        smf.put("MThd".toByteArray(Charsets.US_ASCII))
        smf.putInt(6)
        smf.putShort(0.toShort())
        smf.putShort(1.toShort())
        smf.putShort(ppq.toShort())
        // MTrk header + payload
        smf.put("MTrk".toByteArray(Charsets.US_ASCII))
        smf.putInt(trackBytes.size)
        smf.put(trackBytes)
        return smf.array()
    }

    suspend fun exportVocalMidiFile(
        context: Context,
        titleBase: String,
        flatNoteQuads: IntArray,
        bpm: Float
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(flatNoteQuads.size >= 4) { "No pitched vocal melody notes detected in stem" }
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val cleanName = titleBase.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val outMid = File(exportsDir, "${cleanName}_VocalMelody.mid")
            val midiBytes = buildStandardMidiBytes(flatNoteQuads, bpm, cleanName.replace('_', ' '))
            outMid.writeBytes(midiBytes)
            outMid
        }
    }
}

