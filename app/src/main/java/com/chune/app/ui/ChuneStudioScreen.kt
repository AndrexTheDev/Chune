package com.chune.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chune.app.model.BuiltInPresets
import com.chune.app.model.CustomUserPreset
import com.chune.app.model.ExportFormat
import com.chune.app.model.MusicalKey
import com.chune.app.model.MusicalScale
import com.chune.app.model.RecordedTake
import com.chune.app.model.VocalPresetUi
import com.chune.app.ui.components.BackingTrackDeck
import com.chune.app.ui.components.PitchMeterVisualizer
import com.chune.app.ui.components.TakesBottomSheet
import com.chune.app.ui.components.formatDuration
import com.chune.app.ui.theme.ChuneBlack
import com.chune.app.ui.theme.ChuneCardBorder
import com.chune.app.ui.theme.ChuneCarbonSurface
import com.chune.app.ui.theme.ChuneCyberYellow
import com.chune.app.ui.theme.ChuneElevatedCard
import com.chune.app.ui.theme.ChuneGreenGlow
import com.chune.app.ui.theme.ChuneNeonGreen
import com.chune.app.ui.theme.ChuneTextMuted
import com.chune.app.ui.theme.ChuneTextPrimary
import com.chune.app.ui.theme.ChuneTextSecondary
import com.chune.app.ui.theme.ChuneYellowGlow
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChuneStudioScreen(
    state: StudioUiState,
    onRequestMicPermission: () -> Unit,
    onSelectInputDevice: (Int) -> Unit,
    onInputTrimChange: (Float) -> Unit,
    onA4ReferenceChange: (Float) -> Unit,
    onManualBpmChange: (Float) -> Unit,
    onTapTempo: () -> Unit,
    onStartLatencyCalibration: () -> Unit,
    onResetLatencyCalibration: () -> Unit,
    onSelectPreset: (VocalPresetUi) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onSelectCustomPreset: (CustomUserPreset) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onToggleAutoKey: (Boolean) -> Unit,
    onSelectKey: (MusicalKey) -> Unit,
    onToggleScaleNoteBypass: (MusicalKey) -> Unit,
    onSelectScale: (MusicalScale) -> Unit,
    onRetuneSpeedChange: (Float) -> Unit,
    onReverbMixChange: (Float) -> Unit,
    onHarmonyMixChange: (Float) -> Unit,
    onFormantSemitonesChange: (Float) -> Unit,
    onVocalVolumeChange: (Float) -> Unit,
    onToggleDenoiser: () -> Unit,
    onToggleLyricsPad: () -> Unit,
    onLyricsTextChange: (String) -> Unit,
    onClearOverdub: () -> Unit,
    onToggleBypass: () -> Unit,
    onToggleLiveMonitor: () -> Unit,
    onToggleCountIn: () -> Unit,
    onPickInstrumental: () -> Unit,
    onToggleInstrumentalPlay: () -> Unit,
    onToggleInstrumentalLoop: () -> Unit,
    onCycleAbLoop: () -> Unit,
    onSeekInstrumental: (Float) -> Unit,
    onInstrumentalVolumeChange: (Float) -> Unit,
    onClearInstrumental: () -> Unit,
    onToggleRecord: () -> Unit,
    onOpenTakes: () -> Unit,
    onDismissTakes: () -> Unit,
    onPlayTake: (RecordedTake) -> Unit,
    onPlayDryTake: (RecordedTake) -> Unit,
    onRetuneTakeLiveChain: (RecordedTake, Boolean, Boolean, Boolean) -> Unit,
    onRetuneTake: (RecordedTake, VocalPresetUi, Boolean, Boolean, Boolean) -> Unit,
    onRetuneTakeCustom: (RecordedTake, CustomUserPreset, Boolean, Boolean, Boolean) -> Unit,
    onToggleOverdubTake: (RecordedTake) -> Unit,
    onDuplicateTake: (RecordedTake) -> Unit,
    onExportTake: (RecordedTake, ExportFormat) -> Unit,
    onRenameTake: (RecordedTake, String) -> Unit,
    onDeleteTake: (RecordedTake) -> Unit
) {
    val verticalScroll = rememberScrollState()
    var showMicSelectorMenu by remember { mutableStateOf(false) }
    var showScaleMenu by remember { mutableStateOf(false) }
    var showCalibrationDialog by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var customPresetNameDraft by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ChuneBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(verticalScroll)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            // =========================================================================
            // 1. TOP STUDIO HEADER BAR (CHUNE Brand + Hardware Route Badge + Takes Pill)
            // =========================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ChuneElevatedCard)
                            .border(1.5.dp, ChuneNeonGreen, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = "Chune Logo",
                            tint = ChuneNeonGreen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "CHUNE",
                            style = MaterialTheme.typography.headlineMedium,
                            color = ChuneNeonGreen
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "REAL-TIME AUTO-TUNE • %.0f ms",
                                state.telemetry.latencyMs.coerceIn(3f, 65f)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Collapsible Lyrics Pad Toggle Pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (state.showLyricsPad) ChuneGreenGlow else ChuneCarbonSurface)
                            .border(
                                1.dp,
                                if (state.showLyricsPad) ChuneNeonGreen else ChuneCardBorder,
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { onToggleLyricsPad() }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.EditNote,
                            contentDescription = "Lyrics Pad",
                            tint = ChuneNeonGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "LYRICS",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.showLyricsPad) ChuneNeonGreen else ChuneTextPrimary
                        )
                    }

                    // Saved Takes Button
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(ChuneCarbonSurface)
                            .border(1.dp, ChuneCardBorder, RoundedCornerShape(20.dp))
                            .clickable { onOpenTakes() }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Album,
                            contentDescription = "Saved Takes",
                            tint = ChuneCyberYellow,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "TAKES (${state.savedTakes.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextPrimary
                        )
                    }
                }
            }

            // =========================================================================
            // 2. HARDWARE MICROPHONE & HEADPHONE STATUS STRIP
            // =========================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Active Microphone Pill (Tap to switch if multiple inputs e.g. USB + Phone Mic)
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (state.route.isExternalUsbMic) ChuneGreenGlow else ChuneCarbonSurface)
                            .border(
                                width = 1.dp,
                                color = if (state.route.isExternalUsbMic) ChuneNeonGreen else ChuneCardBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                if (state.route.availableInputs.size > 1) {
                                    showMicSelectorMenu = true
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (state.route.isExternalUsbMic) Icons.Default.Usb else Icons.Default.Mic,
                            contentDescription = "Microphone Input",
                            tint = ChuneNeonGreen,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = state.route.micProfile.badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextPrimary,
                            maxLines = 1
                        )
                    }

                    DropdownMenu(
                        expanded = showMicSelectorMenu,
                        onDismissRequest = { showMicSelectorMenu = false },
                        modifier = Modifier.background(ChuneElevatedCard)
                    ) {
                        state.route.availableInputs.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.displayName,
                                        color = if (option.deviceId == state.route.inputDeviceId) {
                                            ChuneNeonGreen
                                        } else {
                                            ChuneTextPrimary
                                        }
                                    )
                                },
                                onClick = {
                                    showMicSelectorMenu = false
                                    onSelectInputDevice(option.deviceId)
                                }
                            )
                        }
                    }
                }

                // Headphone / Output Status Badge
                val hpConnected = state.route.hasHeadphonesConnected
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (hpConnected) ChuneCarbonSurface else ChuneYellowGlow)
                        .border(
                            width = 1.dp,
                            color = if (hpConnected) ChuneCardBorder else ChuneCyberYellow,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = "Headphones",
                        tint = if (hpConnected) ChuneNeonGreen else ChuneCyberYellow,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = when {
                            hpConnected && state.route.isBluetoothOutput -> "BT AUDIO"
                            hpConnected -> "HEADPHONES OK"
                            else -> "NO HEADPHONES"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hpConnected) ChuneNeonGreen else ChuneCyberYellow
                    )
                }

                // Studio Sync & Mic Trim Calibration Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (state.telemetry.isCalibratingLatency) ChuneGreenGlow else ChuneCarbonSurface)
                        .border(
                            width = 1.dp,
                            color = if (state.telemetry.isCalibratingLatency) ChuneNeonGreen else ChuneCardBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { showCalibrationDialog = true }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Calibrate Latency & Mic Trim",
                        tint = ChuneNeonGreen,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (kotlin.math.abs(state.a4ReferenceHz - 440f) >= 0.5f) {
                            String.format(Locale.US, "%.0fms•%.0fHz", state.telemetry.roundTripCompMs, state.a4ReferenceHz)
                        } else {
                            String.format(Locale.US, "%.0fms", state.telemetry.roundTripCompMs)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneTextPrimary
                    )
                }
            }

            // Transient Status Toast Banner (e.g., Auto-Locked Song Key or Take Saved)
            AnimatedVisibility(
                visible = state.statusBannerMessage != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ChuneYellowGlow)
                        .border(1.dp, ChuneCyberYellow, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = state.statusBannerMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneCyberYellow
                    )
                }
            }

            // =========================================================================
            // 3. PERMISSION GATE OR MANDATORY PHONE-MIC HEADPHONE SAFETY CARD
            // =========================================================================
            if (!state.hasMicPermission) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ChuneElevatedCard)
                        .border(1.5.dp, ChuneCyberYellow, RoundedCornerShape(18.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        tint = ChuneCyberYellow,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Microphone Access Required",
                        style = MaterialTheme.typography.titleMedium,
                        color = ChuneTextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Enable microphone access so Chune can tune your voice in real time.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ChuneTextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onRequestMicPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ChuneNeonGreen,
                            contentColor = ChuneBlack
                        )
                    ) {
                        Text("Enable Microphone & Sing", fontWeight = FontWeight.Bold)
                    }
                }
            } else if (state.route.requiresHeadphonePrompt) {
                // Mandatory Headphone Requirement Card when singing on Built-in Phone Mic!
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ChuneElevatedCard)
                        .border(1.5.dp, ChuneCyberYellow, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = "Connect Headphones",
                            tint = ChuneCyberYellow,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Connect Headphones to Sing",
                            style = MaterialTheme.typography.titleMedium,
                            color = ChuneCyberYellow
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Phone Microphone is active. Headphones are required to prevent speaker feedback loops — or plug in an external USB microphone. Live Auto-Tune starts automatically as soon as headphones are connected!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ChuneTextPrimary,
                        textAlign = TextAlign.Center
                    )
                }
            } else if (state.route.isBluetoothOutput) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ChuneCarbonSurface)
                        .border(1.dp, ChuneCyberYellow.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "Tip: Wired or USB-C headphones give instant (<10 ms) vocal monitoring. Bluetooth adds wireless delay.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ChuneCyberYellow
                    )
                }
            }

            // =========================================================================
            // 3B. ACTIVE OVERDUB LAYER BANNER + COLLAPSIBLE LYRICS PAD
            // =========================================================================
            if (state.activeOverdubTitle != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ChuneYellowGlow)
                        .border(1.dp, ChuneCyberYellow, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Layers,
                            contentDescription = "Overdub Active",
                            tint = ChuneCyberYellow,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "OVERDUB LAYER: ${state.activeOverdubTitle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneCyberYellow,
                            maxLines = 1
                        )
                    }
                    IconButton(
                        onClick = onClearOverdub,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear Overdub",
                            tint = ChuneCyberYellow,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.showLyricsPad) {
                OutlinedTextField(
                    value = state.lyricsText,
                    onValueChange = onLyricsTextChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp),
                    placeholder = {
                        Text(
                            text = "Type or paste your song lyrics & vocal hook notes here (saved automatically)...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ChuneTextMuted
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ChuneTextPrimary),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ChuneNeonGreen,
                        unfocusedBorderColor = ChuneCardBorder,
                        focusedContainerColor = ChuneCarbonSurface,
                        unfocusedContainerColor = ChuneCarbonSurface,
                        cursorColor = ChuneNeonGreen
                    )
                )
            }

            // =========================================================================
            // 4. CENTRAL LIVE PITCH VISUALIZER & NOTE RING
            // =========================================================================
            PitchMeterVisualizer(
                telemetry = state.telemetry,
                pitchHistoryMidi = state.pitchHistoryMidi,
                targetHistoryMidi = state.targetHistoryMidi,
                bypassAutoTune = state.bypassAutoTune
            )

            // =========================================================================
            // 5. AUTOMATIC / MANUAL KEY & SCALE BAR
            // =========================================================================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ChuneCarbonSurface)
                    .border(1.dp, ChuneCardBorder, RoundedCornerShape(18.dp))
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // AUTO-KEY Toggle Pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (state.autoKeyEnabled) ChuneNeonGreen else ChuneElevatedCard)
                            .border(
                                1.dp,
                                if (state.autoKeyEnabled) ChuneNeonGreen else ChuneCardBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onToggleAutoKey(!state.autoKeyEnabled) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoFixHigh,
                            contentDescription = "Auto Key",
                            tint = if (state.autoKeyEnabled) ChuneBlack else ChuneNeonGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (state.autoKeyEnabled) "AUTO-KEY ON" else "MANUAL KEY",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.autoKeyEnabled) ChuneBlack else ChuneTextPrimary
                        )
                    }

                    // Scale Selector Dropdown Pill
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(ChuneElevatedCard)
                                .border(1.dp, ChuneCyberYellow.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .clickable { showScaleMenu = true }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SCALE: ${state.selectedScale.shortLabel.uppercase(Locale.US)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChuneCyberYellow
                            )
                        }

                        DropdownMenu(
                            expanded = showScaleMenu,
                            onDismissRequest = { showScaleMenu = false },
                            modifier = Modifier.background(ChuneElevatedCard)
                        ) {
                            MusicalScale.entries.forEach { scale ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = scale.label,
                                            color = if (scale == state.selectedScale) {
                                                ChuneNeonGreen
                                            } else {
                                                ChuneTextPrimary
                                            }
                                        )
                                    },
                                    onClick = {
                                        showScaleMenu = false
                                        onSelectScale(scale)
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(9.dp))

                // 12 Root Key Pills (C .. B) — Tap = Root Key, Long-Press = Toggle Note in Scale!
                val effMask = state.telemetry.effectivePitchClassMask
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MusicalKey.entries.forEach { key ->
                        val isRoot = key == state.selectedKey
                        val inScale = ((effMask shr key.pitchClass) and 1) != 0
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        isRoot -> ChuneNeonGreen
                                        inScale -> ChuneElevatedCard
                                        else -> ChuneBlack
                                    }
                                )
                                .border(
                                    width = 1.dp,
                                    color = when {
                                        isRoot -> ChuneNeonGreen
                                        inScale && state.customNoteMask != 0 -> ChuneCyberYellow.copy(alpha = 0.7f)
                                        inScale -> ChuneCardBorder
                                        else -> ChuneCardBorder.copy(alpha = 0.35f)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .combinedClickable(
                                    onClick = { onSelectKey(key) },
                                    onLongClick = { onToggleScaleNoteBypass(key) }
                                )
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = key.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isRoot -> ChuneBlack
                                    inScale -> ChuneTextPrimary
                                    else -> ChuneTextMuted
                                }
                            )
                        }
                    }
                }
            }

            // =========================================================================
            // 6. MAIN GENRE PRESETS ("HAUPTPRESETS") + MACRO SLIDERS
            // =========================================================================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ChuneCarbonSurface)
                    .border(1.dp, ChuneCardBorder, RoundedCornerShape(18.dp))
                    .padding(vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "VOCAL PRESETS (${BuiltInPresets.all.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneTextSecondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .border(1.dp, ChuneCardBorder, RoundedCornerShape(6.dp))
                                .clickable {
                                    customPresetNameDraft = "My ${state.selectedPreset.title}"
                                    showSavePresetDialog = true
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.BookmarkAdd,
                                contentDescription = "Save Custom Preset",
                                tint = ChuneCyberYellow,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "SAVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChuneCyberYellow
                            )
                        }
                        Text(
                            text = if (state.denoiserEnabled) "DENOISE ON" else "DENOISE OFF",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.denoiserEnabled) ChuneNeonGreen else ChuneTextMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onToggleDenoiser() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Text(
                            text = if (state.bypassAutoTune) "TAP TO TUNE" else "TUNE ACTIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.bypassAutoTune) ChuneCyberYellow else ChuneNeonGreen,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onToggleBypass() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.customPresets, key = { it.id }) { custom ->
                        val isActive = state.activeCustomPresetId == custom.id
                        Column(
                            modifier = Modifier
                                .width(146.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isActive) ChuneElevatedCard else ChuneBlack)
                                .border(
                                    width = if (isActive) 1.8.dp else 1.dp,
                                    color = if (isActive) ChuneCyberYellow else ChuneCardBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectCustomPreset(custom) }
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "CUSTOM • USER",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ChuneCyberYellow
                                )
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Delete Custom Preset",
                                    tint = ChuneTextMuted,
                                    modifier = Modifier
                                        .size(13.dp)
                                        .clickable { onDeleteCustomPreset(custom.id) }
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = custom.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isActive) ChuneCyberYellow else ChuneTextPrimary,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "${custom.retuneSpeedMs.toInt()} ms • ${(custom.harmonyMix * 100f).toInt()}% Harm",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChuneTextSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    items(BuiltInPresets.all, key = { it.nativeOrdinal }) { preset ->
                        val selected = state.activeCustomPresetId == null &&
                            preset.nativeOrdinal == state.selectedPreset.nativeOrdinal
                        Column(
                            modifier = Modifier
                                .width(146.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) ChuneElevatedCard else ChuneBlack)
                                .border(
                                    width = if (selected) 1.8.dp else 1.dp,
                                    color = if (selected) ChuneNeonGreen else ChuneCardBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectPreset(preset) }
                                .padding(12.dp)
                        ) {
                            Text(
                                text = preset.genreTag,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) ChuneCyberYellow else ChuneTextMuted,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = preset.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) ChuneNeonGreen else ChuneTextPrimary
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = if (preset.defaultRetuneMs <= 0.5f) "0 ms Hard Snap" else "${preset.defaultRetuneMs.toInt()} ms Retune",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChuneTextSecondary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Fine-Tune Macro Sliders: Retune Speed & Studio Reverb Space
                Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "RETUNE",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary,
                            modifier = Modifier
                                .width(62.dp)
                                .clickable {
                                    onRetuneSpeedChange(state.selectedPreset.defaultRetuneMs)
                                }
                        )
                        Slider(
                            value = state.retuneSpeedMs,
                            onValueChange = onRetuneSpeedChange,
                            valueRange = 0f..120f,
                            modifier = Modifier.weight(1f).height(26.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = ChuneNeonGreen,
                                activeTrackColor = ChuneNeonGreen,
                                inactiveTrackColor = ChuneElevatedCard
                            )
                        )
                        Text(
                            text = if (state.retuneSpeedMs < 1f) "0 ms" else "${state.retuneSpeedMs.toInt()} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneNeonGreen,
                            modifier = Modifier.width(46.dp),
                            textAlign = TextAlign.End
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SPACE FX",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary,
                            modifier = Modifier
                                .width(62.dp)
                                .clickable {
                                    onReverbMixChange(state.selectedPreset.defaultReverbMix)
                                }
                        )
                        Slider(
                            value = state.reverbMix,
                            onValueChange = onReverbMixChange,
                            valueRange = 0f..0.55f,
                            modifier = Modifier.weight(1f).height(26.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = ChuneCyberYellow,
                                activeTrackColor = ChuneCyberYellow,
                                inactiveTrackColor = ChuneElevatedCard
                            )
                        )
                        Text(
                            text = "${((state.reverbMix / 0.55f) * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneCyberYellow,
                            modifier = Modifier.width(46.dp),
                            textAlign = TextAlign.End
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "HARMONY",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary,
                            modifier = Modifier
                                .width(62.dp)
                                .clickable {
                                    onHarmonyMixChange(state.selectedPreset.defaultHarmonyMix)
                                }
                        )
                        Slider(
                            value = state.harmonyMix,
                            onValueChange = onHarmonyMixChange,
                            valueRange = 0f..0.55f,
                            modifier = Modifier.weight(1f).height(26.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = ChuneNeonGreen,
                                activeTrackColor = ChuneCyberYellow,
                                inactiveTrackColor = ChuneElevatedCard
                            )
                        )
                        Text(
                            text = "${((state.harmonyMix / 0.55f) * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneNeonGreen,
                            modifier = Modifier.width(46.dp),
                            textAlign = TextAlign.End
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "THROAT",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary,
                            modifier = Modifier
                                .width(62.dp)
                                .clickable {
                                    onFormantSemitonesChange(state.selectedPreset.defaultFormantSemitones)
                                }
                        )
                        Slider(
                            value = state.formantSemitones,
                            onValueChange = onFormantSemitonesChange,
                            valueRange = -4.0f..4.0f,
                            modifier = Modifier.weight(1f).height(26.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = ChuneCyberYellow,
                                activeTrackColor = ChuneNeonGreen,
                                inactiveTrackColor = ChuneElevatedCard
                            )
                        )
                        Text(
                            text = if (kotlin.math.abs(state.formantSemitones) < 0.05f) {
                                "0.0st"
                            } else {
                                String.format(Locale.US, "%+.1fst", state.formantSemitones)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneCyberYellow,
                            modifier = Modifier.width(46.dp),
                            textAlign = TextAlign.End
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VOCAL",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary,
                            modifier = Modifier
                                .width(62.dp)
                                .clickable {
                                    onVocalVolumeChange(1.0f)
                                }
                        )
                        Slider(
                            value = state.vocalVolume,
                            onValueChange = onVocalVolumeChange,
                            valueRange = 0f..1.50f,
                            modifier = Modifier.weight(1f).height(26.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = ChuneNeonGreen,
                                activeTrackColor = ChuneNeonGreen,
                                inactiveTrackColor = ChuneElevatedCard
                            )
                        )
                        Text(
                            text = "${(state.vocalVolume * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneNeonGreen,
                            modifier = Modifier.width(46.dp),
                            textAlign = TextAlign.End
                        )
                    }
                }
            }

            // =========================================================================
            // 7. OPTIONAL INSTRUMENTAL BACKING TRACK DECK
            // =========================================================================
            BackingTrackDeck(
                track = state.instrumentalTrack,
                isDecoding = state.isDecodingInstrumental,
                isPlaying = state.telemetry.backingPlaying,
                isLooping = state.telemetry.backingLooping,
                loopStart01 = state.loopMarkerStart01,
                loopEnd01 = state.loopMarkerEnd01,
                progress = state.telemetry.backingProgress,
                positionSec = state.telemetry.backingPositionSec,
                volume = state.instrumentalVolume,
                onPickInstrumental = onPickInstrumental,
                onTogglePlay = onToggleInstrumentalPlay,
                onToggleLoop = onToggleInstrumentalLoop,
                onCycleAbLoop = onCycleAbLoop,
                onSeek = onSeekInstrumental,
                onVolumeChange = onInstrumentalVolumeChange,
                onClearTrack = onClearInstrumental
            )

            // =========================================================================
            // 8. BOTTOM PRIMARY RECORD & LIVE MONITOR BAR
            // =========================================================================
            val canRecord = state.hasMicPermission && !state.route.requiresHeadphonePrompt
            val isRec = state.telemetry.isRecording
            val countBeat = state.telemetry.countInBeat

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(ChuneCarbonSurface)
                    .border(
                        width = 1.dp,
                        color = if (isRec) ChuneCyberYellow else ChuneCardBorder,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Live Ear Monitor / Hardware Direct Monitor Toggle
                    val directModeActive = !state.liveMonitorEnabled && canRecord
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                when {
                                    state.liveMonitorEnabled && canRecord -> ChuneGreenGlow
                                    directModeActive -> ChuneYellowGlow
                                    else -> ChuneElevatedCard
                                }
                            )
                            .border(
                                1.dp,
                                when {
                                    state.liveMonitorEnabled && canRecord -> ChuneNeonGreen
                                    directModeActive -> ChuneCyberYellow
                                    else -> ChuneCardBorder
                                },
                                RoundedCornerShape(14.dp)
                            )
                            .clickable(enabled = canRecord) { onToggleLiveMonitor() }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (state.liveMonitorEnabled && canRecord) Icons.Default.Headphones else Icons.Default.MicOff,
                            contentDescription = "Live Monitor",
                            tint = when {
                                state.liveMonitorEnabled && canRecord -> ChuneNeonGreen
                                directModeActive -> ChuneCyberYellow
                                else -> ChuneTextSecondary
                            },
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = when {
                                state.liveMonitorEnabled && canRecord -> "LIVE"
                                directModeActive -> "DIRECT"
                                else -> "MUTED"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                state.liveMonitorEnabled && canRecord -> ChuneNeonGreen
                                directModeActive -> ChuneCyberYellow
                                else -> ChuneTextSecondary
                            }
                        )
                    }

                    // 4-Beat Studio Count-In Toggle Pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (state.countInEnabled) ChuneYellowGlow else ChuneElevatedCard)
                            .border(
                                1.dp,
                                if (state.countInEnabled) ChuneCyberYellow else ChuneCardBorder,
                                RoundedCornerShape(14.dp)
                            )
                            .clickable(enabled = !isRec) { onToggleCountIn() }
                            .padding(horizontal = 9.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "4-Beat Count-In",
                            tint = if (state.countInEnabled) ChuneCyberYellow else ChuneTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "4B",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.countInEnabled) ChuneCyberYellow else ChuneTextSecondary
                        )
                    }
                }

                // Central Instant Record / Count-In / Stop Button
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            when {
                                !canRecord -> ChuneElevatedCard
                                isRec -> ChuneCyberYellow
                                else -> ChuneNeonGreen
                            }
                        )
                        .clickable(enabled = canRecord) { onToggleRecord() }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(ChuneBlack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isRec) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                            contentDescription = if (isRec) "Stop Recording" else "Start Recording",
                            tint = if (isRec) ChuneCyberYellow else ChuneNeonGreen,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            isRec && countBeat > 0 -> "COUNT $countBeat / 4"
                            isRec -> "STOP • ${formatDuration(state.telemetry.recordedDurationSec)}"
                            else -> "RECORD"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (canRecord) ChuneBlack else ChuneTextMuted
                    )
                }
            }
        }

        // Recorded Takes Bottom Sheet
        if (state.showTakesSheet) {
            val activeKeyLabel = if (state.autoKeyEnabled) {
                "${state.telemetry.activeKey.label} ${state.telemetry.activeScale.shortLabel}"
            } else {
                "${state.selectedKey.label} ${state.selectedScale.shortLabel}"
            }
            TakesBottomSheet(
                takes = state.savedTakes,
                customPresets = state.customPresets,
                studioKeyLabel = activeKeyLabel,
                hasInstrumentalLoaded = state.instrumentalTrack != null,
                playingTakeId = state.playingTakeId,
                playingDryStem = state.playingDryStem,
                overdubTakeId = state.activeOverdubTakeId,
                processingTakeId = state.processingTakeId,
                onDismiss = onDismissTakes,
                onTogglePlay = onPlayTake,
                onTogglePlayDry = onPlayDryTake,
                onRetuneWithLiveChain = onRetuneTakeLiveChain,
                onRetuneWithPreset = onRetuneTake,
                onRetuneWithCustomPreset = onRetuneTakeCustom,
                onToggleOverdubLayer = onToggleOverdubTake,
                onDuplicateTake = onDuplicateTake,
                onExportTake = onExportTake,
                onRename = onRenameTake,
                onDelete = onDeleteTake
            )
        }

        // Studio Latency Calibrator & Mic Preamp Trim Dialog
        if (showCalibrationDialog) {
            AlertDialog(
                onDismissRequest = { showCalibrationDialog = false },
                containerColor = ChuneCarbonSurface,
                title = {
                    Text(
                        text = "Studio Sync & Mic Trim",
                        style = MaterialTheme.typography.titleMedium,
                        color = ChuneNeonGreen
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Active Compensation: %.1f ms (%s → %s)",
                                state.telemetry.roundTripCompMs,
                                state.route.inputDeviceName,
                                state.route.outputDeviceName
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ChuneTextPrimary
                        )
                        Text(
                            text = "Hold your headphones near the active microphone and tap Calibrate to measure exact acoustic round-trip latency with a 1.15s chirp sweep (< 0.5 ms precision).",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onStartLatencyCalibration() },
                                enabled = !state.telemetry.isCalibratingLatency,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ChuneNeonGreen,
                                    contentColor = ChuneBlack
                                )
                            ) {
                                Text(
                                    text = if (state.telemetry.isCalibratingLatency) "CALIBRATING..." else "CHIRP CALIBRATE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(onClick = { onResetLatencyCalibration() }) {
                                Text(
                                    text = "AUTO HW",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChuneCyberYellow
                                )
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "MIC PREAMP TRIM",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChuneTextSecondary
                                )
                                Text(
                                    text = String.format(Locale.US, "%+.1f dB", state.inputTrimDb),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChuneNeonGreen
                                )
                            }
                            Slider(
                                value = state.inputTrimDb,
                                onValueChange = onInputTrimChange,
                                valueRange = -12f..18f,
                                colors = SliderDefaults.colors(
                                    thumbColor = ChuneNeonGreen,
                                    activeTrackColor = ChuneNeonGreen,
                                    inactiveTrackColor = ChuneElevatedCard
                                )
                            )
                        }

                        // v2.5: Concert Pitch Reference (A4 = 432 / 440 / 444 Hz)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "CONCERT PITCH (A4)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChuneTextSecondary
                                )
                                Text(
                                    text = String.format(Locale.US, "%.0f Hz", state.a4ReferenceHz),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChuneCyberYellow
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(432f, 440f, 444f).forEach { hz ->
                                    val selected = kotlin.math.abs(state.a4ReferenceHz - hz) < 0.6f
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) ChuneYellowGlow else ChuneElevatedCard)
                                            .border(
                                                1.dp,
                                                if (selected) ChuneCyberYellow else ChuneCardBorder,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { onA4ReferenceChange(hz) }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${hz.toInt()} Hz",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) ChuneCyberYellow else ChuneTextPrimary,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }

                        // v2.5: Tempo Sync & Tap BPM (Echo & 4-Beat Studio Count-In)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "STUDIO TEMPO (ECHO & 4B)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChuneTextSecondary
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${state.telemetry.detectedBpm.toInt()} BPM",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ChuneNeonGreen
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(ChuneGreenGlow)
                                            .border(1.dp, ChuneNeonGreen, RoundedCornerShape(8.dp))
                                            .clickable { onTapTempo() }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "TAP BPM",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChuneNeonGreen,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Slider(
                                value = state.telemetry.detectedBpm.coerceIn(65f, 190f),
                                onValueChange = onManualBpmChange,
                                valueRange = 65f..190f,
                                colors = SliderDefaults.colors(
                                    thumbColor = ChuneNeonGreen,
                                    activeTrackColor = ChuneCyberYellow,
                                    inactiveTrackColor = ChuneElevatedCard
                                )
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCalibrationDialog = false }) {
                        Text("DONE", color = ChuneNeonGreen)
                    }
                }
            )
        }

        // Save Custom User Preset Dialog
        if (showSavePresetDialog) {
            AlertDialog(
                onDismissRequest = { showSavePresetDialog = false },
                containerColor = ChuneCarbonSurface,
                title = {
                    Text(
                        text = "Save Custom Preset",
                        style = MaterialTheme.typography.titleMedium,
                        color = ChuneCyberYellow
                    )
                },
                text = {
                    OutlinedTextField(
                        value = customPresetNameDraft,
                        onValueChange = { customPresetNameDraft = it.take(22) },
                        singleLine = true,
                        label = { Text("Preset Name", color = ChuneTextSecondary) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChuneCyberYellow,
                            unfocusedBorderColor = ChuneCardBorder,
                            focusedTextColor = ChuneTextPrimary,
                            unfocusedTextColor = ChuneTextPrimary,
                            cursorColor = ChuneCyberYellow
                        )
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onSaveCustomPreset(customPresetNameDraft)
                            showSavePresetDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ChuneCyberYellow,
                            contentColor = ChuneBlack
                        )
                    ) {
                        Text("SAVE", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSavePresetDialog = false }) {
                        Text("CANCEL", color = ChuneTextSecondary)
                    }
                }
            )
        }
    }
}
