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
    bypassAutoTune: Boolean,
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
            // Left: Live Input Level Meter Pill
            val normLevel = ((telemetry.inputLevelDb + 60f) / 54f).coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "IN",
                    style = MaterialTheme.typography.labelSmall,
                    color = ChuneTextSecondary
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
                                    listOf(ChuneNeonGreen, ChuneCyberYellow)
                                )
                            )
                    )
                }
            }

            // Right: Auto-Tune Lock Status Pill
            val statusText = when {
                bypassAutoTune -> "BYPASS • DRY VOICE"
                telemetry.isVoiced -> "TUNING LOCKED"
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
                    if (telemetry.isVoiced) {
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
                    val sign = if (telemetry.centsError >= 0f) "+" else ""
                    String.format(Locale.US, "%s%.0f ct • %.0f Hz", sign, telemetry.centsError, telemetry.detectedHz)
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

        // Live Scrolling Pitch Contour Ribbon (Snapped Note Grid + Sung Pitch Trace)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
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
                    val centerMidi = validPoints.average().toFloat()
                    val spanSemitones = 6f // +/- 6 semitones vertical window
                    val path = Path()
                    var started = false
                    val count = pitchHistoryMidi.size.coerceAtLeast(2)

                    pitchHistoryMidi.forEachIndexed { idx, midi ->
                        val x = (idx.toFloat() / (count - 1).toFloat()) * size.width
                        if (midi > 20f) {
                            val norm = ((midi - centerMidi) / spanSemitones).coerceIn(-1f, 1f)
                            val y = midY - norm * (size.height * 0.42f)
                            if (!started) {
                                path.moveTo(x, y)
                                started = true
                            } else {
                                path.lineTo(x, y)
                            }
                        } else {
                            started = false
                        }
                    }

                    drawPath(
                        path = path,
                        brush = Brush.horizontalGradient(
                            listOf(ChuneCyberYellow, ChuneNeonGreen)
                        ),
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}
