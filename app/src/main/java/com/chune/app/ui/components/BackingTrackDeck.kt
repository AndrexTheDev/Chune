package com.chune.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chune.app.model.InstrumentalTrackInfo
import com.chune.app.ui.theme.ChuneBlack
import com.chune.app.ui.theme.ChuneCardBorder
import com.chune.app.ui.theme.ChuneCarbonSurface
import com.chune.app.ui.theme.ChuneCyberYellow
import com.chune.app.ui.theme.ChuneElevatedCard
import com.chune.app.ui.theme.ChuneNeonGreen
import com.chune.app.ui.theme.ChuneGreenGlow
import com.chune.app.ui.theme.ChuneTextMuted
import com.chune.app.ui.theme.ChuneTextPrimary
import com.chune.app.ui.theme.ChuneTextSecondary
import com.chune.app.ui.theme.ChuneYellowGlow
import java.util.Locale

@Composable
fun BackingTrackDeck(
    track: InstrumentalTrackInfo?,
    isDecoding: Boolean,
    isPlaying: Boolean,
    isLooping: Boolean,
    loopStart01: Float? = null,
    loopEnd01: Float? = null,
    progress: Float,
    positionSec: Float,
    volume: Float,
    pitchSemitones: Int = 0,
    beatDuckingAmount: Float = 0f,
    beatDuckingDb: Float = 0f,
    isProMode: Boolean = true,
    onPickInstrumental: () -> Unit,
    onTogglePlay: () -> Unit,
    onToggleLoop: () -> Unit,
    onCycleAbLoop: () -> Unit = {},
    onSeek: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onPitchSemitonesChange: (Int) -> Unit = {},
    onBeatDuckingAmountChange: (Float) -> Unit = {},
    onClearTrack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ChuneCarbonSurface)
            .border(1.dp, ChuneCardBorder, RoundedCornerShape(18.dp))
            .padding(12.dp)
    ) {
        when {
            isDecoding -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        color = ChuneCyberYellow,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Decoding instrumental & detecting musical key...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ChuneCyberYellow
                    )
                }
            }

            track == null -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ChuneElevatedCard)
                        .clickable { onPickInstrumental() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(ChuneBlack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.LibraryMusic,
                                contentDescription = "Load Instrumental",
                                tint = ChuneCyberYellow,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Load Instrumental Song (Optional)",
                                style = MaterialTheme.typography.titleMedium,
                                color = ChuneTextPrimary
                            )
                            Text(
                                text = "MP3, WAV, M4A, FLAC • Auto-detects Key & syncs",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ChuneTextSecondary
                            )
                        }
                    }
                    Text(
                        text = "IMPORT",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneNeonGreen
                    )
                }
            }

            else -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(
                                onClick = onTogglePlay,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (isPlaying) ChuneCyberYellow else ChuneNeonGreen)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause Instrumental" else "Play Instrumental",
                                    tint = ChuneBlack
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ChuneTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val keyTag = if (track.detectedKey != null && track.detectedScale != null) {
                                    " • ${track.detectedKey.label} ${track.detectedScale.shortLabel}"
                                } else ""
                                val bpmTag = " • ${track.detectedBpm} BPM"
                                Text(
                                    text = "${formatDuration(positionSec)} / ${formatDuration(track.durationSec)}$keyTag$bpmTag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChuneCyberYellow
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isProMode) {
                                val abActive = loopStart01 != null && loopEnd01 != null
                                val abWaitingB = loopStart01 != null && loopEnd01 == null
                                Text(
                                    text = when {
                                        abWaitingB -> "SET B"
                                        abActive -> "A–B ON"
                                        else -> "A–B"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        abWaitingB -> ChuneCyberYellow
                                        abActive -> ChuneNeonGreen
                                        else -> ChuneTextSecondary
                                    },
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            when {
                                                abWaitingB -> ChuneYellowGlow
                                                abActive -> ChuneGreenGlow
                                                else -> ChuneElevatedCard
                                            }
                                        )
                                        .border(
                                            1.dp,
                                            when {
                                                abWaitingB -> ChuneCyberYellow
                                                abActive -> ChuneNeonGreen
                                                else -> ChuneCardBorder
                                            },
                                            RoundedCornerShape(6.dp)
                                        )
                                        .clickable { onCycleAbLoop() }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            IconButton(
                                onClick = onToggleLoop,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Repeat,
                                    contentDescription = "Loop Instrumental",
                                    tint = if (isLooping) ChuneNeonGreen else ChuneTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = "CHANGE",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChuneNeonGreen,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onPickInstrumental() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                            IconButton(
                                onClick = onClearTrack,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove Instrumental",
                                    tint = ChuneTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Interactive Tap + Smooth Drag-Scrubbing Waveform Bar
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .pointerInput(track) {
                                detectTapGestures { offset ->
                                    if (size.width > 0) {
                                        onSeek((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                            .pointerInput(track) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    if (size.width > 0) {
                                        onSeek((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                    ) {
                        val bars = track.waveformPeaks
                        if (bars.isNotEmpty()) {
                            val totalBars = bars.size
                            val slotW = size.width / totalBars.toFloat()
                            val barW = (slotW * 0.65f).coerceAtLeast(2f)

                            bars.forEachIndexed { index, peak ->
                                val barFrac = index.toFloat() / totalBars.toFloat()
                                val barH = (peak * size.height * 0.92f).coerceAtLeast(4f)
                                val x = index * slotW + (slotW - barW) * 0.5f
                                val y = (size.height - barH) * 0.5f
                                val inAbSection = loopStart01 != null && loopEnd01 != null &&
                                    barFrac >= loopStart01 && barFrac <= loopEnd01
                                val played = barFrac <= progress

                                drawRoundRect(
                                    color = when {
                                        inAbSection && played -> ChuneNeonGreen
                                        inAbSection -> ChuneNeonGreen.copy(alpha = 0.45f)
                                        played -> ChuneCyberYellow
                                        else -> ChuneTextMuted.copy(alpha = 0.45f)
                                    },
                                    topLeft = Offset(x, y),
                                    size = Size(barW, barH),
                                    cornerRadius = CornerRadius(3f, 3f)
                                )
                            }
                            if (loopStart01 != null) {
                                val ax = (loopStart01 * size.width).coerceIn(0f, size.width)
                                drawLine(
                                    color = ChuneNeonGreen,
                                    start = Offset(ax, 0f),
                                    end = Offset(ax, size.height),
                                    strokeWidth = 2.dp.toPx()
                                )
                            }
                            if (loopEnd01 != null) {
                                val bx = (loopEnd01 * size.width).coerceIn(0f, size.width)
                                drawLine(
                                    color = ChuneCyberYellow,
                                    start = Offset(bx, 0f),
                                    end = Offset(bx, size.height),
                                    strokeWidth = 2.dp.toPx()
                                )
                            }
                        }
                    }

                    // Beat Volume Slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VolumeUp,
                            contentDescription = "Beat Volume",
                            tint = ChuneTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "BEAT VOL",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary
                        )
                        Spacer(Modifier.width(8.dp))
                        Slider(
                            value = volume,
                            onValueChange = onVolumeChange,
                            valueRange = 0f..1.2f,
                            modifier = Modifier.weight(1f).height(26.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = ChuneCyberYellow,
                                activeTrackColor = ChuneCyberYellow,
                                inactiveTrackColor = ChuneElevatedCard
                            )
                        )
                        Text(
                            text = "${(volume * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = ChuneTextPrimary,
                            modifier = Modifier.width(38.dp)
                        )
                    }

                    // v4.3 Pro Beat Key-Capo Stepper (-6 .. +6 Semitones, synced with Auto-Tune Root Key!)
                    if (isProMode) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "BEAT CAPO (SYNC KEY)",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChuneTextSecondary
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "−1 st",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (pitchSemitones > -6) ChuneCyberYellow else ChuneTextMuted,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(ChuneElevatedCard)
                                        .border(1.dp, ChuneCardBorder, RoundedCornerShape(6.dp))
                                        .clickable(enabled = pitchSemitones > -6) {
                                            onPitchSemitonesChange(pitchSemitones - 1)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                                Text(
                                    text = if (pitchSemitones == 0) {
                                        "0 st"
                                    } else if (pitchSemitones > 0) {
                                        "+$pitchSemitones st"
                                    } else {
                                        "$pitchSemitones st"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (pitchSemitones == 0) ChuneTextPrimary else ChuneNeonGreen,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (pitchSemitones == 0) ChuneBlack else ChuneGreenGlow)
                                        .border(
                                            1.dp,
                                            if (pitchSemitones == 0) ChuneCardBorder else ChuneNeonGreen,
                                            RoundedCornerShape(6.dp)
                                        )
                                        .clickable { onPitchSemitonesChange(0) }
                                        .padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                                Text(
                                    text = "+1 st",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (pitchSemitones < 6) ChuneNeonGreen else ChuneTextMuted,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(ChuneElevatedCard)
                                        .border(1.dp, ChuneCardBorder, RoundedCornerShape(6.dp))
                                        .clickable(enabled = pitchSemitones < 6) {
                                            onPitchSemitonesChange(pitchSemitones + 1)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "VOCAL POCKET",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChuneTextSecondary,
                                modifier = Modifier
                                    .width(86.dp)
                                    .clickable { onBeatDuckingAmountChange(0.25f) }
                            )
                            Slider(
                                value = beatDuckingAmount.coerceIn(0f, 1f),
                                onValueChange = onBeatDuckingAmountChange,
                                valueRange = 0f..1f,
                                modifier = Modifier.weight(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = ChuneCyberYellow,
                                    activeTrackColor = ChuneCyberYellow,
                                    inactiveTrackColor = ChuneCardBorder
                                )
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (beatDuckingDb >= 0.25f) {
                                    String.format(Locale.US, "-%.1fdB", beatDuckingDb)
                                } else {
                                    "${(beatDuckingAmount * 100f).toInt()}%"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (beatDuckingDb >= 0.25f) ChuneCyberYellow else ChuneTextPrimary,
                                modifier = Modifier.width(44.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

fun formatDuration(seconds: Float): String {
    val totalSec = seconds.toInt().coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
