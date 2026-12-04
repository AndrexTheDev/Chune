package com.chune.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chune.app.model.BuiltInPresets
import com.chune.app.model.CustomUserPreset
import com.chune.app.model.DelaySubdivisionUi
import com.chune.app.model.ExportFormat
import com.chune.app.model.HarmonyVoicingUi
import com.chune.app.model.MusicalKey
import com.chune.app.model.MusicalScale
import com.chune.app.model.RecordedTake
import com.chune.app.model.StudioViewMode
import com.chune.app.model.VocalPresetUi
import com.chune.app.ui.components.BackingTrackDeck
import com.chune.app.ui.components.PitchMeterVisualizer
import com.chune.app.ui.components.TakesBottomSheet
import com.chune.app.ui.components.formatDuration
import com.chune.app.ui.theme.ChuneBlack
import com.chune.app.ui.theme.ChuneCardBorder
import com.chune.app.ui.theme.ChuneCarbonSurface
import com.chune.app.ui.theme.ChuneChrome
import com.chune.app.ui.theme.ChuneElevatedCard
import com.chune.app.ui.theme.ChuneMagentaGlow
import com.chune.app.ui.theme.ChuneMagenta
import com.chune.app.ui.theme.ChuneTextMuted
import com.chune.app.ui.theme.ChuneTextPrimary
import com.chune.app.ui.theme.ChuneTextSecondary
import com.chune.app.ui.theme.ChuneChromeGlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChuneStudioScreen(
    state: StudioUiState,
    onSelectViewMode: (StudioViewMode) -> Unit,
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
    // Normal-View Perceptual Macros
    onSimpleTuneIntensityChange: (Float) -> Unit,
    onSimpleSpaceMacroChange: (Float) -> Unit,
    // Pro-View Studio Controls
    onRetuneSpeedChange: (Float) -> Unit,
    onFlexTuneChange: (Float) -> Unit,
    onHumanizeChange: (Float) -> Unit,
    onNoteStabilizerChange: (Float) -> Unit,
    onNoteTransitionChange: (Float) -> Unit,
    onVibratoDepthChange: (Float) -> Unit,
    onFormantSemitonesChange: (Float) -> Unit,
    onTransposeSemitonesChange: (Float) -> Unit,
    onReverbMixChange: (Float) -> Unit,
    onHarmonyMixChange: (Float) -> Unit,
    onHarmonyVoicingChange: (HarmonyVoicingUi) -> Unit,
    onSubOctaveMixChange: (Float) -> Unit,
    onDoublerMixChange: (Float) -> Unit,
    onDelayMixChange: (Float) -> Unit,
    onStereoWidthChange: (Float) -> Unit = {},
    onDelaySubdivisionChange: (DelaySubdivisionUi) -> Unit = {},
    onDeEsserStrengthChange: (Float) -> Unit,
    onDeEsserCrossoverChange: (Float) -> Unit = {},
    onPlosiveShieldStrengthChange: (Float) -> Unit = {},
    onTubeDriveChange: (Float) -> Unit = {},
    onBreathControlChange: (Float) -> Unit = {},
    onBeatDuckingAmountChange: (Float) -> Unit = {},
    onResetVocalCoachStats: () -> Unit = {},
    onNoiseGateThresholdChange: (Float) -> Unit,
    onVocalVolumeChange: (Float) -> Unit,
    onToggleDenoiser: () -> Unit,
    onDenoiserSuppressionChange: (Float) -> Unit = {},
    onToggleLyricsPad: () -> Unit,
    onLyricsTextChange: (String) -> Unit,
    onClearOverdub: () -> Unit,
    onToggleBypass: () -> Unit,
    onToggleLiveMonitor: () -> Unit,
    onToggleCountIn: () -> Unit,
    onToggleMetronome: () -> Unit,
    onToggleReferenceTone: () -> Unit,
    onPickInstrumental: () -> Unit,
    onToggleInstrumentalPlay: () -> Unit,
    onToggleInstrumentalLoop: () -> Unit,
    onCycleAbLoop: () -> Unit,
    onSeekInstrumental: (Float) -> Unit,
    onInstrumentalVolumeChange: (Float) -> Unit,
    onInstrumentalPitchSemitonesChange: (Int) -> Unit,
    onClearInstrumental: () -> Unit,
    onToggleRecord: () -> Unit,
    onOpenTakes: () -> Unit,
    onDismissTakes: () -> Unit,
    onPlayTake: (RecordedTake) -> Unit,
    onPlayDryTake: (RecordedTake) -> Unit,
    onRetuneTakeLiveChain: (RecordedTake, Boolean, Boolean, Boolean) -> Unit,
    onRetuneTake: (RecordedTake, VocalPresetUi, Boolean, Boolean, Boolean) -> Unit,
    onRetuneTakeCustom: (RecordedTake, CustomUserPreset, Boolean, Boolean, Boolean) -> Unit,
    onLoadTakeChainToStudio: (RecordedTake) -> Unit,
    onToggleOverdubTake: (RecordedTake) -> Unit,
    onDuplicateTake: (RecordedTake) -> Unit,
    onExportTake: (RecordedTake, ExportFormat) -> Unit,
    onRenameTake: (RecordedTake, String) -> Unit,
    onDeleteTake: (RecordedTake) -> Unit,
    onEditTake: (RecordedTake) -> Unit = {},
    onCloseVocalEditor: () -> Unit = {},
    onEditorChange: ((com.chune.app.model.VocalEditorProject) -> com.chune.app.model.VocalEditorProject) -> Unit = {},
    onUndoEditor: () -> Unit = {},
    onRedoEditor: () -> Unit = {},
    onToggleEditorPreview: (Long) -> Unit = {},
    onSeekEditorPreview: (Long) -> Unit = {},
    onExportEditorMixdown: () -> Unit = {}
) {
    val isProMode = state.viewMode == StudioViewMode.PRO
    val verticalScroll = rememberScrollState()
    var showMicSelectorMenu by remember { mutableStateOf(false) }
    var showScaleMenu by remember { mutableStateOf(false) }
    var showCalibrationDialog by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var customPresetNameDraft by remember { mutableStateOf("") }
    // Pro Console Tab: 0 = PITCH SURGERY, 1 = SPATIAL FX, 2 = MIC & GATE
    var activeProRackTab by remember { mutableIntStateOf(0) }

    state.editorHistory?.let { history ->
        VocalEditorScreen(
            history = history,
            viewMode = state.viewMode,
            instrumentalInfo = state.instrumentalTrack,
            previewLoading = state.editorPreviewLoading,
            previewPlaying = state.editorPreviewPlaying,
            previewPositionFrames = state.editorPreviewPositionFrames,
            onTogglePreview = onToggleEditorPreview,
            onSeekPreview = onSeekEditorPreview,
            exportLoading = state.editorExporting,
            onExportMixdown = onExportEditorMixdown,
            tuneIntensity = (1f - sqrt(state.retuneSpeedMs.coerceIn(0f, 95f) / 95f)).coerceIn(0f, 1f),
            spaceIntensity = (state.reverbMix / 0.48f).coerceIn(0f, 1f),
            denoiseIntensity = state.denoiserSuppressionAmount,
            vocalLevel = state.vocalVolume,
            onTuneChange = onSimpleTuneIntensityChange,
            onSpaceChange = onSimpleSpaceMacroChange,
            onDenoiseChange = onDenoiserSuppressionChange,
            onVocalLevelChange = onVocalVolumeChange,
            onProjectChange = onEditorChange,
            onUndo = onUndoEditor,
            onRedo = onRedoEditor,
            onClose = onCloseVocalEditor,
            onLoadInstrumental = onPickInstrumental
        )
        return
    }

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
            // 1. TOP STUDIO HEADER BAR (CHUNE Brand + NORMAL | PRO Switch + Lyrics/Takes)
            // =========================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(com.chune.app.R.drawable.chune_brand_logo),
                        contentDescription = "Chune logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, if (isProMode) ChuneChrome else ChuneMagenta,
                                RoundedCornerShape(10.dp))
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "CHUNE",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = ChuneMagenta
                        )
                        Text(
                            text = if (isProMode) {
                                String.format(
                                    Locale.US,
                                    "PRO DSP • %.0f ms",
                                    state.telemetry.latencyMs.coerceIn(3f, 65f)
                                )
                            } else {
                                "INSTANT AUTO-TUNE"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary
                        )
                    }
                }

                // Segmented NORMAL | PRO View Switcher
                StudioViewModeSegmentedToggle(
                    currentMode = state.viewMode,
                    onSelectMode = onSelectViewMode
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Collapsible Lyrics Pad Pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (state.showLyricsPad) ChuneMagentaGlow else ChuneCarbonSurface)
                            .border(
                                1.dp,
                                if (state.showLyricsPad) ChuneMagenta else ChuneCardBorder,
                                RoundedCornerShape(18.dp)
                            )
                            .clickable { onToggleLyricsPad() }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.EditNote,
                            contentDescription = "Lyrics Pad",
                            tint = ChuneMagenta,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Saved Takes Button
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(ChuneCarbonSurface)
                            .border(1.dp, ChuneCardBorder, RoundedCornerShape(18.dp))
                            .clickable { onOpenTakes() }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Album,
                            contentDescription = "Saved Takes",
                            tint = ChuneChrome,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${state.savedTakes.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = ChuneTextPrimary
                        )
                    }
                }
            }

            // =========================================================================
            // 2. HARDWARE ROUTE STRIP (Clean 1-line in NORMAL vs Full Sync Strip in PRO)
            // =========================================================================
            if (isProMode) {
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
                                .background(if (state.route.isExternalUsbMic) ChuneMagentaGlow else ChuneCarbonSurface)
                                .border(
                                    width = 1.dp,
                                    color = if (state.route.isExternalUsbMic) ChuneMagenta else ChuneCardBorder,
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
                                tint = ChuneMagenta,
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
                                                ChuneMagenta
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
                            .background(if (hpConnected) ChuneCarbonSurface else ChuneChromeGlow)
                            .border(
                                width = 1.dp,
                                color = if (hpConnected) ChuneCardBorder else ChuneChrome,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = "Headphones",
                            tint = if (hpConnected) ChuneMagenta else ChuneChrome,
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
                            color = if (hpConnected) ChuneMagenta else ChuneChrome
                        )
                    }

                    // Studio Sync & Mic Trim Calibration Pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (state.telemetry.isCalibratingLatency) ChuneMagentaGlow else ChuneCarbonSurface)
                            .border(
                                width = 1.dp,
                                color = if (state.telemetry.isCalibratingLatency) ChuneMagenta else ChuneCardBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { showCalibrationDialog = true }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Calibrate Latency & Mic Trim",
                            tint = ChuneMagenta,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (abs(state.a4ReferenceHz - 440f) >= 0.5f) {
                                String.format(
                                    Locale.US,
                                    "%.0fms•%.0fHz",
                                    state.telemetry.roundTripCompMs,
                                    state.a4ReferenceHz
                                )
                            } else {
                                String.format(Locale.US, "%.0fms", state.telemetry.roundTripCompMs)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextPrimary
                        )
                    }
                }
            }

            // Transient Status Toast Banner (e.g., View Mode Switch, Auto-Locked Song Key, or Take Saved)
            AnimatedVisibility(
                visible = state.statusBannerMessage != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ChuneChromeGlow)
                        .border(1.dp, ChuneChrome, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = state.statusBannerMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneChrome
                    )
                }
            }

            // =========================================================================
            // 3. SAFETY ONBOARDING CARDS (Mic Permission / Feedback-Free Headphone Guard)
            // =========================================================================
            if (!state.hasMicPermission) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ChuneElevatedCard)
                        .border(1.5.dp, ChuneChrome, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.MicOff,
                        contentDescription = null,
                        tint = ChuneChrome,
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
                            containerColor = ChuneMagenta,
                            contentColor = ChuneBlack
                        )
                    ) {
                        Text("Enable Microphone & Sing", fontWeight = FontWeight.Bold)
                    }
                }
            } else if (state.route.requiresHeadphonePrompt) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ChuneElevatedCard)
                        .border(1.5.dp, ChuneChrome, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = "Connect Headphones",
                            tint = ChuneChrome,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Plug In Headphones to Sing",
                            style = MaterialTheme.typography.titleMedium,
                            color = ChuneChrome
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Headphones prevent speaker feedback loops so you can hear your Auto-Tuned voice live! Singing unlocks automatically as soon as headphones or a USB mic are connected.",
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
                        .border(1.dp, ChuneChrome.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "Tip: Wired or USB-C headphones give instant (<10 ms) vocal monitoring. Bluetooth adds wireless delay.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ChuneChrome
                    )
                }
            }

            // =========================================================================
            // 3B. ACTIVE OVERDUB LAYER BANNER + COLLAPSIBLE LYRICS PAD
            // =========================================================================
            if (isProMode && state.activeOverdubTitle != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ChuneChromeGlow)
                        .border(1.dp, ChuneChrome, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Layers,
                            contentDescription = "Overdub Active",
                            tint = ChuneChrome,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "OVERDUB LAYER: ${state.activeOverdubTitle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneChrome,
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
                            tint = ChuneChrome,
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
                        focusedBorderColor = ChuneMagenta,
                        unfocusedBorderColor = ChuneCardBorder,
                        focusedContainerColor = ChuneCarbonSurface,
                        unfocusedContainerColor = ChuneCarbonSurface,
                        cursorColor = ChuneMagenta
                    )
                )
            }

            // =========================================================================
            // 4. CENTRAL LIVE PITCH VISUALIZER & NOTE RING (Adapts to NORMAL vs PRO)
            // =========================================================================
            PitchMeterVisualizer(
                telemetry = state.telemetry,
                pitchHistoryMidi = state.pitchHistoryMidi,
                targetHistoryMidi = state.targetHistoryMidi,
                smoothedHistoryMidi = state.smoothedHistoryMidi,
                bypassAutoTune = state.bypassAutoTune,
                isProMode = isProMode
            )

            // v4.5 Pro Live Vocal Coach Intonation Accuracy & Sung Vocal Range Bar
            if (isProMode && state.sessionVoicedFrames >= 8) {
                val lowNote = if (state.sessionLowestMidi > 0) {
                    "${MusicalKey.fromPitchClass(state.sessionLowestMidi).label}${(state.sessionLowestMidi / 12) - 1}"
                } else "—"
                val highNote = if (state.sessionHighestMidi > 0) {
                    "${MusicalKey.fromPitchClass(state.sessionHighestMidi).label}${(state.sessionHighestMidi / 12) - 1}"
                } else "—"
                val accColor = when {
                    state.sessionPitchAccuracyPct >= 75 -> ChuneMagenta
                    state.sessionPitchAccuracyPct >= 48 -> ChuneChrome
                    else -> ChuneTextPrimary
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ChuneCarbonSurface)
                        .border(1.dp, ChuneCardBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "IN-KEY: ${state.sessionPitchAccuracyPct}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accColor
                        )
                        Text(
                            text = "RANGE: $lowNote – $highNote",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary
                        )
                    }
                    Text(
                        text = "RESET",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = ChuneChrome,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(ChuneElevatedCard)
                            .clickable { onResetVocalCoachStats() }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // =========================================================================
            // 5 & 6. VIEW-SPECIFIC WORKFLOW: NORMAL (Layperson) vs PRO (Studio Console)
            // =========================================================================
            AnimatedContent(
                targetState = isProMode,
                transitionSpec = {
                    (fadeIn() + slideInVertically(initialOffsetY = { it / 28 })) togetherWith
                        (fadeOut() + slideOutVertically(targetOffsetY = { -it / 28 }))
                },
                label = "NORMAL / PRO fade-through"
            ) { showProControls ->
            if (!showProControls) {
                NormalBeginnerStudioSection(
                    state = state,
                    onToggleAutoKey = onToggleAutoKey,
                    onSelectPreset = onSelectPreset,
                    onToggleBypass = onToggleBypass,
                    onSimpleTuneIntensityChange = onSimpleTuneIntensityChange,
                    onSimpleSpaceMacroChange = onSimpleSpaceMacroChange,
                    onVocalVolumeChange = onVocalVolumeChange
                )
            } else {
                ProEngineerStudioSection(
                    state = state,
                    activeProRackTab = activeProRackTab,
                    onSelectProRackTab = { activeProRackTab = it },
                    showScaleMenu = showScaleMenu,
                    onShowScaleMenuChange = { showScaleMenu = it },
                    onOpenSaveCustomPreset = {
                        customPresetNameDraft = "My ${state.selectedPreset.title}"
                        showSavePresetDialog = true
                    },
                    onToggleAutoKey = onToggleAutoKey,
                    onSelectKey = onSelectKey,
                    onToggleScaleNoteBypass = onToggleScaleNoteBypass,
                    onSelectScale = onSelectScale,
                    onToggleReferenceTone = onToggleReferenceTone,
                    onSelectPreset = onSelectPreset,
                    onSelectCustomPreset = onSelectCustomPreset,
                    onDeleteCustomPreset = onDeleteCustomPreset,
                    onToggleDenoiser = onToggleDenoiser,
                    onDenoiserSuppressionChange = onDenoiserSuppressionChange,
                    onToggleBypass = onToggleBypass,
                    onRetuneSpeedChange = onRetuneSpeedChange,
                    onFlexTuneChange = onFlexTuneChange,
                    onHumanizeChange = onHumanizeChange,
                    onNoteStabilizerChange = onNoteStabilizerChange,
                    onNoteTransitionChange = onNoteTransitionChange,
                    onVibratoDepthChange = onVibratoDepthChange,
                    onFormantSemitonesChange = onFormantSemitonesChange,
                    onTransposeSemitonesChange = onTransposeSemitonesChange,
                    onReverbMixChange = onReverbMixChange,
                    onHarmonyMixChange = onHarmonyMixChange,
                    onHarmonyVoicingChange = onHarmonyVoicingChange,
                    onSubOctaveMixChange = onSubOctaveMixChange,
                    onDoublerMixChange = onDoublerMixChange,
                    onDelayMixChange = onDelayMixChange,
                    onStereoWidthChange = onStereoWidthChange,
                    onDelaySubdivisionChange = onDelaySubdivisionChange,
                    onDeEsserStrengthChange = onDeEsserStrengthChange,
                    onDeEsserCrossoverChange = onDeEsserCrossoverChange,
                    onPlosiveShieldStrengthChange = onPlosiveShieldStrengthChange,
                    onTubeDriveChange = onTubeDriveChange,
                    onBreathControlChange = onBreathControlChange,
                    onNoiseGateThresholdChange = onNoiseGateThresholdChange,
                    onVocalVolumeChange = onVocalVolumeChange
                )
            }
            }

            // =========================================================================
            // 7. INSTRUMENTAL BACKING TRACK DECK (Clean in Normal, A–B Section Loop in Pro)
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
                pitchSemitones = state.instrumentalPitchSemitones,
                beatDuckingAmount = state.beatDuckingAmount,
                beatDuckingDb = state.telemetry.beatDuckingDb,
                isProMode = isProMode,
                onPickInstrumental = onPickInstrumental,
                onTogglePlay = onToggleInstrumentalPlay,
                onToggleLoop = onToggleInstrumentalLoop,
                onCycleAbLoop = onCycleAbLoop,
                onSeek = onSeekInstrumental,
                onVolumeChange = onInstrumentalVolumeChange,
                onPitchSemitonesChange = onInstrumentalPitchSemitonesChange,
                onBeatDuckingAmountChange = onBeatDuckingAmountChange,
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
                        color = if (isRec) ChuneChrome else ChuneCardBorder,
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
                    val directModeActive = !state.liveMonitorEnabled && canRecord
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                when {
                                    state.liveMonitorEnabled && canRecord -> ChuneMagentaGlow
                                    directModeActive -> ChuneChromeGlow
                                    else -> ChuneElevatedCard
                                }
                            )
                            .border(
                                1.dp,
                                when {
                                    state.liveMonitorEnabled && canRecord -> ChuneMagenta
                                    directModeActive -> ChuneChrome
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
                                state.liveMonitorEnabled && canRecord -> ChuneMagenta
                                directModeActive -> ChuneChrome
                                else -> ChuneTextSecondary
                            },
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isProMode) {
                                when {
                                    state.liveMonitorEnabled && canRecord -> "LIVE"
                                    directModeActive -> "DIRECT"
                                    else -> "MUTED"
                                }
                            } else {
                                if (state.liveMonitorEnabled && canRecord) "HEAR VOICE: ON" else "HEAR VOICE: OFF"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                state.liveMonitorEnabled && canRecord -> ChuneMagenta
                                directModeActive -> ChuneChrome
                                else -> ChuneTextSecondary
                            }
                        )
                    }

                    // 4-Beat Studio Count-In Toggle Pill (Pro View only)
                    if (isProMode) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (state.countInEnabled) ChuneChromeGlow else ChuneElevatedCard)
                                .border(
                                    1.dp,
                                    if (state.countInEnabled) ChuneChrome else ChuneCardBorder,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable(enabled = !isRec) { onToggleCountIn() }
                                .padding(horizontal = 9.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = "4-Beat Count-In",
                                tint = if (state.countInEnabled) ChuneChrome else ChuneTextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "4B",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.countInEnabled) ChuneChrome else ChuneTextSecondary
                            )
                        }

                        // v4.3 Live BPM Metronome Click Pill (Ear-Monitor ONLY — never recorded into takes!)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (state.metronomeEnabled) ChuneMagentaGlow else ChuneElevatedCard)
                                .border(
                                    1.dp,
                                    if (state.metronomeEnabled) ChuneMagenta else ChuneCardBorder,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable(enabled = canRecord) { onToggleMetronome() }
                                .padding(horizontal = 9.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "CLICK",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (state.metronomeEnabled) FontWeight.Bold else FontWeight.Normal,
                                color = if (state.metronomeEnabled) ChuneMagenta else ChuneTextSecondary
                            )
                        }
                    }
                }

                // Central Instant Record / Count-In / Stop Button
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            when {
                                !canRecord -> ChuneElevatedCard
                                isRec -> ChuneChrome
                                else -> ChuneMagenta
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
                            tint = if (isRec) ChuneChrome else ChuneMagenta,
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

        // Recorded Takes Bottom Sheet (Adapts cleanly to Normal vs Pro Mode)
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
                isProMode = isProMode,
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
                onLoadChainToStudio = onLoadTakeChainToStudio,
                onToggleOverdubLayer = onToggleOverdubTake,
                onDuplicateTake = onDuplicateTake,
                onExportTake = onExportTake,
                onRename = onRenameTake,
                onDelete = onDeleteTake,
                onEdit = onEditTake
            )
        }

        // Studio Latency Calibrator & Mic Preamp Trim Dialog (Pro View)
        if (showCalibrationDialog) {
            AlertDialog(
                onDismissRequest = { showCalibrationDialog = false },
                containerColor = ChuneCarbonSurface,
                title = {
                    Text(
                        text = "Studio Sync & Mic Trim",
                        style = MaterialTheme.typography.titleMedium,
                        color = ChuneMagenta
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
                                    containerColor = ChuneMagenta,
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
                                    color = ChuneChrome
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
                                    color = ChuneMagenta
                                )
                            }
                            Slider(
                                value = state.inputTrimDb,
                                onValueChange = onInputTrimChange,
                                valueRange = -12f..18f,
                                colors = SliderDefaults.colors(
                                    thumbColor = ChuneMagenta,
                                    activeTrackColor = ChuneMagenta,
                                    inactiveTrackColor = ChuneElevatedCard
                                )
                            )
                        }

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
                                    color = ChuneChrome
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(432f, 440f, 444f).forEach { hz ->
                                    val selected = abs(state.a4ReferenceHz - hz) < 0.6f
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) ChuneChromeGlow else ChuneElevatedCard)
                                            .border(
                                                1.dp,
                                                if (selected) ChuneChrome else ChuneCardBorder,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { onA4ReferenceChange(hz) }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${hz.toInt()} Hz",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) ChuneChrome else ChuneTextPrimary,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }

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
                                        color = ChuneMagenta
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(ChuneMagentaGlow)
                                            .border(1.dp, ChuneMagenta, RoundedCornerShape(8.dp))
                                            .clickable { onTapTempo() }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "TAP BPM",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChuneMagenta,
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
                                    thumbColor = ChuneMagenta,
                                    activeTrackColor = ChuneChrome,
                                    inactiveTrackColor = ChuneElevatedCard
                                )
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCalibrationDialog = false }) {
                        Text("DONE", color = ChuneMagenta)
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
                        color = ChuneChrome
                    )
                },
                text = {
                    OutlinedTextField(
                        value = customPresetNameDraft,
                        onValueChange = { customPresetNameDraft = it.take(22) },
                        singleLine = true,
                        label = { Text("Preset Name", color = ChuneTextSecondary) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChuneChrome,
                            unfocusedBorderColor = ChuneCardBorder,
                            focusedTextColor = ChuneTextPrimary,
                            unfocusedTextColor = ChuneTextPrimary,
                            cursorColor = ChuneChrome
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
                            containerColor = ChuneChrome,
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

@Composable
private fun StudioViewModeSegmentedToggle(
    currentMode: StudioViewMode,
    onSelectMode: (StudioViewMode) -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(ChuneCarbonSurface)
            .border(1.dp, ChuneCardBorder, RoundedCornerShape(18.dp))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val normalActive = currentMode == StudioViewMode.NORMAL
        val proActive = currentMode == StudioViewMode.PRO

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(15.dp))
                .background(if (normalActive) ChuneMagenta else Color.Transparent)
                .clickable { onSelectMode(StudioViewMode.NORMAL) }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "NORMAL",
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (normalActive) ChuneBlack else ChuneTextSecondary
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(15.dp))
                .background(if (proActive) ChuneChrome else Color.Transparent)
                .clickable { onSelectMode(StudioViewMode.PRO) }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "PRO",
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (proActive) ChuneBlack else ChuneTextSecondary
            )
        }
    }
}

/**
 * **NORMAL VIEW (Layperson / Zero-Jargon Mode):**
 * Designed systematically so beginners can pick a vocal vibe, sing in tune automatically
 * via live Auto-Key, and shape their sound with 3 foolproof perceptual macro sliders
 * (`TUNE EFFECT`, `ECHO & SPACE`, `VOICE LEVEL`) without ever encountering confusing DSP jargon.
 */
@Composable
private fun NormalBeginnerStudioSection(
    state: StudioUiState,
    onToggleAutoKey: (Boolean) -> Unit,
    onSelectPreset: (VocalPresetUi) -> Unit,
    onToggleBypass: () -> Unit,
    onSimpleTuneIntensityChange: (Float) -> Unit,
    onSimpleSpaceMacroChange: (Float) -> Unit,
    onVocalVolumeChange: (Float) -> Unit
) {
    val tuneIntensity01 = (1f - sqrt((state.retuneSpeedMs / 95f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
    val spaceMacro01 = (state.reverbMix / 0.48f).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ChuneCarbonSurface)
            .border(1.dp, ChuneCardBorder, RoundedCornerShape(18.dp))
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header Row: Pick Your Sound + Smart Auto-Key Status + Tune On/Off
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CHOOSE YOUR VOCAL STYLE",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = ChuneTextPrimary
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.autoKeyEnabled) ChuneMagentaGlow else ChuneElevatedCard)
                        .border(
                            1.dp,
                            if (state.autoKeyEnabled) ChuneMagenta else ChuneCardBorder,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onToggleAutoKey(true) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoFixHigh,
                        contentDescription = "Smart Auto-Key",
                        tint = ChuneMagenta,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (state.autoKeyEnabled) {
                            "SMART KEY: ${state.telemetry.activeKey.label} ${state.telemetry.activeScale.shortLabel}"
                        } else {
                            "TAP FOR SMART KEY"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneMagenta
                    )
                }

                Text(
                    text = if (state.bypassAutoTune) "OFF" else "ON",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (state.bypassAutoTune) ChuneChrome else ChuneBlack,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.bypassAutoTune) ChuneElevatedCard else ChuneMagenta)
                        .clickable { onToggleBypass() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        // Clean Style Preset Carousel (Plain-Language Descriptions instead of ms/Hz)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(BuiltInPresets.all, key = { it.nativeOrdinal }) { preset ->
                val selected = state.activeCustomPresetId == null &&
                    preset.nativeOrdinal == state.selectedPreset.nativeOrdinal
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) ChuneElevatedCard else ChuneBlack)
                        .border(
                            width = if (selected) 1.8.dp else 1.dp,
                            color = if (selected) ChuneMagenta else ChuneCardBorder,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectPreset(preset) }
                        .padding(12.dp)
                ) {
                    Text(
                        text = preset.genreTag,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) ChuneChrome else ChuneTextMuted,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = preset.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) ChuneMagenta else ChuneTextPrimary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (preset.isHardSnap) "Bold Auto-Tune" else "Smooth & Natural",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneTextSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        // 3 Foolproof Perceptual Macro Sliders (Zero Audio Jargon)
        Column(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            StudioLabeledSliderRow(
                label = "TUNE EFFECT",
                value = tuneIntensity01,
                valueRange = 0f..1f,
                valueText = when {
                    tuneIntensity01 >= 0.88f -> "ROBOTIC"
                    tuneIntensity01 >= 0.45f -> "MODERN"
                    else -> "NATURAL"
                },
                accentColor = ChuneMagenta,
                labelWidthDp = 82,
                valueWidthDp = 64,
                onResetClick = { onSimpleTuneIntensityChange(0.65f) },
                onValueChange = onSimpleTuneIntensityChange
            )

            StudioLabeledSliderRow(
                label = "ECHO & SPACE",
                value = spaceMacro01,
                valueRange = 0f..1f,
                valueText = "${(spaceMacro01 * 100f).toInt()}%",
                accentColor = ChuneChrome,
                labelWidthDp = 82,
                valueWidthDp = 64,
                onResetClick = { onSimpleSpaceMacroChange(0.38f) },
                onValueChange = onSimpleSpaceMacroChange
            )

            StudioLabeledSliderRow(
                label = "VOICE LEVEL",
                value = state.vocalVolume,
                valueRange = 0f..1.50f,
                valueText = "${(state.vocalVolume * 100f).toInt()}%",
                accentColor = ChuneMagenta,
                labelWidthDp = 82,
                valueWidthDp = 64,
                onResetClick = { onVocalVolumeChange(1.0f) },
                onValueChange = onVocalVolumeChange
            )
        }
    }
}

/**
 * **PRO STUDIO CONSOLE (Vocal Producer & Audio Engineer Mode):**
 * Unlocks 12-note Custom Scale Surgery, Custom User Presets, and a 3-Tab Precision Rack:
 * 1. `PITCH SURGERY`: Retune Speed, Flex-Tune, Humanize, Note Stabilizer, Vibrato, Throat Formant, Transpose.
 * 2. `SPATIAL & DOUBLER`: Plate Reverb, Smart Harmony, Sub-Octave, Stereo Doubler, Ping-Pong Delay, Vocal Level.
 * 3. `MIC & DYNAMICS`: Bark AI Denoiser, Split-Band De-Esser (with live GR telemetry), Hysteresis Noise Gate.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProEngineerStudioSection(
    state: StudioUiState,
    activeProRackTab: Int,
    onSelectProRackTab: (Int) -> Unit,
    showScaleMenu: Boolean,
    onShowScaleMenuChange: (Boolean) -> Unit,
    onOpenSaveCustomPreset: () -> Unit,
    onToggleAutoKey: (Boolean) -> Unit,
    onSelectKey: (MusicalKey) -> Unit,
    onToggleScaleNoteBypass: (MusicalKey) -> Unit,
    onSelectScale: (MusicalScale) -> Unit,
    onToggleReferenceTone: () -> Unit,
    onSelectPreset: (VocalPresetUi) -> Unit,
    onSelectCustomPreset: (CustomUserPreset) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onToggleDenoiser: () -> Unit,
    onDenoiserSuppressionChange: (Float) -> Unit,
    onToggleBypass: () -> Unit,
    onRetuneSpeedChange: (Float) -> Unit,
    onFlexTuneChange: (Float) -> Unit,
    onHumanizeChange: (Float) -> Unit,
    onNoteStabilizerChange: (Float) -> Unit,
    onNoteTransitionChange: (Float) -> Unit,
    onVibratoDepthChange: (Float) -> Unit,
    onFormantSemitonesChange: (Float) -> Unit,
    onTransposeSemitonesChange: (Float) -> Unit,
    onReverbMixChange: (Float) -> Unit,
    onHarmonyMixChange: (Float) -> Unit,
    onHarmonyVoicingChange: (HarmonyVoicingUi) -> Unit,
    onSubOctaveMixChange: (Float) -> Unit,
    onDoublerMixChange: (Float) -> Unit,
    onDelayMixChange: (Float) -> Unit,
    onStereoWidthChange: (Float) -> Unit,
    onDelaySubdivisionChange: (DelaySubdivisionUi) -> Unit,
    onDeEsserStrengthChange: (Float) -> Unit,
    onDeEsserCrossoverChange: (Float) -> Unit,
    onPlosiveShieldStrengthChange: (Float) -> Unit,
    onTubeDriveChange: (Float) -> Unit,
    onBreathControlChange: (Float) -> Unit,
    onNoiseGateThresholdChange: (Float) -> Unit,
    onVocalVolumeChange: (Float) -> Unit
) {
    // 5. AUTOMATIC / MANUAL KEY & 12-NOTE CUSTOM SCALE BAR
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (state.autoKeyEnabled) ChuneMagenta else ChuneElevatedCard)
                        .border(
                            1.dp,
                            if (state.autoKeyEnabled) ChuneMagenta else ChuneCardBorder,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onToggleAutoKey(!state.autoKeyEnabled) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoFixHigh,
                        contentDescription = "Auto Key",
                        tint = if (state.autoKeyEnabled) ChuneBlack else ChuneMagenta,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (state.autoKeyEnabled) "AUTO-KEY" else "MANUAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.autoKeyEnabled) ChuneBlack else ChuneTextPrimary
                    )
                }

                // v4.3 Root Reference Tone Generator Pill (Warm Fundamental + Octave Pad in Ear-Monitor)
                val refKeyLabel = if (state.autoKeyEnabled) {
                    state.telemetry.activeKey.label
                } else {
                    state.selectedKey.label
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (state.referenceToneEnabled) ChuneChromeGlow else ChuneElevatedCard)
                        .border(
                            1.dp,
                            if (state.referenceToneEnabled) ChuneChrome else ChuneCardBorder,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onToggleReferenceTone() }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.referenceToneEnabled) "TONE ${refKeyLabel}4" else "TONE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (state.referenceToneEnabled) FontWeight.Bold else FontWeight.Normal,
                        color = if (state.referenceToneEnabled) ChuneChrome else ChuneTextSecondary
                    )
                }
            }

            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ChuneElevatedCard)
                        .border(1.dp, ChuneChrome.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .clickable { onShowScaleMenuChange(true) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (state.customNoteMask != 0) {
                            "CUSTOM 12-NOTE MASK"
                        } else {
                            "SCALE: ${state.selectedScale.shortLabel.uppercase(Locale.US)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneChrome
                    )
                }

                DropdownMenu(
                    expanded = showScaleMenu,
                    onDismissRequest = { onShowScaleMenuChange(false) },
                    modifier = Modifier.background(ChuneElevatedCard)
                ) {
                    MusicalScale.entries.forEach { scale ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = scale.label,
                                    color = if (scale == state.selectedScale) ChuneMagenta else ChuneTextPrimary
                                )
                            },
                            onClick = {
                                onShowScaleMenuChange(false)
                                onSelectScale(scale)
                            }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(9.dp))

        // 12 Root Key Pills (C .. B) — Tap = Root Key, Long-Press = Toggle Individual Semitone Note Bypass
        val effMask = when {
            state.customNoteMask in 1..0x0FFF -> state.customNoteMask
            state.engineRunning -> state.telemetry.effectivePitchClassMask
            else -> state.selectedScale.defaultPitchClassMask(state.selectedKey)
        }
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
                                isRoot -> ChuneMagenta
                                inScale -> ChuneElevatedCard
                                else -> ChuneBlack
                            }
                        )
                        .border(
                            width = 1.dp,
                            color = when {
                                isRoot -> ChuneMagenta
                                inScale && state.customNoteMask != 0 -> ChuneChrome.copy(alpha = 0.7f)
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
                        fontWeight = if (isRoot || inScale) FontWeight.Bold else FontWeight.Normal,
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

    // 6. PRO PRESET BANK + 3-TAB STUDIO DSP CONSOLE RACK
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
                text = "PRO PRESETS (${BuiltInPresets.all.size + state.customPresets.size})",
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
                        .clickable { onOpenSaveCustomPreset() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.BookmarkAdd,
                        contentDescription = "Save Custom Preset",
                        tint = ChuneChrome,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "SAVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneChrome
                    )
                }
                Text(
                    text = if (state.bypassAutoTune) "BYPASSED" else "TUNE ACTIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.bypassAutoTune) ChuneChrome else ChuneMagenta,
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
                            color = if (isActive) ChuneChrome else ChuneCardBorder,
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
                            color = ChuneChrome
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
                        color = if (isActive) ChuneChrome else ChuneTextPrimary,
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
                            color = if (selected) ChuneMagenta else ChuneCardBorder,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectPreset(preset) }
                        .padding(12.dp)
                ) {
                    Text(
                        text = preset.genreTag,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) ChuneChrome else ChuneTextMuted,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = preset.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) ChuneMagenta else ChuneTextPrimary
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

        // 3-Tab Pro Rack Selector: PITCH SURGERY | SPATIAL & FX | MIC & GATE
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ChuneBlack)
                .border(1.dp, ChuneCardBorder, RoundedCornerShape(12.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                "PITCH SURGERY",
                "SPATIAL & FX",
                "MIC & DYNAMICS"
            ).forEachIndexed { idx, title ->
                val selected = activeProRackTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) ChuneElevatedCard else Color.Transparent)
                        .border(
                            1.dp,
                            if (selected) ChuneChrome else Color.Transparent,
                            RoundedCornerShape(9.dp)
                        )
                        .clickable { onSelectProRackTab(idx) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) ChuneChrome else ChuneTextSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
            when (activeProRackTab) {
                0 -> {
                    // TAB 0: PITCH SURGERY (Antares / MetaTune Grade Pitch & Timbre Controls)
                    StudioLabeledSliderRow(
                        label = "RETUNE",
                        value = state.retuneSpeedMs,
                        valueRange = 0f..120f,
                        valueText = if (state.retuneSpeedMs < 1f) "0 ms" else "${state.retuneSpeedMs.toInt()} ms",
                        accentColor = ChuneMagenta,
                        onResetClick = { onRetuneSpeedChange(state.selectedPreset.defaultRetuneMs) },
                        onValueChange = onRetuneSpeedChange
                    )
                    StudioLabeledSliderRow(
                        label = "FLEX-TUNE",
                        value = state.flexTune,
                        valueRange = 0f..1f,
                        valueText = "${(state.flexTune * 100f).toInt()}%",
                        accentColor = ChuneChrome,
                        onResetClick = { onFlexTuneChange(0f) },
                        onValueChange = onFlexTuneChange
                    )
                    StudioLabeledSliderRow(
                        label = "HUMANIZE",
                        value = state.humanize,
                        valueRange = 0f..1f,
                        valueText = "${(state.humanize * 100f).toInt()}%",
                        accentColor = ChuneMagenta,
                        onResetClick = { onHumanizeChange(0.20f) },
                        onValueChange = onHumanizeChange
                    )
                    StudioLabeledSliderRow(
                        label = "STABILIZE",
                        value = state.noteStabilizerMs,
                        valueRange = 0f..120f,
                        valueText = "${state.noteStabilizerMs.toInt()} ms",
                        accentColor = ChuneChrome,
                        onResetClick = { onNoteStabilizerChange(0f) },
                        onValueChange = onNoteStabilizerChange
                    )
                    StudioLabeledSliderRow(
                        label = "GLIDE",
                        value = state.noteTransitionMs,
                        valueRange = 0f..200f,
                        valueText = "${state.noteTransitionMs.toInt()} ms",
                        accentColor = ChuneMagenta,
                        onResetClick = { onNoteTransitionChange(0f) },
                        onValueChange = onNoteTransitionChange
                    )
                    StudioLabeledSliderRow(
                        label = "VIBRATO",
                        value = state.vibratoDepthCents,
                        valueRange = 0f..35f,
                        valueText = "${state.vibratoDepthCents.toInt()} ct",
                        accentColor = ChuneMagenta,
                        onResetClick = { onVibratoDepthChange(0f) },
                        onValueChange = onVibratoDepthChange
                    )
                    StudioLabeledSliderRow(
                        label = "THROAT",
                        value = state.formantSemitones,
                        valueRange = -4f..4f,
                        valueText = if (abs(state.formantSemitones) < 0.05f) {
                            "0.0st"
                        } else {
                            String.format(Locale.US, "%+.1fst", state.formantSemitones)
                        },
                        accentColor = ChuneChrome,
                        onResetClick = { onFormantSemitonesChange(state.selectedPreset.defaultFormantSemitones) },
                        onValueChange = onFormantSemitonesChange
                    )
                    StudioLabeledSliderRow(
                        label = "TRANSPOSE",
                        value = state.transposeSemitones,
                        valueRange = -12f..12f,
                        valueText = if (abs(state.transposeSemitones) < 0.5f) {
                            "0 st"
                        } else {
                            String.format(Locale.US, "%+.0f st", state.transposeSemitones)
                        },
                        accentColor = ChuneMagenta,
                        onResetClick = { onTransposeSemitonesChange(0f) },
                        onValueChange = onTransposeSemitonesChange
                    )
                }

                1 -> {
                    // TAB 1: SPATIAL FX, HARMONY, SUB-OCTAVE, DOUBLER & TEMPO DELAY
                    StudioLabeledSliderRow(
                        label = "REVERB",
                        value = state.reverbMix,
                        valueRange = 0f..0.55f,
                        valueText = "${((state.reverbMix / 0.55f) * 100f).toInt()}%",
                        accentColor = ChuneChrome,
                        onResetClick = { onReverbMixChange(state.selectedPreset.defaultReverbMix) },
                        onValueChange = onReverbMixChange
                    )
                    StudioLabeledSliderRow(
                        label = "HARMONY",
                        value = state.harmonyMix,
                        valueRange = 0f..0.55f,
                        valueText = "${((state.harmonyMix / 0.55f) * 100f).toInt()}%",
                        accentColor = ChuneMagenta,
                        onResetClick = { onHarmonyMixChange(state.selectedPreset.defaultHarmonyMix) },
                        onValueChange = onHarmonyMixChange
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VOICING",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary,
                            modifier = Modifier.width(62.dp)
                        )
                        HarmonyVoicingUi.entries.forEach { mode ->
                            val selectedVoicing = mode == state.harmonyVoicingMode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selectedVoicing) ChuneElevatedCard else ChuneBlack)
                                    .border(
                                        width = 1.dp,
                                        color = if (selectedVoicing) ChuneMagenta else ChuneCardBorder,
                                        shape = RoundedCornerShape(7.dp)
                                    )
                                    .clickable { onHarmonyVoicingChange(mode) }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.shortLabel,
                                    fontSize = 8.5.sp,
                                    fontWeight = if (selectedVoicing) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selectedVoicing) ChuneMagenta else ChuneTextSecondary
                                )
                            }
                        }
                    }
                    StudioLabeledSliderRow(
                        label = "SUB-OCT",
                        value = state.subOctaveMix,
                        valueRange = 0f..0.60f,
                        valueText = "${((state.subOctaveMix / 0.60f) * 100f).toInt()}%",
                        accentColor = ChuneChrome,
                        onResetClick = { onSubOctaveMixChange(0f) },
                        onValueChange = onSubOctaveMixChange
                    )
                    StudioLabeledSliderRow(
                        label = "DOUBLER",
                        value = state.doublerMix,
                        valueRange = 0f..0.65f,
                        valueText = "${((state.doublerMix / 0.65f) * 100f).toInt()}%",
                        accentColor = ChuneMagenta,
                        onResetClick = { onDoublerMixChange(0.14f) },
                        onValueChange = onDoublerMixChange
                    )
                    StudioLabeledSliderRow(
                        label = "STEREO WIDTH",
                        value = state.stereoWidth,
                        valueRange = 0f..1.5f,
                        valueText = when {
                            state.stereoWidth < 0.98f -> "${(state.stereoWidth * 100f).toInt()}% · MONO SAFE"
                            state.stereoWidth > 1.02f -> "${(state.stereoWidth * 100f).toInt()}% · WIDE"
                            else -> "100% · NEUTRAL"
                        },
                        accentColor = ChuneMagenta,
                        onResetClick = { onStereoWidthChange(1.0f) },
                        onValueChange = onStereoWidthChange
                    )
                    StudioLabeledSliderRow(
                        label = "DELAY",
                        value = state.delayMix,
                        valueRange = 0f..0.50f,
                        valueText = "${((state.delayMix / 0.50f) * 100f).toInt()}%",
                        accentColor = ChuneChrome,
                        onResetClick = { onDelayMixChange(0.08f) },
                        onValueChange = onDelayMixChange
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ECHO SYNC",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextSecondary,
                            modifier = Modifier.width(62.dp)
                        )
                        DelaySubdivisionUi.entries.forEach { subdiv ->
                            val selectedSubdiv = subdiv == state.delaySubdivision
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selectedSubdiv) ChuneElevatedCard else ChuneBlack)
                                    .border(
                                        width = 1.dp,
                                        color = if (selectedSubdiv) ChuneChrome else ChuneCardBorder,
                                        shape = RoundedCornerShape(7.dp)
                                    )
                                    .clickable { onDelaySubdivisionChange(subdiv) }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = subdiv.shortLabel,
                                    fontSize = 8.5.sp,
                                    fontWeight = if (selectedSubdiv) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selectedSubdiv) ChuneChrome else ChuneTextSecondary
                                )
                            }
                        }
                    }
                    StudioLabeledSliderRow(
                        label = "VOCAL VOL",
                        value = state.vocalVolume,
                        valueRange = 0f..1.50f,
                        valueText = "${(state.vocalVolume * 100f).toInt()}%",
                        accentColor = ChuneMagenta,
                        onResetClick = { onVocalVolumeChange(1.0f) },
                        onValueChange = onVocalVolumeChange
                    )
                }

                else -> {
                    // TAB 2: MIC CONDITIONER, AI DENOISER, SPLIT-BAND DE-ESSER & GATE
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "24-BAND BARK SPECTRAL DENOISER",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChuneTextPrimary
                        )
                        Text(
                            text = if (state.denoiserEnabled) "ACTIVE" else "BYPASSED",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (state.denoiserEnabled) ChuneBlack else ChuneChrome,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (state.denoiserEnabled) ChuneMagenta else ChuneElevatedCard)
                                .clickable { onToggleDenoiser() }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    StudioLabeledSliderRow(
                        label = "DENOISE",
                        value = state.denoiserSuppressionAmount,
                        valueRange = 0f..1f,
                        valueText = "${(state.denoiserSuppressionAmount * 100f).toInt()}%",
                        accentColor = ChuneMagenta,
                        onResetClick = { onDenoiserSuppressionChange(1.0f) },
                        onValueChange = onDenoiserSuppressionChange
                    )

                    StudioLabeledSliderRow(
                        label = "DE-ESSER",
                        value = state.deEsserStrength,
                        valueRange = 0f..1f,
                        valueText = if (state.telemetry.deEsserReductionDb >= 0.4f) {
                            String.format(Locale.US, "-%.1fdB", state.telemetry.deEsserReductionDb)
                        } else {
                            "${(state.deEsserStrength * 100f).toInt()}%"
                        },
                        accentColor = ChuneChrome,
                        onResetClick = { onDeEsserStrengthChange(0.75f) },
                        onValueChange = onDeEsserStrengthChange
                    )

                    StudioLabeledSliderRow(
                        label = "SIBILANCE FREQ",
                        value = state.deEsserCrossoverHz,
                        valueRange = 3000f..9000f,
                        valueText = String.format(Locale.US, "%.1fkHz", state.deEsserCrossoverHz / 1000f),
                        accentColor = ChuneChrome,
                        labelWidthDp = 84,
                        onResetClick = { onDeEsserCrossoverChange(4800f) },
                        onValueChange = onDeEsserCrossoverChange
                    )

                    StudioLabeledSliderRow(
                        label = "TUBE DRIVE",
                        value = state.tubeDrive,
                        valueRange = 0f..1f,
                        valueText = if (state.telemetry.compReductionDb >= 0.1f) {
                            "OPTICAL COMP -${String.format(Locale.US, "%.1f", state.telemetry.compReductionDb)}dB"
                        } else "${(state.tubeDrive * 100f).toInt()}%",
                        accentColor = ChuneMagenta,
                        onResetClick = { onTubeDriveChange(0f) },
                        onValueChange = onTubeDriveChange
                    )

                    StudioLabeledSliderRow(
                        label = "BREATH TAMER",
                        value = state.breathControlStrength,
                        valueRange = 0f..1f,
                        valueText = if (state.telemetry.breathReductionDb >= 0.1f) {
                            "BREATH -${String.format(Locale.US, "%.1f", state.telemetry.breathReductionDb)}dB"
                        } else "${(state.breathControlStrength * 100f).toInt()}%",
                        accentColor = ChuneChrome,
                        onResetClick = { onBreathControlChange(0.45f) },
                        onValueChange = onBreathControlChange
                    )

                    StudioLabeledSliderRow(
                        label = "POP FILTER",
                        value = state.plosiveShieldStrength,
                        valueRange = 0f..1f,
                        valueText = if (state.telemetry.plosiveReductionDb >= 0.4f) {
                            String.format(Locale.US, "-%.1fdB", state.telemetry.plosiveReductionDb)
                        } else {
                            "${(state.plosiveShieldStrength * 100f).toInt()}%"
                        },
                        accentColor = ChuneChrome,
                        onResetClick = { onPlosiveShieldStrengthChange(0.85f) },
                        onValueChange = onPlosiveShieldStrengthChange
                    )

                    StudioLabeledSliderRow(
                        label = "NOISE GATE",
                        value = state.noiseGateThresholdDb,
                        valueRange = -65f..-28f,
                        valueText = "${state.noiseGateThresholdDb.toInt()} dB",
                        accentColor = ChuneMagenta,
                        onResetClick = { onNoiseGateThresholdChange(-50f) },
                        onValueChange = onNoiseGateThresholdChange
                    )

                    StudioLabeledSliderRow(
                        label = "VOCAL VOL",
                        value = state.vocalVolume,
                        valueRange = 0f..1.50f,
                        valueText = "${(state.vocalVolume * 100f).toInt()}%",
                        accentColor = ChuneMagenta,
                        onResetClick = { onVocalVolumeChange(1.0f) },
                        onValueChange = onVocalVolumeChange
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioLabeledSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    accentColor: Color,
    labelWidthDp: Int = 72,
    valueWidthDp: Int = 52,
    onResetClick: () -> Unit,
    onValueChange: (Float) -> Unit
) {
    val normalizedValue = ((value - valueRange.start) /
        (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
    val valueTint by animateColorAsState(
        targetValue = accentColor.copy(alpha = 0.68f + normalizedValue * 0.32f),
        animationSpec = tween(durationMillis = 140),
        label = "FX macro value feedback"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ChuneTextSecondary,
            modifier = Modifier
                .width(labelWidthDp.dp)
                .clickable { onResetClick() }
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .weight(1f)
                .height(26.dp),
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = ChuneElevatedCard
            )
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall,
            color = valueTint,
            modifier = Modifier.width(valueWidthDp.dp),
            textAlign = TextAlign.End
        )
    }
}
