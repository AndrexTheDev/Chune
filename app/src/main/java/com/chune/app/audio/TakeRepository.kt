package com.chune.app.audio

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import androidx.core.content.FileProvider
import com.chune.app.model.RecordedTake
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * TakeRepository v2.0
 * Manages studio WAV takes, synchronized conditioned `.dry.wav` stems, and `.meta.json`
 * session metadata inside app-private `filesDir/takes`, supporting instant preview playback,
 * non-destructive post-take re-tuning, and multi-format export sharing (WAV, 24-bit Stem, M4A, MP4).
 */
class TakeRepository(private val context: Context) {

    private val takesDir: File = File(context.filesDir, "takes").apply { mkdirs() }
    private var previewPlayer: MediaPlayer? = null
    private var currentlyPlayingId: String? = null

    fun createNewTakeFile(): File {
        takesDir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(takesDir, "Chune_Take_$stamp.wav")
    }

    fun writeTakeMetadata(
        masterWavFile: File,
        presetOrdinal: Int,
        backingStartFrame: Double,
        rootKeyPitchClass: Int = 0,
        scaleOrdinal: Int = 2,
        customNoteMask: Int = 0,
        customPresetLabel: String? = null,
        retuneSpeedMs: Float = -1f,
        reverbMix: Float = -1f,
        harmonyMix: Float = -1f,
        formantSemitones: Float = -99f
    ) {
        runCatching {
            val metaFile = File(masterWavFile.parentFile, "${masterWavFile.nameWithoutExtension}.meta.json")
            val json = JSONObject().apply {
                put("presetOrdinal", presetOrdinal)
                put("backingStartFrame", backingStartFrame)
                put("rootKeyPitchClass", ((rootKeyPitchClass % 12) + 12) % 12)
                put("scaleOrdinal", scaleOrdinal)
                put("customNoteMask", customNoteMask and 0x0FFF)
                if (!customPresetLabel.isNullOrBlank()) {
                    put("customPresetLabel", customPresetLabel)
                }
                if (retuneSpeedMs >= 0f) put("retuneSpeedMs", retuneSpeedMs.toDouble())
                if (reverbMix >= 0f) put("reverbMix", reverbMix.toDouble())
                if (harmonyMix >= 0f) put("harmonyMix", harmonyMix.toDouble())
                if (formantSemitones > -50f) put("formantSemitones", formantSemitones.toDouble())
            }
            metaFile.writeText(json.toString())
        }
    }

    fun listTakes(): List<RecordedTake> {
        val files = takesDir.listFiles { f ->
            f.isFile &&
                f.extension.equals("wav", ignoreCase = true) &&
                !f.name.endsWith(".dry.wav", ignoreCase = true)
        } ?: return emptyList()

        return files
            .filter { it.length() > 44L }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val dryCandidate = File(file.parentFile, "${file.nameWithoutExtension}.dry.wav")
                val metaFile = File(file.parentFile, "${file.nameWithoutExtension}.meta.json")
                var presetOrd = 1
                var startFrame = 0.0
                var rootKeyPc = 0
                var scaleOrd = 2
                var noteMask = 0
                var customLabel: String? = null
                var retuneMs = -1f
                var revMix = -1f
                var harmMix = -1f
                var formantSt = -99f
                if (metaFile.exists()) {
                    runCatching {
                        val j = JSONObject(metaFile.readText())
                        presetOrd = j.optInt("presetOrdinal", 1)
                        startFrame = j.optDouble("backingStartFrame", 0.0)
                        rootKeyPc = j.optInt("rootKeyPitchClass", 0)
                        scaleOrd = j.optInt("scaleOrdinal", 2)
                        noteMask = j.optInt("customNoteMask", 0) and 0x0FFF
                        customLabel = j.optString("customPresetLabel", "").takeIf { it.isNotBlank() }
                        retuneMs = j.optDouble("retuneSpeedMs", -1.0).toFloat()
                        revMix = j.optDouble("reverbMix", -1.0).toFloat()
                        harmMix = j.optDouble("harmonyMix", -1.0).toFloat()
                        formantSt = j.optDouble("formantSemitones", -99.0).toFloat()
                    }
                }

                RecordedTake(
                    id = file.name,
                    title = file.nameWithoutExtension.replace('_', ' '),
                    filePath = file.absolutePath,
                    dryStemPath = if (dryCandidate.exists() && dryCandidate.length() > 44L) {
                        dryCandidate.absolutePath
                    } else {
                        null
                    },
                    backingStartFrame = startFrame,
                    presetOrdinal = presetOrd,
                    customPresetLabel = customLabel,
                    retuneSpeedMs = retuneMs,
                    reverbMix = revMix,
                    harmonyMix = harmMix,
                    formantSemitones = formantSt,
                    rootKeyPitchClass = rootKeyPc,
                    scaleOrdinal = scaleOrd,
                    customNoteMask = noteMask,
                    durationSec = readWavDurationSeconds(file),
                    createdAtEpochMs = file.lastModified(),
                    sizeBytes = file.length()
                )
            }
    }

    fun renameTake(take: RecordedTake, newTitleRaw: String): String? {
        val cleanBase = newTitleRaw
            .trim()
            .replace(Regex("[^a-zA-Z0-9 _-]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(36)
        if (cleanBase.isEmpty()) return null

        if (currentlyPlayingId == take.id) {
            stopPreview()
        }
        val oldMaster = File(take.filePath)
        val parent = oldMaster.parentFile ?: return null
        val newMaster = File(parent, "$cleanBase.wav")
        if (newMaster.absolutePath == oldMaster.absolutePath) return newMaster.name
        if (newMaster.exists()) return null

        val oldDry = File(parent, "${oldMaster.nameWithoutExtension}.dry.wav")
        val oldMeta = File(parent, "${oldMaster.nameWithoutExtension}.meta.json")

        if (!oldMaster.renameTo(newMaster)) return null
        if (oldDry.exists()) {
            runCatching { oldDry.renameTo(File(parent, "$cleanBase.dry.wav")) }
        }
        if (oldMeta.exists()) {
            runCatching { oldMeta.renameTo(File(parent, "$cleanBase.meta.json")) }
        }
        return newMaster.name
    }

    fun duplicateTake(take: RecordedTake): String? {
        return runCatching {
            val srcMaster = File(take.filePath)
            if (!srcMaster.exists() || srcMaster.length() <= 44L) return null
            val parent = srcMaster.parentFile ?: return null
            val baseRoot = srcMaster.nameWithoutExtension
                .replace(Regex("_Copy\\d+$"), "")
                .take(28)

            var copyIdx = 2
            var dstMaster = File(parent, "${baseRoot}_Copy$copyIdx.wav")
            while (dstMaster.exists() && copyIdx < 99) {
                copyIdx++
                dstMaster = File(parent, "${baseRoot}_Copy$copyIdx.wav")
            }
            if (dstMaster.exists()) return null

            val dstBase = dstMaster.nameWithoutExtension
            srcMaster.copyTo(dstMaster, overwrite = false)

            val srcDry = File(parent, "${srcMaster.nameWithoutExtension}.dry.wav")
            if (srcDry.exists()) {
                srcDry.copyTo(File(parent, "$dstBase.dry.wav"), overwrite = true)
            }
            val srcMeta = File(parent, "${srcMaster.nameWithoutExtension}.meta.json")
            if (srcMeta.exists()) {
                srcMeta.copyTo(File(parent, "$dstBase.meta.json"), overwrite = true)
            }
            dstMaster.setLastModified(System.currentTimeMillis())
            dstMaster.name
        }.getOrNull()
    }

    fun pruneTempCacheDirs() {
        runCatching {
            val cutoffMs = System.currentTimeMillis() - 6L * 3600_000L
            listOf("exports", "overdubs").forEach { dirName ->
                val dir = File(context.cacheDir, dirName)
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.lastModified() < cutoffMs) {
                        runCatching { f.delete() }
                    }
                }
            }
        }
    }

    fun deleteTake(take: RecordedTake) {
        if (currentlyPlayingId == take.id) {
            stopPreview()
        }
        val master = File(take.filePath)
        runCatching { master.delete() }
        runCatching { File(master.parentFile, "${master.nameWithoutExtension}.dry.wav").delete() }
        runCatching { File(master.parentFile, "${master.nameWithoutExtension}.meta.json").delete() }
    }

    fun togglePreview(take: RecordedTake, onFinished: () -> Unit): String? {
        if (currentlyPlayingId == take.id) {
            stopPreview()
            return null
        }
        stopPreview()

        return runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(take.filePath)
                setOnCompletionListener {
                    currentlyPlayingId = null
                    onFinished()
                }
                prepare()
                start()
            }
            previewPlayer = mp
            currentlyPlayingId = take.id
            take.id
        }.getOrNull()
    }

    fun stopPreview() {
        runCatching {
            previewPlayer?.stop()
            previewPlayer?.release()
        }
        previewPlayer = null
        currentlyPlayingId = null
    }

    fun shareExportedFile(file: File, mimeType: String, subject: String) {
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Export Chune Studio Take").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun readWavDurationSeconds(file: File): Float {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 44L) return 0f
                val riff = ByteArray(12)
                raf.readFully(riff)
                var byteRate = 0
                var dataBytes = (file.length() - 44L).coerceAtLeast(0L)
                val chunkHdr = ByteArray(8)
                while (raf.filePointer + 8L <= raf.length()) {
                    raf.readFully(chunkHdr)
                    val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                    val size = ByteBuffer.wrap(chunkHdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    if (id == "fmt " && size >= 16L) {
                        val fmt = ByteArray(16)
                        raf.readFully(fmt)
                        byteRate = ByteBuffer.wrap(fmt, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                        val rem = size - 16L + (size and 1L)
                        if (rem > 0L) raf.seek(raf.filePointer + rem)
                    } else if (id == "data") {
                        dataBytes = size.coerceAtMost(raf.length() - raf.filePointer)
                        break
                    } else {
                        raf.seek(raf.filePointer + size + (size and 1L))
                    }
                }
                if (byteRate > 0) dataBytes.toFloat() / byteRate.toFloat() else 0f
            }
        }.getOrDefault(0f)
    }
}
