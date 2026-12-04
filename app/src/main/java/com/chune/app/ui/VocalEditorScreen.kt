package com.chune.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chune.app.audio.WavPeakReader
import com.chune.app.model.EditorClip
import com.chune.app.model.EditorHistory
import com.chune.app.model.EditorTrack
import com.chune.app.model.InstrumentalTrackInfo
import com.chune.app.model.StudioViewMode
import com.chune.app.model.VocalEditorProject
import com.chune.app.ui.theme.ChuneBlack
import com.chune.app.ui.theme.ChuneCarbonSurface
import com.chune.app.ui.theme.ChuneChrome
import com.chune.app.ui.theme.ChuneMagenta
import com.chune.app.ui.theme.ChuneTextMuted
import com.chune.app.ui.theme.ChuneTextPrimary
import com.chune.app.ui.theme.ChuneTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

@Composable
fun VocalEditorScreen(
    history: EditorHistory,
    viewMode: StudioViewMode,
    instrumentalInfo: InstrumentalTrackInfo?,
    previewLoading: Boolean,
    previewPlaying: Boolean,
    previewPositionFrames: Long,
    exportLoading: Boolean,
    onExportMixdown: () -> Unit,
    onTogglePreview: (Long) -> Unit,
    onSeekPreview: (Long) -> Unit,
    tuneIntensity: Float,
    spaceIntensity: Float,
    denoiseIntensity: Float,
    vocalLevel: Float,
    onTuneChange: (Float) -> Unit,
    onSpaceChange: (Float) -> Unit,
    onDenoiseChange: (Float) -> Unit,
    onVocalLevelChange: (Float) -> Unit,
    onProjectChange: ((VocalEditorProject) -> VocalEditorProject) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClose: () -> Unit,
    onLoadInstrumental: () -> Unit
) {
    val project = history.project
    var vocalPeaks by remember(project.vocalSourcePath) { mutableStateOf(emptyList<Float>()) }
    var playheadFrames by remember(project.id) { mutableFloatStateOf(project.durationFrames / 2f) }
    LaunchedEffect(project.vocalSourcePath) {
        vocalPeaks = withContext(Dispatchers.IO) { WavPeakReader.read(project.vocalSourcePath) }
    }
    LaunchedEffect(previewPositionFrames, previewPlaying) {
        if (previewPlaying) playheadFrames = previewPositionFrames.toFloat()
    }
    val duration = project.durationFrames.coerceAtLeast(1L)
    val activeClip = project.vocalClips.firstOrNull {
        playheadFrames.toLong() in it.timelineStartFrame..it.timelineEndFrame(project.sampleRateHz)
    } ?: project.vocalClips.first()

    Column(
        Modifier.fillMaxSize().background(ChuneBlack).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close editor", tint = ChuneTextPrimary) }
            Column(Modifier.weight(1f)) {
                Text(project.title, color = ChuneTextPrimary, style = MaterialTheme.typography.titleLarge)
                Text("VOCAL  +  INSTRUMENTAL", color = ChuneTextSecondary, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { onTogglePreview(playheadFrames.toLong()) },
                enabled = instrumentalInfo != null && !previewLoading) {
                AnimatedContent(
                    targetState = previewPlaying,
                    transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.86f)) togetherWith fadeOut() },
                    label = "Prism transport icon"
                ) { isPlaying ->
                    Icon(
                        if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = when {
                            previewLoading -> "Preparing synchronized preview"
                            isPlaying -> "Stop synchronized preview"
                            else -> "Play synchronized preview"
                        },
                        tint = if (instrumentalInfo != null && !previewLoading) ChuneChrome else ChuneTextMuted
                    )
                }
            }
            IconButton(onClick = onUndo, enabled = history.undo.isNotEmpty()) {
                Icon(Icons.Default.Undo, "Undo", tint = if (history.undo.isNotEmpty()) ChuneMagenta else ChuneTextMuted)
            }
            IconButton(onClick = onRedo, enabled = history.redo.isNotEmpty()) {
                Icon(Icons.Default.Redo, "Redo", tint = if (history.redo.isNotEmpty()) ChuneMagenta else ChuneTextMuted)
            }
        }

        Text("TIMELINE  •  ${(duration.toFloat() / project.sampleRateHz).toInt()} SEC",
            color = ChuneChrome, style = MaterialTheme.typography.labelMedium)
        TrackLane("VOCAL", vocalPeaks, ChuneMagenta, project.vocalClips, project,
            playheadFrames / duration, { playheadFrames = it * duration })
        if (project.instrumentalSourcePath != null && project.instrumentalClips.isNotEmpty()) {
            TrackLane(
                title = "INSTRUMENTAL${if (project.instrumentalLocked) "  •  LOCKED" else ""}",
                peaks = instrumentalInfo?.waveformPeaks?.takeIf { it.isNotEmpty() }
                    ?: project.instrumentalWaveformPeaks,
                color = ChuneChrome,
                clips = project.instrumentalClips, project = project,
                playhead = playheadFrames / duration, onSeek = { playheadFrames = it * duration }
            )
            Text(
                if (project.instrumentalLocked) "Beat is protected. Tap to unlock." else "Beat edits enabled.",
                color = ChuneTextMuted, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.clickable {
                    onProjectChange { it.copy(instrumentalLocked = !it.instrumentalLocked, revision = it.revision + 1) }
                }
            )
        } else {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(ChuneCarbonSurface).padding(14.dp)) {
                Text("INSTRUMENTAL", color = ChuneChrome, style = MaterialTheme.typography.labelMedium)
                Text("Add a backing track to edit both aligned tracks together.", color = ChuneTextSecondary)
                Button(onClick = onLoadInstrumental, colors = ButtonDefaults.buttonColors(
                    containerColor = ChuneChrome, contentColor = ChuneBlack)) { Text("LOAD INSTRUMENTAL") }
            }
        }

        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(ChuneCarbonSurface).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(if (viewMode == StudioViewMode.NORMAL) "QUICK VOCAL MIX" else "VOCAL DSP",
                color = ChuneMagenta, style = MaterialTheme.typography.labelLarge)
            MacroSlider("TUNE", tuneIntensity, "Natural", "Modern", onTuneChange)
            MacroSlider("CLEAN", denoiseIntensity, "Light", "Strong", onDenoiseChange)
            MacroSlider("SPACE", spaceIntensity, "Dry", "Wide", onSpaceChange)
            MacroSlider("VOCAL LEVEL", vocalLevel / 1.5f, "Low", "High", { onVocalLevelChange(it * 1.5f) })
            if (viewMode == StudioViewMode.NORMAL) {
                Text("These adjust the studio chain. Source audio is never overwritten.",
                    color = ChuneTextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }

        Button(
            onClick = onExportMixdown,
            enabled = project.instrumentalSourcePath != null && !exportLoading,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = ChuneMagenta,
                contentColor = ChuneBlack,
                disabledContainerColor = ChuneCarbonSurface,
                disabledContentColor = ChuneTextMuted
            )
        ) {
            Text(if (exportLoading) "RENDERING 24-BIT MIX…" else "EXPORT CLIP MIX • 24-BIT WAV")
        }
        if (viewMode == StudioViewMode.NORMAL) {
            Text("Exports the edited vocal with the aligned instrumental. Current studio FX are preview-only and are not printed.",
                color = ChuneTextMuted, style = MaterialTheme.typography.bodySmall)
        }

        Text("CUT & EDIT", color = ChuneTextSecondary, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditButton("MOVE −0.5s", Modifier.weight(1f)) {
                val movedTo = (activeClip.timelineStartFrame - project.sampleRateHz / 2L).coerceAtLeast(0L)
                onProjectChange { it.moveClip(EditorTrack.VOCAL, activeClip.id, movedTo) }
            }
            EditButton("MOVE +0.5s", Modifier.weight(1f)) {
                onProjectChange { it.moveClip(EditorTrack.VOCAL, activeClip.id,
                    activeClip.timelineStartFrame + project.sampleRateHz / 2L) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditButton(if (activeClip.fadeInFrames > 0L) "FADE IN ✓" else "FADE IN", Modifier.weight(1f)) {
                val fade = if (activeClip.fadeInFrames > 0L) 0L else project.sampleRateHz / 5L
                onProjectChange { it.setClipFades(EditorTrack.VOCAL, activeClip.id, fade, activeClip.fadeOutFrames) }
            }
            EditButton(if (activeClip.fadeOutFrames > 0L) "FADE OUT ✓" else "FADE OUT", Modifier.weight(1f)) {
                val fade = if (activeClip.fadeOutFrames > 0L) 0L else project.sampleRateHz / 5L
                onProjectChange { it.setClipFades(EditorTrack.VOCAL, activeClip.id, activeClip.fadeInFrames, fade) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditButton("SPLIT", Modifier.weight(1f)) {
                val point = playheadFrames.toLong().coerceIn(
                    activeClip.timelineStartFrame + 1,
                    activeClip.timelineEndFrame(project.sampleRateHz) - 1
                )
                onProjectChange { it.split(EditorTrack.VOCAL, activeClip.id, point) }
            }
            EditButton("TRIM START", Modifier.weight(1f)) {
                val newStart = (activeClip.timelineStartFrame + project.sampleRateHz / 2L)
                    .coerceAtMost(activeClip.timelineEndFrame(project.sampleRateHz) - 1)
                onProjectChange { it.trimStart(EditorTrack.VOCAL, activeClip.id, newStart) }
            }
            EditButton("TRIM END", Modifier.weight(1f)) {
                val newEnd = (activeClip.timelineEndFrame(project.sampleRateHz) - project.sampleRateHz / 2L)
                    .coerceAtLeast(activeClip.timelineStartFrame + 1)
                onProjectChange { it.trimEnd(EditorTrack.VOCAL, activeClip.id, newEnd) }
            }
            EditButton("DELETE", Modifier.weight(1f)) {
                onProjectChange { it.deleteClip(EditorTrack.VOCAL, activeClip.id) }
            }
        }
        Text("Playhead: ${((playheadFrames / project.sampleRateHz).coerceAtLeast(0f)).toInt()} s",
            color = ChuneTextMuted, style = MaterialTheme.typography.labelSmall)
        Slider(value = (playheadFrames / duration).coerceIn(0f, 1f),
            onValueChange = {
                playheadFrames = it * duration
                onSeekPreview(playheadFrames.toLong())
            })
        Spacer(Modifier.weight(1f))
        if (viewMode == StudioViewMode.NORMAL) {
            Text("Tap a waveform or drag the playhead, then use Play to hear the edited vocal locked to the instrumental. Fade buttons add or remove a short 200 ms edge fade. Undo restores clip edits; effect rendering/export is still being added.",
                color = ChuneTextMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MacroSlider(label: String, value: Float, low: String, high: String, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = ChuneTextPrimary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(78.dp))
        Text(low, color = ChuneTextMuted, fontSize = 9.sp)
        Slider(value.coerceIn(0f, 1f), onValueChange = onChange, modifier = Modifier.weight(1f).height(34.dp))
        Text(high, color = ChuneTextMuted, fontSize = 9.sp)
    }
}

@Composable
private fun TrackLane(
    title: String,
    peaks: List<Float>,
    color: Color,
    clips: List<EditorClip>,
    project: VocalEditorProject,
    playhead: Float,
    onSeek: (Float) -> Unit
) {
    val animatedPlayhead by animateFloatAsState(
        targetValue = playhead.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 1f, stiffness = 1_400f),
        label = "Prism playhead"
    )
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ChuneCarbonSurface).padding(10.dp)) {
        Text(title, color = color, style = MaterialTheme.typography.labelMedium)
        Canvas(Modifier.fillMaxWidth().height(78.dp).pointerInput(project.id, project.revision) {
            detectTapGestures { tap -> onSeek((tap.x / size.width).coerceIn(0f, 1f)) }
        }) {
            val duration = project.durationFrames.coerceAtLeast(1L).toFloat()
            val currentFrame = animatedPlayhead * duration
            clips.forEach { clip ->
                val left = clip.timelineStartFrame / duration * size.width
                val right = clip.timelineEndFrame(project.sampleRateHz) / duration * size.width
                val isAudible = currentFrame >= clip.timelineStartFrame &&
                    currentFrame < clip.timelineEndFrame(project.sampleRateHz) && !clip.muted
                val bounds = Offset(left, 2f)
                val clipSize = Size(max(0f, right - left), size.height - 4f)
                val corners = androidx.compose.ui.geometry.CornerRadius(8f)
                drawRoundRect(color.copy(alpha = if (isAudible) 0.16f else 0.10f),
                    bounds, clipSize, cornerRadius = corners)
                if (isAudible) {
                    drawRoundRect(color.copy(alpha = 0.42f), bounds, clipSize,
                        cornerRadius = corners, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
                val clipFrames = clip.durationFrames(project.sampleRateHz).coerceAtLeast(1L)
                val fadeInWidth = (clip.fadeInFrames.toFloat() / clipFrames).coerceIn(0f, 1f) * (right - left)
                val fadeOutWidth = (clip.fadeOutFrames.toFloat() / clipFrames).coerceIn(0f, 1f) * (right - left)
                val envelopeY = size.height * 0.28f
                val baseY = size.height * 0.78f
                if (fadeInWidth > 0f) {
                    drawLine(ChuneChrome.copy(alpha = 0.82f), Offset(left, baseY),
                        Offset(left + fadeInWidth, envelopeY), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                }
                if (fadeOutWidth > 0f) {
                    drawLine(ChuneChrome.copy(alpha = 0.82f), Offset(right - fadeOutWidth, envelopeY),
                        Offset(right, baseY), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            if (peaks.isNotEmpty()) {
                val barStep = size.width / peaks.size
                peaks.forEachIndexed { index, peak ->
                    val x = index * barStep + barStep / 2f
                    val height = (peak.coerceIn(0f, 1f) * size.height * 0.82f).coerceAtLeast(2f)
                    drawLine(color, Offset(x, size.height / 2f - height / 2f),
                        Offset(x, size.height / 2f + height / 2f), strokeWidth = max(1f, barStep * 0.55f), cap = StrokeCap.Round)
                }
            } else drawLine(ChuneTextMuted, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1f)
            val playX = animatedPlayhead * size.width
            drawLine(ChuneChrome.copy(alpha = 0.12f), Offset(playX, 0f),
                Offset(playX, size.height), 12.dp.toPx(), cap = StrokeCap.Round)
            drawLine(ChuneMagenta.copy(alpha = 0.55f), Offset(playX, 0f),
                Offset(playX, size.height), 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(ChuneChrome, Offset(playX, 0f), Offset(playX, size.height), 1.5.dp.toPx())
        }
    }
}

@Composable
private fun EditButton(label: String, modifier: Modifier = Modifier, action: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 700f),
        label = "Prism press feedback"
    )
    Button(onClick = action, interactionSource = interactionSource,
        modifier = modifier.height(46.dp).graphicsLayer { scaleX = scale; scaleY = scale },
        colors = ButtonDefaults.buttonColors(containerColor = ChuneCarbonSurface, contentColor = ChuneMagenta)) {
        Text(label, fontSize = 10.sp)
    }
}
