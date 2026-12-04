package com.chune.app.audio

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import androidx.core.content.FileProvider
import com.chune.app.model.RecordedTake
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
        humanize: Float = -1f,
        flexTune: Float = -1f,
        noteStabilizerMs: Float = -1f,
        noteTransitionMs: Float = -1f,
        vibratoDepthCents: Float = -1f,
        transposeSemitones: Float = 0f,
        reverbMix: Float = -1f,
        harmonyMix: Float = -1f,
        harmonyVoicingMode: Int = 0,
        subOctaveMix: Float = -1f,
        doublerMix: Float = -1f,
        delayMix: Float = -1f,
        delaySubdivision: Int = 0,
        formantSemitones: Float = -99f,
        backingPitchSemitones: Float = 0f,
        beatDuckingAmount: Float = 0f,
        tubeDrive: Float = 0f,
        breathControlStrength: Float = 0.45f,
        stereoWidth: Float = 1f,
        offlineCleanDenoise: Boolean = false
    ) {
        runCatching {
            val metaFile = File(masterWavFile.parentFile, "${masterWavFile.nameWithoutExtension}.meta.json")
            metaFile.writeText(
                TakeMetadataCodec.encodeJson(
                    TakeMetadataSnapshot(
                        presetOrdinal = presetOrdinal,
                        backingStartFrame = backingStartFrame,
                        rootKeyPitchClass = ((rootKeyPitchClass % 12) + 12) % 12,
                        scaleOrdinal = scaleOrdinal,
                        customNoteMask = customNoteMask and 0x0FFF,
                        customPresetLabel = customPresetLabel?.takeIf { it.isNotBlank() },
                        retuneSpeedMs = retuneSpeedMs,
                        humanize = humanize,
                        flexTune = flexTune,
                        noteStabilizerMs = noteStabilizerMs,
                        noteTransitionMs = noteTransitionMs,
                        vibratoDepthCents = vibratoDepthCents,
                        transposeSemitones = transposeSemitones,
                        reverbMix = reverbMix,
                        harmonyMix = harmonyMix,
                        harmonyVoicingMode = harmonyVoicingMode.coerceIn(0, 3),
                        subOctaveMix = subOctaveMix,
                        doublerMix = doublerMix,
                        delayMix = delayMix,
                        delaySubdivision = delaySubdivision.coerceIn(0, 4),
                        formantSemitones = formantSemitones,
                        backingPitchSemitones = backingPitchSemitones.coerceIn(-6f, 6f),
                        beatDuckingAmount = beatDuckingAmount.coerceIn(0f, 1f),
                        tubeDrive = tubeDrive.coerceIn(0f, 1f),
                        breathControlStrength = breathControlStrength.coerceIn(0f, 1f),
                        stereoWidth = stereoWidth.coerceIn(0f, 1.5f),
                        offlineCleanDenoise = offlineCleanDenoise
                    )
                )
            )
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
                val meta = if (metaFile.exists()) {
                    runCatching { TakeMetadataCodec.decodeJson(metaFile.readText()) }.getOrNull()
                } else {
                    null
                } ?: TakeMetadataSnapshot()

                RecordedTake(
                    id = file.name,
                    title = file.nameWithoutExtension.replace('_', ' '),
                    filePath = file.absolutePath,
                    dryStemPath = if (dryCandidate.exists() && dryCandidate.length() > 44L) {
                        dryCandidate.absolutePath
                    } else {
                        null
                    },
                    backingStartFrame = meta.backingStartFrame,
                    presetOrdinal = meta.presetOrdinal,
                    customPresetLabel = meta.customPresetLabel,
                    retuneSpeedMs = meta.retuneSpeedMs,
                    humanize = meta.humanize,
                    flexTune = meta.flexTune,
                    noteStabilizerMs = meta.noteStabilizerMs,
                    noteTransitionMs = meta.noteTransitionMs,
                    vibratoDepthCents = meta.vibratoDepthCents,
                    transposeSemitones = meta.transposeSemitones,
                    reverbMix = meta.reverbMix,
                    harmonyMix = meta.harmonyMix,
                    harmonyVoicingMode = meta.harmonyVoicingMode,
                    subOctaveMix = meta.subOctaveMix,
                    doublerMix = meta.doublerMix,
                    delayMix = meta.delayMix,
                    delaySubdivision = meta.delaySubdivision,
                    formantSemitones = meta.formantSemitones,
                    backingPitchSemitones = meta.backingPitchSemitones,
                    beatDuckingAmount = meta.beatDuckingAmount,
                    tubeDrive = meta.tubeDrive,
                    breathControlStrength = meta.breathControlStrength,
                    stereoWidth = meta.stereoWidth,
                    rootKeyPitchClass = meta.rootKeyPitchClass,
                    scaleOrdinal = meta.scaleOrdinal,
                    customNoteMask = meta.customNoteMask,
                    offlineCleanDenoise = meta.offlineCleanDenoise,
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
        if (currentlyPlayingId == take.id || currentlyPlayingId == "${take.id}::dry") {
            stopPreview()
        }
        val master = File(take.filePath)
        runCatching { master.delete() }
        runCatching { File(master.parentFile, "${master.nameWithoutExtension}.dry.wav").delete() }
        runCatching { File(master.parentFile, "${master.nameWithoutExtension}.meta.json").delete() }
    }

    fun togglePreview(take: RecordedTake, playDryStem: Boolean = false, onFinished: () -> Unit): String? {
        val targetPath = if (playDryStem) {
            take.dryStemPath?.takeIf { File(it).exists() } ?: return null
        } else {
            take.filePath
        }
        val slotKey = if (playDryStem) "${take.id}::dry" else take.id
        if (currentlyPlayingId == slotKey) {
            stopPreview()
            return null
        }
        stopPreview()

        return runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(targetPath)
                setOnCompletionListener {
                    currentlyPlayingId = null
                    onFinished()
                }
                prepare()
                start()
            }
            previewPlayer = mp
            currentlyPlayingId = slotKey
            slotKey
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

    fun readWavSampleRate(filePath: String): Int {
        return runCatching {
            RandomAccessFile(File(filePath), "r").use { raf ->
                if (raf.length() < 44L) return 48_000
                raf.seek(12L)
                val chunkHdr = ByteArray(8)
                while (raf.filePointer + 8L <= raf.length()) {
                    raf.readFully(chunkHdr)
                    val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                    val size = ByteBuffer.wrap(chunkHdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    if (id == "fmt " && size >= 16L) {
                        raf.seek(raf.filePointer + 4L)
                        val sampleRate = ByteArray(4)
                        raf.readFully(sampleRate)
                        return ByteBuffer.wrap(sampleRate).order(ByteOrder.LITTLE_ENDIAN).int
                            .takeIf { it in 8_000..192_000 } ?: 48_000
                    }
                    raf.seek(raf.filePointer + size + (size and 1L))
                }
                48_000
            }
        }.getOrDefault(48_000)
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

data class TakeMetadataSnapshot(
    val presetOrdinal: Int = 1,
    val backingStartFrame: Double = 0.0,
    val rootKeyPitchClass: Int = 0,
    val scaleOrdinal: Int = 2,
    val customNoteMask: Int = 0,
    val customPresetLabel: String? = null,
    val retuneSpeedMs: Float = -1f,
    val humanize: Float = -1f,
    val flexTune: Float = -1f,
    val noteStabilizerMs: Float = -1f,
    val noteTransitionMs: Float = -1f,
    val vibratoDepthCents: Float = -1f,
    val transposeSemitones: Float = 0f,
    val reverbMix: Float = -1f,
    val harmonyMix: Float = -1f,
    val harmonyVoicingMode: Int = 0,
    val subOctaveMix: Float = -1f,
    val doublerMix: Float = -1f,
    val delayMix: Float = -1f,
    val delaySubdivision: Int = 0,
    val formantSemitones: Float = -99f,
    val backingPitchSemitones: Float = 0f,
    val beatDuckingAmount: Float = 0f,
    val tubeDrive: Float = 0f,
    val breathControlStrength: Float = 0.45f,
    val stereoWidth: Float = 1f,
    val offlineCleanDenoise: Boolean = false
)

/**
 * Pure-Kotlin JSON serializer/parser for `.meta.json` sidecar files (v3.0).
 * Avoids `org.json.JSONObject` Android stub pitfalls in JVM unit tests while remaining
 * 100% backward-compatible with `.meta.json` files written by Chune v2.0 – v2.9!
 */
object TakeMetadataCodec {

    private val numberFieldRegex = Regex(""""([a-zA-Z0-9_]+)"\s*:\s*(-?[0-9]+(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)""")
    private val stringFieldRegex = Regex(""""([a-zA-Z0-9_]+)"\s*:\s*"((?:\\.|[^"\\])*)"""")
    private val booleanFieldRegex = Regex(""""([a-zA-Z0-9_]+)"\s*:\s*(true|false)""")

    fun encodeJson(meta: TakeMetadataSnapshot): String {
        val entries = mutableListOf<String>()
        entries.add(""""presetOrdinal":${meta.presetOrdinal}""")
        entries.add(String.format(Locale.US, """"backingStartFrame":%.4f""", meta.backingStartFrame))
        entries.add(""""rootKeyPitchClass":${((meta.rootKeyPitchClass % 12) + 12) % 12}""")
        entries.add(""""scaleOrdinal":${meta.scaleOrdinal}""")
        entries.add(""""customNoteMask":${meta.customNoteMask and 0x0FFF}""")
        if (!meta.customPresetLabel.isNullOrBlank()) {
            entries.add(""""customPresetLabel":"${escapeJsonString(meta.customPresetLabel)}"""")
        }
        if (meta.retuneSpeedMs >= 0f) {
            entries.add(String.format(Locale.US, """"retuneSpeedMs":%.4f""", meta.retuneSpeedMs))
        }
        if (meta.humanize >= 0f) {
            entries.add(String.format(Locale.US, """"humanize":%.4f""", meta.humanize))
        }
        if (meta.flexTune >= 0f) {
            entries.add(String.format(Locale.US, """"flexTune":%.4f""", meta.flexTune))
        }
        if (meta.noteStabilizerMs >= 0f) {
            entries.add(String.format(Locale.US, """"noteStabilizerMs":%.4f""", meta.noteStabilizerMs))
        }
        if (meta.noteTransitionMs >= 0f) {
            entries.add(String.format(Locale.US, """"noteTransitionMs":%.4f""", meta.noteTransitionMs))
        }
        if (meta.vibratoDepthCents >= 0f) {
            entries.add(String.format(Locale.US, """"vibratoDepthCents":%.4f""", meta.vibratoDepthCents))
        }
        if (kotlin.math.abs(meta.transposeSemitones) >= 0.01f) {
            entries.add(String.format(Locale.US, """"transposeSemitones":%.4f""", meta.transposeSemitones))
        }
        if (meta.reverbMix >= 0f) {
            entries.add(String.format(Locale.US, """"reverbMix":%.4f""", meta.reverbMix))
        }
        if (meta.harmonyMix >= 0f) {
            entries.add(String.format(Locale.US, """"harmonyMix":%.4f""", meta.harmonyMix))
        }
        if (meta.harmonyVoicingMode != 0) {
            entries.add(""""harmonyVoicingMode":${meta.harmonyVoicingMode.coerceIn(0, 3)}""")
        }
        if (meta.subOctaveMix >= 0f) {
            entries.add(String.format(Locale.US, """"subOctaveMix":%.4f""", meta.subOctaveMix))
        }
        if (meta.doublerMix >= 0f) {
            entries.add(String.format(Locale.US, """"doublerMix":%.4f""", meta.doublerMix))
        }
        if (meta.delayMix >= 0f) {
            entries.add(String.format(Locale.US, """"delayMix":%.4f""", meta.delayMix))
        }
        if (meta.delaySubdivision != 0) {
            entries.add(""""delaySubdivision":${meta.delaySubdivision.coerceIn(0, 4)}""")
        }
        if (meta.formantSemitones > -50f) {
            entries.add(String.format(Locale.US, """"formantSemitones":%.4f""", meta.formantSemitones))
        }
        if (kotlin.math.abs(meta.backingPitchSemitones) >= 0.01f) {
            entries.add(String.format(Locale.US, """"backingPitchSemitones":%.4f""", meta.backingPitchSemitones))
        }
        if (meta.beatDuckingAmount >= 0.005f) {
            entries.add(String.format(Locale.US, """"beatDuckingAmount":%.4f""", meta.beatDuckingAmount))
        }
        if (meta.tubeDrive >= 0.005f) {
            entries.add(String.format(Locale.US, """"tubeDrive":%.4f""", meta.tubeDrive.coerceIn(0f, 1f)))
        }
        entries.add(String.format(Locale.US, """"breathControlStrength":%.4f""", meta.breathControlStrength.coerceIn(0f, 1f)))
        entries.add(String.format(Locale.US, """"stereoWidth":%.4f""", meta.stereoWidth.coerceIn(0f, 1.5f)))
        if (meta.offlineCleanDenoise) {
            entries.add(""""offlineCleanDenoise":true""")
        }
        return "{${entries.joinToString(",")}}"
    }

    fun decodeJson(rawJson: String): TakeMetadataSnapshot {
        if (rawJson.isBlank()) return TakeMetadataSnapshot()
        val numbers = mutableMapOf<String, Double>()
        numberFieldRegex.findAll(rawJson).forEach { match ->
            val key = match.groupValues[1]
            val value = match.groupValues[2].toDoubleOrNull()
            if (value != null) numbers[key] = value
        }
        val strings = mutableMapOf<String, String>()
        stringFieldRegex.findAll(rawJson).forEach { match ->
            strings[match.groupValues[1]] = unescapeJsonString(match.groupValues[2])
        }
        val booleans = mutableMapOf<String, Boolean>()
        booleanFieldRegex.findAll(rawJson).forEach { match ->
            booleans[match.groupValues[1]] = (match.groupValues[2] == "true")
        }

        return TakeMetadataSnapshot(
            presetOrdinal = numbers["presetOrdinal"]?.toInt() ?: 1,
            backingStartFrame = numbers["backingStartFrame"] ?: 0.0,
            rootKeyPitchClass = ((numbers["rootKeyPitchClass"]?.toInt() ?: 0) % 12 + 12) % 12,
            scaleOrdinal = numbers["scaleOrdinal"]?.toInt() ?: 2,
            customNoteMask = (numbers["customNoteMask"]?.toInt() ?: 0) and 0x0FFF,
            customPresetLabel = strings["customPresetLabel"]?.takeIf { it.isNotBlank() },
            retuneSpeedMs = numbers["retuneSpeedMs"]?.toFloat() ?: -1f,
            humanize = numbers["humanize"]?.toFloat() ?: -1f,
            flexTune = numbers["flexTune"]?.toFloat() ?: -1f,
            noteStabilizerMs = numbers["noteStabilizerMs"]?.toFloat() ?: -1f,
            noteTransitionMs = numbers["noteTransitionMs"]?.toFloat() ?: -1f,
            vibratoDepthCents = numbers["vibratoDepthCents"]?.toFloat() ?: -1f,
            transposeSemitones = numbers["transposeSemitones"]?.toFloat() ?: 0f,
            reverbMix = numbers["reverbMix"]?.toFloat() ?: -1f,
            harmonyMix = numbers["harmonyMix"]?.toFloat() ?: -1f,
            harmonyVoicingMode = (numbers["harmonyVoicingMode"]?.toInt() ?: 0).coerceIn(0, 3),
            subOctaveMix = numbers["subOctaveMix"]?.toFloat() ?: -1f,
            doublerMix = numbers["doublerMix"]?.toFloat() ?: -1f,
            delayMix = numbers["delayMix"]?.toFloat() ?: -1f,
            delaySubdivision = (numbers["delaySubdivision"]?.toInt() ?: 0).coerceIn(0, 4),
            formantSemitones = numbers["formantSemitones"]?.toFloat() ?: -99f,
            backingPitchSemitones = (numbers["backingPitchSemitones"]?.toFloat() ?: 0f).coerceIn(-6f, 6f),
            beatDuckingAmount = (numbers["beatDuckingAmount"]?.toFloat() ?: 0f).coerceIn(0f, 1f),
            tubeDrive = (numbers["tubeDrive"]?.toFloat() ?: 0f).coerceIn(0f, 1f),
            breathControlStrength = (numbers["breathControlStrength"]?.toFloat() ?: 0.45f).coerceIn(0f, 1f),
            stereoWidth = (numbers["stereoWidth"]?.toFloat() ?: 1f).coerceIn(0f, 1.5f),
            offlineCleanDenoise = booleans["offlineCleanDenoise"] ?: false
        )
    }

    private fun escapeJsonString(input: String): String = buildString(input.length + 4) {
        for (ch in input) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun unescapeJsonString(input: String): String = buildString(input.length) {
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                when (val next = input[i + 1]) {
                    '\\' -> append('\\')
                    '"' -> append('"')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> append(next)
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }
}

