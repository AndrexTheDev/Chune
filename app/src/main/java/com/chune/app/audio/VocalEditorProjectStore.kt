package com.chune.app.audio

import android.content.Context
import com.chune.app.model.EditorClip
import com.chune.app.model.VocalEditorProject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Atomic, versioned persistence for non-destructive two-track editor projects. */
class VocalEditorProjectStore(context: Context) {
    private val root = File(context.filesDir, "editor_projects").apply { mkdirs() }

    fun save(project: VocalEditorProject): Result<Unit> = runCatching {
        root.mkdirs()
        val file = File(root, "${project.id}.json")
        val temp = File(root, "${project.id}.json.tmp")
        temp.writeText(encode(project).toString())
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun load(projectId: String): Result<VocalEditorProject> = runCatching {
        val file = File(root, "$projectId.json")
        require(file.isFile) { "Project file not found" }
        decode(JSONObject(file.readText()))
    }

    private fun encode(project: VocalEditorProject) = JSONObject().apply {
        put("schemaVersion", SCHEMA_VERSION)
        put("id", project.id)
        put("title", project.title)
        put("sampleRateHz", project.sampleRateHz)
        put("vocalSourcePath", project.vocalSourcePath)
        put("instrumentalSourcePath", project.instrumentalSourcePath)
        put("instrumentalLocked", project.instrumentalLocked)
        put("instrumentalWaveformPeaks", JSONArray(project.instrumentalWaveformPeaks))
        put("revision", project.revision)
        put("vocalClips", encodeClips(project.vocalClips))
        put("instrumentalClips", encodeClips(project.instrumentalClips))
    }

    private fun encodeClips(clips: List<EditorClip>) = JSONArray().apply {
        clips.forEach { clip -> put(JSONObject().apply {
            put("id", clip.id)
            put("sourceStartFrame", clip.sourceStartFrame)
            put("sourceEndFrame", clip.sourceEndFrame)
            put("timelineStartFrame", clip.timelineStartFrame)
            put("sourceSampleRateHz", clip.sourceSampleRateHz)
            put("gain", clip.gain.toDouble())
            put("muted", clip.muted)
            put("fadeInFrames", clip.fadeInFrames)
            put("fadeOutFrames", clip.fadeOutFrames)
        }) }
    }

    private fun decode(json: JSONObject): VocalEditorProject {
        require(json.optInt("schemaVersion", 0) in 1..SCHEMA_VERSION) { "Unsupported editor project version" }
        return VocalEditorProject(
            id = json.getString("id"),
            title = json.getString("title"),
            sampleRateHz = json.getInt("sampleRateHz"),
            vocalSourcePath = json.getString("vocalSourcePath"),
            instrumentalSourcePath = json.optString("instrumentalSourcePath").takeIf { it.isNotBlank() && it != "null" },
            instrumentalLocked = json.optBoolean("instrumentalLocked", true),
            instrumentalWaveformPeaks = json.optJSONArray("instrumentalWaveformPeaks")?.let { peaks ->
                List(peaks.length()) { peaks.optDouble(it, 0.0).toFloat().coerceIn(0f, 1f) }
            } ?: emptyList(),
            revision = json.optLong("revision", 0L),
            vocalClips = decodeClips(json.getJSONArray("vocalClips")),
            instrumentalClips = decodeClips(json.optJSONArray("instrumentalClips") ?: JSONArray())
        )
    }

    private fun decodeClips(array: JSONArray): List<EditorClip> = buildList {
        for (index in 0 until array.length()) {
            val clip = array.getJSONObject(index)
            add(EditorClip(
                id = clip.getString("id"),
                sourceStartFrame = clip.getLong("sourceStartFrame"),
                sourceEndFrame = clip.getLong("sourceEndFrame"),
                timelineStartFrame = clip.getLong("timelineStartFrame"),
                sourceSampleRateHz = clip.optInt("sourceSampleRateHz", 48_000),
                gain = clip.optDouble("gain", 1.0).toFloat().coerceIn(0f, 2f),
                muted = clip.optBoolean("muted", false),
                fadeInFrames = clip.optLong("fadeInFrames", 0L).coerceAtLeast(0L),
                fadeOutFrames = clip.optLong("fadeOutFrames", 0L).coerceAtLeast(0L)
            ))
        }
    }

    companion object { private const val SCHEMA_VERSION = 1 }
}
