package com.chune.app.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/** Reads compact min/max envelopes from PCM WAVs without loading the complete take into memory. */
object WavPeakReader {
    fun read(path: String, buckets: Int = 900): List<Float> = runCatching {
        RandomAccessFile(File(path), "r").use { raf ->
            require(raf.length() >= 44L && buckets > 0)
            raf.seek(12L)
            var channels = 0
            var bits = 0
            var encoding = 1
            var dataStart = -1L
            var dataBytes = 0L
            val header = ByteArray(8)
            while (raf.filePointer + 8L <= raf.length()) {
                raf.readFully(header)
                val id = String(header, 0, 4, Charsets.US_ASCII)
                val size = ByteBuffer.wrap(header, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val payload = raf.filePointer
                if (id == "fmt " && size >= 16L) {
                    val fmt = ByteArray(16)
                    raf.readFully(fmt)
                    val b = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                    encoding = b.short.toInt() and 0xFFFF
                    channels = b.short.toInt() and 0xFFFF
                    bits = b.getInt(12).toInt()
                } else if (id == "data") {
                    dataStart = payload
                    dataBytes = size.coerceAtMost(raf.length() - payload)
                    break
                }
                raf.seek(payload + size + (size and 1L))
            }
            require(dataStart >= 0L && channels in 1..8 && bits in setOf(8, 16, 24, 32))
            val frameBytes = channels * bits / 8
            val frames = (dataBytes / frameBytes).toInt()
            require(frames > 0)
            val result = ArrayList<Float>(buckets)
            val bytesPerSample = bits / 8
            for (bucket in 0 until buckets) {
                val start = (bucket.toLong() * frames / buckets).toInt()
                val end = max(start + 1, ((bucket + 1L) * frames / buckets).toInt()).coerceAtMost(frames)
                var peak = 0f
                raf.seek(dataStart + start.toLong() * frameBytes)
                val sample = ByteArray(bytesPerSample)
                for (frame in start until end) {
                    repeat(channels) {
                        raf.readFully(sample)
                        val value = when {
                            encoding == 3 && bits == 32 -> abs(ByteBuffer.wrap(sample).order(ByteOrder.LITTLE_ENDIAN).float)
                            bits == 8 -> abs(((sample[0].toInt() and 0xFF) - 128) / 128f)
                            bits == 16 -> abs(ByteBuffer.wrap(sample).order(ByteOrder.LITTLE_ENDIAN).short / 32768f)
                            bits == 24 -> {
                                var raw = (sample[0].toInt() and 0xFF) or
                                    ((sample[1].toInt() and 0xFF) shl 8) or ((sample[2].toInt() and 0xFF) shl 16)
                                if (raw and 0x800000 != 0) raw = raw or -0x1000000
                                abs(raw / 8388608f)
                            }
                            else -> abs(ByteBuffer.wrap(sample).order(ByteOrder.LITTLE_ENDIAN).int / 2147483648f)
                        }
                        if (value.isFinite()) peak = max(peak, value.coerceAtMost(1f))
                    }
                }
                result += peak
            }
            result
        }
    }.getOrDefault(emptyList())
}
