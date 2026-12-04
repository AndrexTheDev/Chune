package com.chune.app.audio

import com.chune.app.model.EditorClip
import com.chune.app.model.VocalEditorProject
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Builds a disposable PCM16 preview from non-destructive vocal clips; source audio is read-only. */
data class EditorBackingPcm(
    val samples: FloatArray,
    val channels: Int,
    val sampleRateHz: Int
) {
    val frameCount: Int get() = samples.size / channels
}

object VocalEditorPreviewRenderer {
    private const val OUTPUT_CHANNELS = 2
    private const val OUTPUT_BITS = 16
    private const val BLOCK_FRAMES = 2_048
    private const val MAX_PREVIEW_SECONDS = 600L

    fun render(project: VocalEditorProject, output: File): Result<File> =
        renderInternal(project, output, OUTPUT_BITS, null)

    /** Render the edited vocal to full-resolution PCM24 WAV for project export. */
    fun render24Bit(project: VocalEditorProject, output: File): Result<File> =
        renderInternal(project, output, 24, null)

    /** Render a two-track 24-bit mixdown from pre-decoded backing PCM; DSP effects are not applied. */
    fun render24BitMix(project: VocalEditorProject, backing: EditorBackingPcm, output: File): Result<File> =
        renderInternal(project, output, 24, backing)

    private fun renderInternal(
        project: VocalEditorProject,
        output: File,
        outputBits: Int,
        backing: EditorBackingPcm?
    ): Result<File> = runCatching {
        require(project.sampleRateHz in 8_000..192_000)
        val outputFrames = project.durationFrames.coerceAtLeast(1L)
        require(outputFrames <= project.sampleRateHz.toLong() * MAX_PREVIEW_SECONDS) {
            "Preview is longer than ten minutes"
        }
        if (backing != null) {
            require(backing.channels in 1..2 && backing.sampleRateHz in 8_000..192_000)
            require(backing.samples.isNotEmpty() && backing.samples.size % backing.channels == 0)
            project.instrumentalClips.forEach { clip ->
                require(clip.sourceSampleRateHz == backing.sampleRateHz) {
                    "Instrumental clip sample rate does not match decoded backing PCM"
                }
                require(clip.sourceEndFrame <= backing.frameCount.toLong()) {
                    "Instrumental clip extends past decoded backing PCM"
                }
            }
        }
        val vocalFile = File(project.vocalSourcePath)
        require(vocalFile.isFile) { "Vocal source file is missing" }
        output.parentFile?.mkdirs()
        require(output.parentFile?.isDirectory == true) { "Could not create preview folder" }

        RandomAccessFile(vocalFile, "r").use { source ->
            val wav = readPcm16WavInfo(source)
            require(wav.sampleRateHz in 8_000..192_000)
            project.vocalClips.forEach { clip ->
                require(clip.sourceSampleRateHz == wav.sampleRateHz) {
                    "Vocal clip sample rate does not match its source WAV"
                }
                require(clip.sourceEndFrame <= wav.frameCount) { "Vocal clip extends past the source WAV" }
            }
            require(outputBits == 16 || outputBits == 24)
            val bytesPerSample = outputBits / 8
            val bytesPerOutputFrame = OUTPUT_CHANNELS * bytesPerSample
            val outputDataBytes = outputFrames * bytesPerOutputFrame
            require(outputDataBytes <= 0xFFFF_FFFFL - 36L) { "Preview WAV is too large" }

            RandomAccessFile(output, "rw").use { target ->
                target.setLength(0L)
                writePcmStereoHeader(target, project.sampleRateHz, outputFrames.toInt(), outputBits)
                var blockStart = 0L
                while (blockStart < outputFrames) {
                    val count = minOf(BLOCK_FRAMES.toLong(), outputFrames - blockStart).toInt()
                    val left = FloatArray(count)
                    val right = FloatArray(count)
                    val blockEnd = blockStart + count

                    project.vocalClips.filterNot { it.muted }.forEach { clip ->
                        val clipStart = clip.timelineStartFrame
                        val clipEnd = clip.timelineEndFrame(project.sampleRateHz)
                        val overlapStart = maxOf(blockStart, clipStart)
                        val overlapEnd = minOf(blockEnd, clipEnd)
                        if (overlapStart < overlapEnd) {
                            mixClipBlock(source, wav, clip, project.sampleRateHz,
                                overlapStart, overlapEnd, blockStart, left, right)
                        }
                    }
                    if (backing != null) {
                        project.instrumentalClips.filterNot { it.muted }.forEach { clip ->
                            val clipStart = clip.timelineStartFrame
                            val clipEnd = clip.timelineEndFrame(project.sampleRateHz)
                            val overlapStart = maxOf(blockStart, clipStart)
                            val overlapEnd = minOf(blockEnd, clipEnd)
                            if (overlapStart < overlapEnd) {
                                mixBackingBlock(backing, clip, project.sampleRateHz,
                                    overlapStart, overlapEnd, blockStart, left, right)
                            }
                        }
                    }

                    val bytes = ByteArray(count * bytesPerOutputFrame)
                    for (i in 0 until count) {
                        val l = quantizeSignedPcm(left[i], outputBits)
                        val r = quantizeSignedPcm(right[i], outputBits)
                        val offset = i * bytesPerOutputFrame
                        repeat(bytesPerSample) { byte ->
                            bytes[offset + byte] = (l shr (byte * 8)).toByte()
                            bytes[offset + bytesPerSample + byte] = (r shr (byte * 8)).toByte()
                        }
                    }
                    target.write(bytes)
                    blockStart = blockEnd
                }
            }
        }
        output
    }.onFailure { runCatching { output.delete() } }

    private fun mixBackingBlock(
        backing: EditorBackingPcm,
        clip: EditorClip,
        projectRateHz: Int,
        overlapStart: Long,
        overlapEnd: Long,
        blockStart: Long,
        left: FloatArray,
        right: FloatArray
    ) {
        fun sample(frame: Long, channel: Int): Float {
            val safeFrame = frame.coerceIn(0L, backing.frameCount.toLong() - 1L).toInt()
            val sourceChannel = if (backing.channels == 1) 0 else channel
            return backing.samples[safeFrame * backing.channels + sourceChannel]
        }
        val clipEnd = clip.timelineEndFrame(projectRateHz)
        for (timelineFrame in overlapStart until overlapEnd) {
            val position = clip.sourceStartFrame + (timelineFrame - clip.timelineStartFrame).toDouble() *
                clip.sourceSampleRateHz / projectRateHz
            val lower = floor(position).toLong()
            val fraction = (position - lower).toFloat()
            val l = sample(lower, 0) * (1f - fraction) + sample(lower + 1L, 0) * fraction
            val r = if (backing.channels == 1) l else {
                sample(lower, 1) * (1f - fraction) + sample(lower + 1L, 1) * fraction
            }
            val clipFrame = timelineFrame - clip.timelineStartFrame
            val remainingFrames = clipEnd - timelineFrame
            val fadeIn = clip.fadeInFrames.takeIf { it > 0L }
                ?.let { if (it == 1L) 0f else (clipFrame.toFloat() / (it - 1L)).coerceIn(0f, 1f) } ?: 1f
            val fadeOut = clip.fadeOutFrames.takeIf { it > 0L }
                ?.let { if (it == 1L) 0f else ((remainingFrames - 1L).toFloat() / (it - 1L)).coerceIn(0f, 1f) } ?: 1f
            val envelope = minOf(fadeIn, fadeOut) * clip.gain
            val index = (timelineFrame - blockStart).toInt()
            left[index] += l * envelope
            right[index] += r * envelope
        }
    }

    private fun mixClipBlock(
        source: RandomAccessFile,
        wav: WavInfo,
        clip: EditorClip,
        projectRateHz: Int,
        overlapStart: Long,
        overlapEnd: Long,
        blockStart: Long,
        left: FloatArray,
        right: FloatArray
    ) {
        val firstPosition = sourcePosition(clip, overlapStart, projectRateHz)
        val lastPosition = sourcePosition(clip, overlapEnd - 1L, projectRateHz)
        val firstSourceFrame = floor(firstPosition).toLong().coerceIn(clip.sourceStartFrame, clip.sourceEndFrame - 1L)
        val lastSourceFrame = (ceil(lastPosition).toLong() + 1L)
            .coerceIn(firstSourceFrame + 1L, clip.sourceEndFrame)
        val framesToRead = (lastSourceFrame - firstSourceFrame).toInt()
        val pcm = ByteArray(framesToRead * wav.bytesPerFrame)
        source.seek(wav.dataOffset + firstSourceFrame * wav.bytesPerFrame)
        source.readFully(pcm)

        fun sample(frame: Long, channel: Int): Float {
            val safeFrame = frame.coerceIn(firstSourceFrame, lastSourceFrame - 1L)
            val sourceChannel = if (wav.channels == 1) 0 else channel
            val offset = ((safeFrame - firstSourceFrame) * wav.bytesPerFrame + sourceChannel * 2).toInt()
            val raw = (pcm[offset].toInt() and 0xFF) or (pcm[offset + 1].toInt() shl 8)
            return raw.toShort() / 32768f
        }

        for (timelineFrame in overlapStart until overlapEnd) {
            val position = sourcePosition(clip, timelineFrame, projectRateHz)
            val lower = floor(position).toLong()
            val fraction = (position - lower).toFloat()
            val l = sample(lower, 0) * (1f - fraction) + sample(lower + 1L, 0) * fraction
            val r = if (wav.channels == 1) l else {
                sample(lower, 1) * (1f - fraction) + sample(lower + 1L, 1) * fraction
            }
            val index = (timelineFrame - blockStart).toInt()
            val clipFrame = timelineFrame - clip.timelineStartFrame
            val remainingFrames = clip.timelineEndFrame(projectRateHz) - timelineFrame
            val fadeIn = clip.fadeInFrames.takeIf { it > 0L }
                ?.let { if (it == 1L) 0f else (clipFrame.toFloat() / (it - 1L)).coerceIn(0f, 1f) } ?: 1f
            val fadeOut = clip.fadeOutFrames.takeIf { it > 0L }
                ?.let { if (it == 1L) 0f else ((remainingFrames - 1L).toFloat() / (it - 1L)).coerceIn(0f, 1f) } ?: 1f
            val envelope = minOf(fadeIn, fadeOut)
            left[index] += l * clip.gain * envelope
            right[index] += r * clip.gain * envelope
        }
    }

    private fun sourcePosition(clip: EditorClip, timelineFrame: Long, projectRateHz: Int): Double =
        clip.sourceStartFrame + (timelineFrame - clip.timelineStartFrame).toDouble() *
            clip.sourceSampleRateHz / projectRateHz

    private data class WavInfo(
        val channels: Int,
        val sampleRateHz: Int,
        val bytesPerFrame: Int,
        val dataOffset: Long,
        val frameCount: Long
    )

    private fun readPcm16WavInfo(file: RandomAccessFile): WavInfo {
        require(file.length() >= 44L)
        val header = ByteArray(12)
        file.seek(0L)
        file.readFully(header)
        require(String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WAVE") { "Vocal source is not a RIFF WAV" }
        var channels = 0
        var sampleRate = 0
        var bits = 0
        var encoding = 0
        var dataOffset = -1L
        var dataBytes = 0L
        val chunk = ByteArray(8)
        while (file.filePointer + 8L <= file.length()) {
            file.readFully(chunk)
            val id = String(chunk, 0, 4, Charsets.US_ASCII)
            val size = uint32le(chunk, 4)
            val payload = file.filePointer
            require(size <= file.length() - payload) { "Malformed WAV chunk" }
            if (id == "fmt ") {
                require(size >= 16L)
                val fmt = ByteArray(16)
                file.readFully(fmt)
                encoding = uint16le(fmt, 0)
                channels = uint16le(fmt, 2)
                sampleRate = uint32le(fmt, 4).toInt()
                bits = uint16le(fmt, 14)
            } else if (id == "data") {
                dataOffset = payload
                dataBytes = size
                break
            }
            file.seek(payload + size + (size and 1L))
        }
        require(encoding == 1 && bits == 16 && channels in 1..2 && sampleRate in 8_000..192_000) {
            "Preview requires mono or stereo 16-bit PCM WAV"
        }
        val bytesPerFrame = channels * 2
        val frameCount = dataBytes / bytesPerFrame
        require(dataOffset >= 0L && frameCount > 0L)
        return WavInfo(channels, sampleRate, bytesPerFrame, dataOffset, frameCount)
    }

    private fun quantizeSignedPcm(sample: Float, bits: Int): Int {
        require(bits == 16 || bits == 24)
        val clamped = sample.coerceIn(-1f, 1f).toDouble()
        val scale = if (clamped < 0.0) 1 shl (bits - 1) else (1 shl (bits - 1)) - 1
        return (clamped * scale).roundToInt()
    }

    private fun writePcmStereoHeader(file: RandomAccessFile, sampleRateHz: Int, frames: Int, bits: Int) {
        val bytesPerSample = bits / 8
        val dataSize = frames.toLong() * OUTPUT_CHANNELS * bytesPerSample
        file.writeBytes("RIFF")
        writeIntLE(file, (dataSize + 36L).toInt())
        file.writeBytes("WAVEfmt ")
        writeIntLE(file, 16)
        writeShortLE(file, 1)
        writeShortLE(file, OUTPUT_CHANNELS)
        writeIntLE(file, sampleRateHz)
        writeIntLE(file, sampleRateHz * OUTPUT_CHANNELS * bytesPerSample)
        writeShortLE(file, OUTPUT_CHANNELS * bytesPerSample)
        writeShortLE(file, bits)
        file.writeBytes("data")
        writeIntLE(file, dataSize.toInt())
    }

    private fun writeIntLE(file: RandomAccessFile, value: Int) {
        repeat(4) { shift -> file.write((value ushr (shift * 8)) and 0xFF) }
    }

    private fun writeShortLE(file: RandomAccessFile, value: Int) {
        file.write(value and 0xFF)
        file.write((value ushr 8) and 0xFF)
    }

    private fun uint16le(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun uint32le(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)
}
