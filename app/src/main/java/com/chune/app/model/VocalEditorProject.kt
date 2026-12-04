package com.chune.app.model

import java.util.UUID
import kotlin.math.roundToLong

/** Two-track, frame-addressed, non-destructive editor model. Source files are never edited in place. */
enum class EditorTrack { VOCAL, INSTRUMENTAL }

/** Convert a non-negative frame position between source and project sample-rate domains. */
fun convertAudioFrames(frame: Long, sourceRateHz: Int, destinationRateHz: Int): Long {
    require(frame >= 0L)
    require(sourceRateHz in 8_000..192_000 && destinationRateHz in 8_000..192_000)
    return (frame.toDouble() * destinationRateHz / sourceRateHz).roundToLong()
}

data class EditorClip(
    val id: String = UUID.randomUUID().toString(),
    val sourceStartFrame: Long,
    val sourceEndFrame: Long,
    val timelineStartFrame: Long,
    val sourceSampleRateHz: Int = 48_000,
    val gain: Float = 1f,
    val muted: Boolean = false,
    val fadeInFrames: Long = 0L,
    val fadeOutFrames: Long = 0L
) {
    init {
        require(sourceStartFrame >= 0L)
        require(sourceEndFrame > sourceStartFrame)
        require(timelineStartFrame >= 0L)
        require(sourceSampleRateHz in 8_000..192_000)
        require(gain in 0f..2f)
        require(fadeInFrames >= 0L && fadeOutFrames >= 0L)
    }

    val lengthFrames: Long get() = sourceEndFrame - sourceStartFrame
    fun durationFrames(projectSampleRateHz: Int): Long =
        (lengthFrames.toDouble() * projectSampleRateHz / sourceSampleRateHz).toLong().coerceAtLeast(1L)
    fun timelineEndFrame(projectSampleRateHz: Int): Long =
        timelineStartFrame + durationFrames(projectSampleRateHz)

    fun sourceFrameAtTimelineFrame(projectFrame: Long, projectSampleRateHz: Int): Long {
        val offset = (projectFrame - timelineStartFrame).coerceIn(0L, durationFrames(projectSampleRateHz))
        return (sourceStartFrame + offset.toDouble() * sourceSampleRateHz / projectSampleRateHz)
            .toLong().coerceIn(sourceStartFrame, sourceEndFrame)
    }
}

data class VocalEditorProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val sampleRateHz: Int,
    val vocalSourcePath: String,
    val instrumentalSourcePath: String?,
    val vocalClips: List<EditorClip>,
    val instrumentalClips: List<EditorClip> = emptyList(),
    val instrumentalWaveformPeaks: List<Float> = emptyList(),
    val instrumentalLocked: Boolean = true,
    val revision: Long = 0L
) {
    init {
        require(title.isNotBlank())
        require(sampleRateHz in 8_000..192_000)
        require(vocalSourcePath.isNotBlank())
        require(vocalClips.isNotEmpty())
        require(instrumentalClips.isEmpty() || !instrumentalSourcePath.isNullOrBlank())
    }

    fun clips(track: EditorTrack): List<EditorClip> = when (track) {
        EditorTrack.VOCAL -> vocalClips
        EditorTrack.INSTRUMENTAL -> instrumentalClips
    }

    val durationFrames: Long
        get() = (vocalClips + instrumentalClips).maxOfOrNull { it.timelineEndFrame(sampleRateHz) } ?: 0L

    fun split(track: EditorTrack, clipId: String, timelineFrame: Long): VocalEditorProject {
        require(track != EditorTrack.INSTRUMENTAL || !instrumentalLocked) { "Instrumental track is locked" }
        val current = clips(track)
        val index = current.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Clip not found" }
        val clip = current[index]
        require(timelineFrame > clip.timelineStartFrame && timelineFrame < clip.timelineEndFrame(sampleRateHz)) {
            "Split point must be inside the clip"
        }
        val splitSourceFrame = clip.sourceFrameAtTimelineFrame(timelineFrame, sampleRateHz)
        require(splitSourceFrame > clip.sourceStartFrame && splitSourceFrame < clip.sourceEndFrame)
        val left = clip.copy(sourceEndFrame = splitSourceFrame)
        val right = clip.copy(
            id = UUID.randomUUID().toString(),
            sourceStartFrame = left.sourceEndFrame,
            timelineStartFrame = timelineFrame
        )
        return replaceTrack(track, current.toMutableList().apply { removeAt(index); add(index, right); add(index, left) })
    }

    fun trimStart(track: EditorTrack, clipId: String, newTimelineStartFrame: Long): VocalEditorProject {
        require(track != EditorTrack.INSTRUMENTAL || !instrumentalLocked) { "Instrumental track is locked" }
        val current = clips(track)
        val index = current.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Clip not found" }
        val clip = current[index]
        require(newTimelineStartFrame > clip.timelineStartFrame &&
            newTimelineStartFrame < clip.timelineEndFrame(sampleRateHz))
        val sourceStart = clip.sourceFrameAtTimelineFrame(newTimelineStartFrame, sampleRateHz)
        require(sourceStart < clip.sourceEndFrame)
        return replaceTrack(track, current.toMutableList().apply {
            this[index] = clip.copy(sourceStartFrame = sourceStart,
                timelineStartFrame = newTimelineStartFrame)
        })
    }

    fun trimEnd(track: EditorTrack, clipId: String, newTimelineEndFrame: Long): VocalEditorProject {
        require(track != EditorTrack.INSTRUMENTAL || !instrumentalLocked) { "Instrumental track is locked" }
        val current = clips(track)
        val index = current.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Clip not found" }
        val clip = current[index]
        require(newTimelineEndFrame > clip.timelineStartFrame &&
            newTimelineEndFrame < clip.timelineEndFrame(sampleRateHz))
        val sourceEnd = clip.sourceFrameAtTimelineFrame(newTimelineEndFrame, sampleRateHz)
        require(sourceEnd > clip.sourceStartFrame)
        return replaceTrack(track, current.toMutableList().apply {
            this[index] = clip.copy(sourceEndFrame = sourceEnd)
        })
    }

    /** Delete the selected clip and close the gap on its own track only. */
    fun deleteClip(track: EditorTrack, clipId: String): VocalEditorProject {
        require(track != EditorTrack.INSTRUMENTAL || !instrumentalLocked) { "Instrumental track is locked" }
        val current = clips(track)
        val index = current.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Clip not found" }
        val removed = current[index]
        val removedDuration = removed.durationFrames(sampleRateHz)
        val removedEnd = removed.timelineEndFrame(sampleRateHz)
        val after = current.filterNot { it.id == clipId }.map { clip ->
            if (clip.timelineStartFrame >= removedEnd) {
                clip.copy(timelineStartFrame = clip.timelineStartFrame - removedDuration)
            } else clip
        }
        require(track != EditorTrack.VOCAL || after.isNotEmpty()) { "Project must retain a vocal clip" }
        return replaceTrack(track, after)
    }

    fun setClipFades(track: EditorTrack, clipId: String, fadeInFrames: Long, fadeOutFrames: Long): VocalEditorProject {
        require(track != EditorTrack.INSTRUMENTAL || !instrumentalLocked) { "Instrumental track is locked" }
        require(fadeInFrames >= 0L && fadeOutFrames >= 0L)
        val current = clips(track)
        val index = current.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Clip not found" }
        val clip = current[index]
        return replaceTrack(track, current.toMutableList().apply {
            this[index] = clip.copy(
                fadeInFrames = fadeInFrames.coerceAtMost(clip.durationFrames(sampleRateHz)),
                fadeOutFrames = fadeOutFrames.coerceAtMost(clip.durationFrames(sampleRateHz))
            )
        })
    }

    fun moveClip(track: EditorTrack, clipId: String, newTimelineStartFrame: Long): VocalEditorProject {
        require(track != EditorTrack.INSTRUMENTAL || !instrumentalLocked) { "Instrumental track is locked" }
        require(newTimelineStartFrame >= 0L)
        val current = clips(track)
        val index = current.indexOfFirst { it.id == clipId }
        require(index >= 0) { "Clip not found" }
        val moved = current[index].copy(timelineStartFrame = newTimelineStartFrame)
        return replaceTrack(track, current.toMutableList().apply { this[index] = moved })
    }

    private fun replaceTrack(track: EditorTrack, changed: List<EditorClip>) = when (track) {
        EditorTrack.VOCAL -> copy(vocalClips = changed.sortedBy { it.timelineStartFrame }, revision = revision + 1)
        EditorTrack.INSTRUMENTAL -> copy(instrumentalClips = changed.sortedBy { it.timelineStartFrame }, revision = revision + 1)
    }
}

data class EditorHistory(
    val project: VocalEditorProject,
    val undo: List<VocalEditorProject> = emptyList(),
    val redo: List<VocalEditorProject> = emptyList()
) {
    fun apply(change: VocalEditorProject): EditorHistory =
        if (change.revision == project.revision) this
        else copy(project = change, undo = undo + project, redo = emptyList())

    fun undo(): EditorHistory = if (undo.isEmpty()) this else
        copy(project = undo.last(), undo = undo.dropLast(1), redo = redo + project)

    fun redo(): EditorHistory = if (redo.isEmpty()) this else
        copy(project = redo.last(), undo = undo + project, redo = redo.dropLast(1))
}
