package com.chune.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chune.app.model.LivePitchTelemetry
import com.chune.app.ui.theme.ChuneBlack
import com.chune.app.ui.theme.ChuneCardBorder
import com.chune.app.ui.theme.ChuneCarbonSurface
import com.chune.app.ui.theme.ChuneCyberYellow
import com.chune.app.ui.theme.ChuneElevatedCard
import com.chune.app.ui.theme.ChuneNeonGreen
import com.chune.app.ui.theme.ChuneTextMuted
import com.chune.app.ui.theme.ChuneTextPrimary
import com.chune.app.ui.theme.ChuneTextSecondary
import java.util.Locale
import kotlin.math.abs

@Composable
fun PitchMeterVisualizer(
    telemetry: LivePitchTelemetry,
    pitchHistoryMidi: List<Float>,
    targetHistoryMidi: List<Float> = emptyList(),
    smoothedHistoryMidi: List<Float> = emptyList(),
    bypassAutoTune: Boolean,
    isProMode: Boolean = true,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(ChuneCarbonSurface)
            .border(1.dp, ChuneCardBorder, RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Live Input Level Meter Pill + Hot Headroom Guard (-1.2 dBFS)
            val normLevel = ((telemetry.inputLevelDb + 60f) / 54f).coerceIn(0f, 1f)
            val isPeakHot = telemetry.inputLevelDb >= -3.0f || telemetry.outputLevelDb >= -1.2f
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isPeakHot) "HOT!" else "IN",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isPeakHot) ChuneCyberYellow else ChuneTextSecondary
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(ChuneBlack)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(normLevel)
                            .height(7.dp)
                            .background(
                                Brush.horizontalGradient(
                                    if (isPeakHot) {
                                        listOf(ChuneCyberYellow, ChuneCyberYellow)
                                    } else {
                                        listOf(ChuneNeonGreen, ChuneCyberYellow)
                                    }
                                )
                            )
                    )
                }
            }

            // Right: Auto-Tune Lock Status Pill (+ Pro Gain-Staging Readout)
            val statusText = when {
                bypassAutoTune -> if (isProMode) "BYPASS • DRY VOICE" else "AUTO-TUNE OFF"
                telemetry.isVoiced -> if (isProMode && telemetry.deEsserReductionDb >= 0.8f) {
                    String.format(Locale.US, "LOCKED • DS -%.1f dB", telemetry.deEsserReductionDb)
                } else {
                    "IN TUNE • LOCKED"
                }
                else -> "READY • SING NOW"
            }
            val statusColor = when {
                bypassAutoTune -> ChuneCyberYellow
                telemetry.isVoiced -> ChuneNeonGreen
                else -> ChuneTextSecondary
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor
            )
        }

        Spacer(Modifier.height(6.dp))

        // Central Circular Note Lock Gauge + Cents Arc
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(152.dp)
        ) {
            Canvas(modifier = Modifier.size(152.dp)) {
                val strokeW = 10.dp.toPx()
                val pad = strokeW
                val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                val topLeft = Offset(pad, pad)

                // Background tuning gauge arc (150 deg -> 390 deg, total 240 deg)
                drawArc(
                    color = Color(0xFF1C261F),
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                // Center 12-o'clock "In-Tune" target tick
                drawArc(
                    color = ChuneNeonGreen.copy(alpha = 0.45f),
                    startAngle = 266f,
                    sweepAngle = 8f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW + 3.dp.toPx(), cap = StrokeCap.Butt)
                )

                if (telemetry.isVoiced) {
                    val clampedCents = telemetry.centsError.coerceIn(-50f, 50f)
                    val sweep = (clampedCents / 50f) * 110f
                    val inTune = abs(clampedCents) < 12f
                    val arcColor = if (inTune && !bypassAutoTune) ChuneNeonGreen else ChuneCyberYellow

                    // Active pitch correction arc from 270 deg (top center)
                    drawArc(
                        color = arcColor,
                        startAngle = 270f,
                        sweepAngle = if (abs(sweep) < 4f) 4f else sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = telemetry.targetNoteName,
                        style = MaterialTheme.typography.displayLarge,
                        color = if (telemetry.isVoiced) ChuneNeonGreen else ChuneTextMuted
                    )
                    if (telemetry.isVoiced && isProMode) {
                        Text(
                            text = telemetry.targetOctave.toString(),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = ChuneCyberYellow,
                            modifier = Modifier.padding(bottom = 8.dp, start = 2.dp)
                        )
                    }
                }
                val subLabel = if (telemetry.isVoiced) {
                    if (isProMode) {
                        val sign = if (telemetry.centsError >= 0f) "+" else ""
                        String.format(Locale.US, "%s%.0f ct • %.0f Hz", sign, telemetry.centsError, telemetry.detectedHz)
                    } else {
                        "Key: ${telemetry.activeKey.label} ${telemetry.activeScale.shortLabel}"
                    }
                } else {
                    "Sing into mic"
                }
                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (telemetry.isVoiced) ChuneTextPrimary else ChuneTextSecondary
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Live Scrolling Dual-Trace Pitch Contour Ribbon (Snapped Target Staircase + Sung Pitch Curve)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ChuneElevatedCard)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val midY = size.height * 0.5f
                drawLine(
                    color = ChuneCardBorder,
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.dp.toPx()
                )

                val validPoints = pitchHistoryMidi.filter { it > 20f }
                if (validPoints.isNotEmpty()) {
                    val centerMidi = kotlin.math.round(validPoints.average()).toFloat()
                    val spanSemitones = 5f // +/- 5 semitones vertical window
                    val halfSpanPx = size.height * 0.44f

                    // Subtle semitone staff guide lines (+/- 2 and +/- 4 semitones)
                    for (semiOffset in listOf(-4f, -2f, 2f, 4f)) {
                        val gy = midY - (semiOffset / spanSemitones) * halfSpanPx
                        drawLine(
                            color = ChuneCardBorder.copy(alpha = 0.45f),
                            start = Offset(0f, gy),
                            end = Offset(size.width, gy),
                            strokeWidth = 0.75.dp.toPx()
                        )
                    }

                    val count = pitchHistoryMidi.size.coerceAtLeast(2)

                    // 1. Snapped Auto-Tune Target Staircase (Neon Green step trace when Auto-Tune active)
                    if (!bypassAutoTune && targetHistoryMidi.size == pitchHistoryMidi.size) {
                        val targetPath = Path()
                        var prevX = 0f
                        var prevY = 0f
                        var targetStarted = false

                        targetHistoryMidi.forEachIndexed { idx, tMidi ->
                            val x = (idx.toFloat() / (count - 1).toFloat()) * size.width
                            if (tMidi > 20f) {
                                val norm = ((tMidi - centerMidi) / spanSemitones).coerceIn(-1f, 1f)
                                val y = midY - norm * halfSpanPx
                                if (!targetStarted) {
                                    targetPath.moveTo(x, y)
                                    targetStarted = true
                                } else {
                                    // Crisp horizontal step then vertical snap transition
                                    targetPath.lineTo(x, prevY)
                                    targetPath.lineTo(x, y)
                                }
                                prevX = x
                                prevY = y
                            } else {
                                targetStarted = false
                            }
                        }

                        drawPath(
                            path = targetPath,
                            color = ChuneNeonGreen.copy(alpha = if (isProMode) 0.42f else 0.88f),
                            style = Stroke(width = if (isProMode) 1.5.dp.toPx() else 2.4.dp.toPx(), cap = StrokeCap.Round)
                        )

                        // 1b. Pro Studio Output Trajectory (Retune Speed + Transition Glide + Vibrato Curve)
                        if (isProMode && smoothedHistoryMidi.size == pitchHistoryMidi.size) {
                            val smoothedPath = Path()
                            var smoothedStarted = false
                            smoothedHistoryMidi.forEachIndexed { idx, sMidi ->
                                val x = (idx.toFloat() / (count - 1).toFloat()) * size.width
                                if (sMidi > 20f) {
                                    val norm = ((sMidi - centerMidi) / spanSemitones).coerceIn(-1f, 1f)
                                    val y = midY - norm * halfSpanPx
                                    if (!smoothedStarted) {
                                        smoothedPath.moveTo(x, y)
                                        smoothedStarted = true
                                    } else {
                                        smoothedPath.lineTo(x, y)
                                    }
                                } else {
                                    smoothedStarted = false
                                }
                            }
                            drawPath(
                                path = smoothedPath,
                                color = ChuneNeonGreen,
                                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }

                    // 2. Raw Sung Input Pitch Curve (Cyber Yellow -> Neon Green depending on bypass)
                    val sungPath = Path()
                    var sungStarted = false
                    pitchHistoryMidi.forEachIndexed { idx, midi ->
                        val x = (idx.toFloat() / (count - 1).toFloat()) * size.width
                        if (midi > 20f) {
                            val norm = ((midi - centerMidi) / spanSemitones).coerceIn(-1f, 1f)
                            val y = midY - norm * halfSpanPx
                            if (!sungStarted) {
                                sungPath.moveTo(x, y)
                                sungStarted = true
                            } else {
                                sungPath.lineTo(x, y)
                            }
                        } else {
                            sungStarted = false
                        }
                    }

                    drawPath(
                        path = sungPath,
                        brush = Brush.horizontalGradient(
                            if (bypassAutoTune) {
                                listOf(ChuneCyberYellow, ChuneNeonGreen)
                            } else {
                                listOf(ChuneCyberYellow.copy(alpha = 0.72f), ChuneCyberYellow)
                            }
                        ),
                        style = Stroke(
                            width = if (bypassAutoTune) 2.4.dp.toPx() else 1.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    )
                }
            }
        }
    }
}
