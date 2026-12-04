package com.chune.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chune.app.ui.ChuneStudioScreen
import com.chune.app.ui.ChuneStudioViewModel
import com.chune.app.ui.theme.ChuneTheme

class MainActivity : ComponentActivity() {

    private val studioViewModel: ChuneStudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0xFF070907.toInt()),
            navigationBarStyle = SystemBarStyle.dark(0xFF070907.toInt())
        )
        super.onCreate(savedInstanceState)

        // Keep studio screen awake while singing & recording
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val initiallyGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        studioViewModel.onMicPermissionResult(initiallyGranted)

        setContent {
            ChuneTheme {
                val uiState by studioViewModel.uiState.collectAsStateWithLifecycle()

                val micPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    studioViewModel.onMicPermissionResult(granted)
                }

                val instrumentalPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.GetContent()
                ) { uri ->
                    if (uri != null) {
                        studioViewModel.loadInstrumentalUri(uri)
                    }
                }

                // Request microphone permission automatically on first launch for zero-friction singing
                LaunchedEffect(Unit) {
                    if (!initiallyGranted) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }

                ChuneStudioScreen(
                    state = uiState,
                    onSelectViewMode = studioViewModel::setStudioViewMode,
                    onRequestMicPermission = {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onSelectInputDevice = studioViewModel::selectInputDevice,
                    onInputTrimChange = studioViewModel::setInputTrimDb,
                    onA4ReferenceChange = studioViewModel::setA4ReferenceHz,
                    onManualBpmChange = studioViewModel::setManualBpm,
                    onTapTempo = studioViewModel::registerTapTempo,
                    onStartLatencyCalibration = studioViewModel::startLatencyCalibration,
                    onResetLatencyCalibration = studioViewModel::resetLatencyCalibrationToAuto,
                    onSelectPreset = studioViewModel::selectPreset,
                    onSaveCustomPreset = studioViewModel::saveCurrentAsCustomPreset,
                    onSelectCustomPreset = studioViewModel::selectCustomPreset,
                    onDeleteCustomPreset = studioViewModel::deleteCustomPreset,
                    onToggleAutoKey = studioViewModel::setAutoKeyEnabled,
                    onSelectKey = studioViewModel::selectKey,
                    onToggleScaleNoteBypass = studioViewModel::toggleScaleNoteBypass,
                    onSelectScale = studioViewModel::selectScale,
                    onSimpleTuneIntensityChange = studioViewModel::setSimpleTuneIntensity,
                    onSimpleSpaceMacroChange = studioViewModel::setSimpleSpaceMacro,
                    onRetuneSpeedChange = studioViewModel::setRetuneSpeedMs,
                    onFlexTuneChange = studioViewModel::setFlexTune,
                    onHumanizeChange = studioViewModel::setHumanize,
                    onNoteStabilizerChange = studioViewModel::setNoteStabilizerMs,
                    onNoteTransitionChange = studioViewModel::setNoteTransitionMs,
                    onVibratoDepthChange = studioViewModel::setSustainedVibratoCents,
                    onFormantSemitonesChange = studioViewModel::setFormantSemitones,
                    onTransposeSemitonesChange = studioViewModel::setTransposeSemitones,
                    onReverbMixChange = studioViewModel::setReverbMix,
                    onHarmonyMixChange = studioViewModel::setHarmonyMix,
                    onHarmonyVoicingChange = studioViewModel::setHarmonyVoicingMode,
                    onSubOctaveMixChange = studioViewModel::setSubOctaveMix,
                    onDoublerMixChange = studioViewModel::setDoublerMix,
                    onDelayMixChange = studioViewModel::setDelayMix,
                    onStereoWidthChange = studioViewModel::onStereoWidthChange,
                    onDelaySubdivisionChange = studioViewModel::setDelaySubdivision,
                    onDeEsserStrengthChange = studioViewModel::setDeEsserStrength,
                    onDeEsserCrossoverChange = studioViewModel::onDeEsserCrossoverChange,
                    onPlosiveShieldStrengthChange = studioViewModel::setPlosiveShieldStrength,
                    onTubeDriveChange = studioViewModel::onTubeDriveChange,
                    onBreathControlChange = studioViewModel::onBreathControlChange,
                    onBeatDuckingAmountChange = studioViewModel::setBeatDuckingAmount,
                    onResetVocalCoachStats = studioViewModel::resetVocalCoachStats,
                    onNoiseGateThresholdChange = studioViewModel::setNoiseGateThresholdDb,
                    onVocalVolumeChange = studioViewModel::setVocalVolume,
                    onToggleDenoiser = studioViewModel::toggleDenoiser,
                    onDenoiserSuppressionChange = studioViewModel::onDenoiserSuppressionChange,
                    onToggleLyricsPad = studioViewModel::toggleLyricsPad,
                    onLyricsTextChange = studioViewModel::updateLyricsText,
                    onClearOverdub = studioViewModel::clearOverdubLayer,
                    onToggleBypass = studioViewModel::toggleBypassAutoTune,
                    onToggleLiveMonitor = studioViewModel::toggleLiveMonitor,
                    onToggleCountIn = studioViewModel::toggleCountIn,
                    onToggleMetronome = studioViewModel::toggleMetronome,
                    onToggleReferenceTone = studioViewModel::toggleReferenceTone,
                    onPickInstrumental = {
                        instrumentalPickerLauncher.launch("audio/*")
                    },
                    onToggleInstrumentalPlay = studioViewModel::toggleInstrumentalPlayback,
                    onToggleInstrumentalLoop = studioViewModel::toggleInstrumentalLooping,
                    onCycleAbLoop = studioViewModel::cycleAbSectionLoop,
                    onSeekInstrumental = studioViewModel::seekInstrumental,
                    onInstrumentalVolumeChange = studioViewModel::setInstrumentalVolume,
                    onInstrumentalPitchSemitonesChange = studioViewModel::setInstrumentalPitchSemitones,
                    onClearInstrumental = studioViewModel::removeInstrumental,
                    onToggleRecord = studioViewModel::toggleRecordingTake,
                    onOpenTakes = { studioViewModel.setShowTakesSheet(true) },
                    onDismissTakes = { studioViewModel.setShowTakesSheet(false) },
                    onPlayTake = studioViewModel::togglePlaySavedTake,
                    onPlayDryTake = studioViewModel::togglePlayDryStem,
                    onRetuneTakeLiveChain = studioViewModel::retuneTakeWithLiveStudioChain,
                    onRetuneTake = studioViewModel::retuneTakeWithPreset,
                    onRetuneTakeCustom = studioViewModel::retuneTakeWithCustomPreset,
                    onLoadTakeChainToStudio = studioViewModel::loadTakeChainIntoLiveStudio,
                    onToggleOverdubTake = studioViewModel::toggleOverdubLayer,
                    onDuplicateTake = studioViewModel::duplicateSavedTake,
                    onExportTake = studioViewModel::exportSavedTake,
                    onRenameTake = studioViewModel::renameSavedTake,
                    onDeleteTake = studioViewModel::deleteSavedTake,
                    onEditTake = studioViewModel::openVocalEditor,
                    onCloseVocalEditor = studioViewModel::closeVocalEditor,
                    onEditorChange = studioViewModel::applyEditorChange,
                    onUndoEditor = studioViewModel::undoEditorChange,
                    onRedoEditor = studioViewModel::redoEditorChange,
                    onToggleEditorPreview = studioViewModel::toggleEditorPreview,
                    onSeekEditorPreview = studioViewModel::seekEditorPreview,
                    onExportEditorMixdown = studioViewModel::exportEditorMixdown
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            studioViewModel.onMicPermissionResult(true)
        }
        studioViewModel.onAppResumed()
    }

    override fun onPause() {
        studioViewModel.onAppPaused()
        super.onPause()
    }
}
