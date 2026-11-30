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
 * TakeRepository
 * Manages studio WAV takes recorded by Chune inside app-private filesDir/takes,
 * with instant one-tap preview playback and Android Share Sheet export.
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

    fun listTakes(): List<RecordedTake> {
        val files = takesDir.listFiles { f -> f.isFile && f.extension.equals("wav", ignoreCase = true) }
            ?: return emptyList()

        return files
            .filter { it.length() > 44L }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                RecordedTake(
                    id = file.name,
                    title = file.nameWithoutExtension.replace('_', ' '),
                    filePath = file.absolutePath,
                    durationSec = readWavDurationSeconds(file),
                    createdAtEpochMs = file.lastModified(),
                    sizeBytes = file.length()
                )
            }
    }

    fun deleteTake(take: RecordedTake) {
        if (currentlyPlayingId == take.id) {
            stopPreview()
        }
        runCatching { File(take.filePath).delete() }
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

    fun shareTake(take: RecordedTake) {
        val file = File(take.filePath)
        if (!file.exists()) return

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, take.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Export Studio Take").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun readWavDurationSeconds(file: File): Float {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 44L) return 0f
                val header = ByteArray(44)
                raf.readFully(header)
                val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val byteRate = bb.getInt(28)
                val dataBytes = (file.length() - 44L).coerceAtLeast(0L)
                if (byteRate > 0) dataBytes.toFloat() / byteRate.toFloat() else 0f
            }
        }.getOrDefault(0f)
    }
}
