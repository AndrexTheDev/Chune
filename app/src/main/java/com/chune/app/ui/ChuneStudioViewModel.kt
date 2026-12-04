package com.chune.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chune.app.audio.AudioEngineController
import com.chune.app.audio.AudioRoutingMonitor
import com.chune.app.audio.EditorBackingPcm
import com.chune.app.audio.InstrumentalDecoder
import com.chune.app.audio.NativeAudioBridge
import com.chune.app.audio.StudioInterruptionEvent
import com.chune.app.audio.TakeExporter
import com.chune.app.audio.TakeRepository
import com.chune.app.audio.VocalEditorProjectStore
import com.chune.app.audio.VocalEditorPreviewRenderer
import com.chune.app.data.StudioPreferencesStore
import com.chune.app.model.AudioRouteState
import com.chune.app.model.BuiltInPresets
import com.chune.app.model.CustomUserPreset
import com.chune.app.model.DelaySubdivisionUi
import com.chune.app.model.ExportFormat
import com.chune.app.model.EditorClip
import com.chune.app.model.EditorHistory
import com.chune.app.model.EditorTrack
import com.chune.app.model.VocalEditorProject
import com.chune.app.model.convertAudioFrames
import com.chune.app.model.HarmonyVoicingUi
import com.chune.app.model.InstrumentalTrackInfo
import com.chune.app.model.LivePitchTelemetry
import com.chune.app.model.MusicalKey
import com.chune.app.model.MusicalScale
import com.chune.app.model.MicProfileType
import com.chune.app.model.RecordedTake
import com.chune.app.model.StudioViewMode
import com.chune.app.model.VocalPresetUi
import com.chune.app.service.ChuneAudioForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class StudioUiState(
    val viewMode: StudioViewMode = StudioViewMode.NORMAL,
    val hasMicPermission: Boolean = false,
    val engineRunning: Boolean = false,
    val route: AudioRouteState = AudioRouteState(),
    val selectedPreset: VocalPresetUi = BuiltInPresets.all[1], // Modern Pop ready out of the box
    val autoKeyEnabled: Boolean = true,
    val selectedKey: MusicalKey = MusicalKey.C,
    val selectedScale: MusicalScale = MusicalScale.NATURAL_MINOR,
    val retuneSpeedMs: Float = BuiltInPresets.all[1].defaultRetuneMs,
    val reverbMix: Float = BuiltInPresets.all[1].defaultReverbMix,
    val harmonyMix: Float = BuiltInPresets.all[1].defaultHarmonyMix,
    val formantSemitones: Float = BuiltInPresets.all[1].defaultFormantSemitones,
    // v4.0 / v4.2 Pro Pitch, Spatial FX & Mic Conditioner Controls
    val humanize: Float = 0.20f,
    val flexTune: Float = 0.0f,
    val noteStabilizerMs: Float = 0.0f,
    val noteTransitionMs: Float = 0.0f,
    val vibratoDepthCents: Float = 0.0f,
    val transposeSemitones: Float = 0.0f,
    val harmonyVoicingMode: HarmonyVoicingUi = HarmonyVoicingUi.CHOIR_3RD_4TH,
    val subOctaveMix: Float = 0.0f,
    val doublerMix: Float = 0.14f,
    val delayMix: Float = 0.08f,
    val delaySubdivision: DelaySubdivisionUi = DelaySubdivisionUi.AUTO_ADAPTIVE,
    val deEsserStrength: Float = 0.75f,
    val deEsserCrossoverHz: Float = 4800f,
    val plosiveShieldStrength: Float = 0.85f,
    val tubeDrive: Float = 0f,
    val breathControlStrength: Float = 0.45f,
    val stereoWidth: Float = 1f,
    val beatDuckingAmount: Float = 0.25f,
    val noiseGateThresholdDb: Float = -50.0f,
    val a4ReferenceHz: Float = 440.0f,
    val denoiserEnabled: Boolean = true,
    val denoiserSuppressionAmount: Float = 1.0f,
    val bypassAutoTune: Boolean = false,
    val liveMonitorEnabled: Boolean = true,
    val countInEnabled: Boolean = false,
    val metronomeEnabled: Boolean = false,
    val referenceToneEnabled: Boolean = false,
    val customNoteMask: Int = 0, // 0 = follow selectedKey + selectedScale; non-zero = 12-bit override
    val inputTrimDb: Float = 0.0f,
    val vocalVolume: Float = 1.0f,
    val instrumentalVolume: Float = 0.72f,
    val instrumentalPitchSemitones: Int = 0,
    val customPresets: List<CustomUserPreset> = emptyList(),
    val activeCustomPresetId: String? = null,
    val instrumentalTrack: InstrumentalTrackInfo? = null,
    val loopMarkerStart01: Float? = null,
    val loopMarkerEnd01: Float? = null,
    val isDecodingInstrumental: Boolean = false,
    val lyricsText: String = "",
    val showLyricsPad: Boolean = false,
    val activeOverdubTakeId: String? = null,
    val activeOverdubTitle: String? = null,
    val statusBannerMessage: String? = null,
    val telemetry: LivePitchTelemetry = LivePitchTelemetry(),
    val pitchHistoryMidi: List<Float> = List(60) { 0f },
    val targetHistoryMidi: List<Float> = List(60) { 0f },
    val smoothedHistoryMidi: List<Float> = List(60) { 0f },
    // v4.5 Live Vocal Coach Intonation & Range Stats
    val sessionPitchAccuracyPct: Int = 0,
    val sessionLowestMidi: Int = 0,
    val sessionHighestMidi: Int = 0,
    val sessionVoicedFrames: Int = 0,
    val savedTakes: List<RecordedTake> = emptyList(),
    val playingTakeId: String? = null,
    val playingDryStem: Boolean = false,
    val processingTakeId: String? = null,
    val showTakesSheet: Boolean = false,
    val editorHistory: EditorHistory? = null,
    val editorPreviewLoading: Boolean = false,
    val editorPreviewPlaying: Boolean = false,
    val editorPreviewPositionFrames: Long = 0L,
    val editorExporting: Boolean = false
)

class ChuneStudioViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val engine: AudioEngineController = NativeAudioBridge
    private val routingMonitor = AudioRoutingMonitor(application.applicationContext)
    private val takeRepository = TakeRepository(application.applicationContext)
    private val editorProjectStore = VocalEditorProjectStore(application.applicationContext)
    private val preferencesStore = StudioPreferencesStore(application.applicationContext)

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var telemetryJob: Job? = null
    private var bannerClearJob: Job? = null
    private val tapTempoEpochsMs = ArrayDeque<Long>(6)
    private var currentRecordingFile: File? = null
    private var editorPreviewFile: File? = null
    private var editorPreviewWasBackingPlaying = false
    private var editorPreviewBackingPosition01 = 0f
    private var editorPreviewActiveOverdubId: String? = null
    private var calibratedLatencyMap: MutableMap<String, Float> = mutableMapOf()
    private var wasCalibratingInTelemetry: Boolean = false
    private var focusPausedMonitor: Boolean = false
    @Volatile private var resetCoachStatsRequested: Boolean = false

    init {
        engine.init()
        routingMonitor.start()
        refreshSavedTakes()
        viewModelScope.launch(Dispatchers.IO) {
            takeRepository.pruneTempCacheDirs()
        }

        // Restore persisted user studio settings on startup
        viewModelScope.launch {
            runCatching {
                val saved = preferencesStore.settingsFlow.first()
                val preset = BuiltInPresets.fromOrdinal(saved.presetOrdinal)
                val key = MusicalKey.fromPitchClass(saved.rootKeyPitchClass)
                val scale = MusicalScale.fromOrdinal(saved.scaleOrdinal)

                engine.setPreset(preset.nativeOrdinal)
                engine.setRetuneSpeedMs(saved.retuneSpeedMs)
                engine.setHumanize(saved.humanize)
                engine.setFlexTune(saved.flexTune)
                engine.setNoteStabilizerMs(saved.noteStabilizerMs)
                engine.setNoteTransitionMs(saved.noteTransitionMs)
                engine.setSustainedVibratoCents(saved.vibratoDepthCents)
                engine.setTransposeSemitones(saved.transposeSemitones)
                engine.setReverbMix(saved.reverbMix)
                engine.setHarmonyMix(saved.harmonyMix)
                engine.setHarmonyVoicingMode(saved.harmonyVoicingMode)
                engine.setSubOctaveMix(saved.subOctaveMix)
                engine.setDoublerMix(saved.doublerMix)
                engine.setDelayMix(saved.delayMix)
                engine.setDelaySubdivision(saved.delaySubdivision)
                engine.setFormantSemitones(saved.formantSemitones)
                engine.setDeEsserStrength(saved.deEsserStrength)
                engine.setDeEsserCrossoverHz(saved.deEsserCrossoverHz)
                engine.setPlosiveShieldStrength(saved.plosiveShieldStrength)
                engine.setTubeDrive(saved.tubeDrive)
                engine.setBreathControlStrength(saved.breathControlStrength)
                engine.setStereoWidth(saved.stereoWidth)
                engine.setBeatDuckingAmount(saved.beatDuckingAmount)
                engine.setNoiseGateThresholdDb(saved.noiseGateThresholdDb)
                engine.setVocalVolume(saved.vocalVolume)
                engine.setInputTrimDb(saved.inputTrimDb)
                engine.setA4ReferenceHz(saved.a4ReferenceHz)
                engine.setDenoiserEnabled(saved.denoiserEnabled)
                engine.setDenoiserSuppressionAmount(saved.denoiserSuppressionAmount)
                engine.setAutoKeyEnabled(saved.autoKeyEnabled)
                if (!saved.autoKeyEnabled) {
                    engine.setKeyAndScale(key.pitchClass, scale.nativeOrdinal)
                    engine.setCustomNoteMask(saved.customNoteMask)
                } else {
                    engine.setCustomNoteMask(0)
                }
                calibratedLatencyMap = saved.calibratedDeviceLatenciesMs.toMutableMap()
                applySavedRouteCalibration(routingMonitor.routeState.value)

                _uiState.update { prev ->
                    prev.copy(
                        viewMode = saved.viewMode,
                        selectedPreset = preset,
                        autoKeyEnabled = saved.autoKeyEnabled,
                        selectedKey = key,
                        selectedScale = scale,
                        customNoteMask = if (saved.autoKeyEnabled) 0 else saved.customNoteMask,
                        retuneSpeedMs = saved.retuneSpeedMs,
                        humanize = saved.humanize,
                        flexTune = saved.flexTune,
                        noteStabilizerMs = saved.noteStabilizerMs,
                        noteTransitionMs = saved.noteTransitionMs,
                        vibratoDepthCents = saved.vibratoDepthCents,
                        transposeSemitones = saved.transposeSemitones,
                        reverbMix = saved.reverbMix,
                        harmonyMix = saved.harmonyMix,
                        harmonyVoicingMode = HarmonyVoicingUi.fromOrdinal(saved.harmonyVoicingMode),
                        subOctaveMix = saved.subOctaveMix,
                        doublerMix = saved.doublerMix,
                        delayMix = saved.delayMix,
                        delaySubdivision = DelaySubdivisionUi.fromOrdinal(saved.delaySubdivision),
                        formantSemitones = saved.formantSemitones,
                        deEsserStrength = saved.deEsserStrength,
                        deEsserCrossoverHz = saved.deEsserCrossoverHz,
                        plosiveShieldStrength = saved.plosiveShieldStrength,
                        tubeDrive = saved.tubeDrive,
                        breathControlStrength = saved.breathControlStrength,
                        stereoWidth = saved.stereoWidth,
                        beatDuckingAmount = saved.beatDuckingAmount,
                        noiseGateThresholdDb = saved.noiseGateThresholdDb,
                        vocalVolume = saved.vocalVolume,
                        inputTrimDb = saved.inputTrimDb,
                        a4ReferenceHz = saved.a4ReferenceHz,
                        denoiserEnabled = saved.denoiserEnabled,
                        denoiserSuppressionAmount = saved.denoiserSuppressionAmount,
                        lyricsText = saved.lyricsText,
                        customPresets = saved.customPresets
                    )
                }
            }
        }

        // React automatically to microphone / headphone / USB audio plug & unplug events!
        viewModelScope.launch {
            routingMonitor.routeState.collect { newRoute ->
                applyAudioRoute(newRoute)
            }
        }

        // Handle instant headphone unplug (`ACTION_AUDIO_BECOMING_NOISY`) & phone call AudioFocus!
        viewModelScope.launch {
            routingMonitor.interruptionEvents.collect { event ->
                handleAudioInterruption(event)
            }
        }
    }

    private fun handleAudioInterruption(event: StudioInterruptionEvent) {
        val current = _uiState.value
        when (event) {
            StudioInterruptionEvent.BECOMING_NOISY -> {
                // Immediately mute monitor & pause beat before speaker route switches to prevent blast/feedback!
                engine.setMonitoringMuted(true)
                engine.setInstrumentalPlaying(false)
                if (current.telemetry.isRecording) {
                    stopRecordingTake()
                }
                _uiState.update {
                    it.copy(statusBannerMessage = "Headphones unplugged — live monitor & beat paused safely")
                }
                clearBannerAfterDelay()
            }

            StudioInterruptionEvent.FOCUS_LOST_TRANSIENT,
            StudioInterruptionEvent.FOCUS_LOST_PERMANENT -> {
                focusPausedMonitor = (event == StudioInterruptionEvent.FOCUS_LOST_TRANSIENT)
                engine.setMonitoringMuted(true)
                engine.setInstrumentalPlaying(false)
                takeRepository.stopPreview()
                if (current.telemetry.isRecording) {
                    stopRecordingTake()
                }
                _uiState.update {
                    it.copy(
                        playingTakeId = null,
                        statusBannerMessage = "Audio paused for incoming call / system interruption"
                    )
                }
                clearBannerAfterDelay()
            }

            StudioInterruptionEvent.FOCUS_GAINED -> {
                if (focusPausedMonitor) {
                    focusPausedMonitor = false
                    engine.setMonitoringMuted(current.route.requiresHeadphonePrompt)
                    engine.setVocalEarMonitorMuted(!current.liveMonitorEnabled)
                    _uiState.update {
                        it.copy(statusBannerMessage = "Studio audio resumed")
                    }
                    clearBannerAfterDelay()
                }
            }
        }
    }

    fun onMicPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasMicPermission = granted) }
        if (granted) {
            routingMonitor.refreshDevices()
            startLiveAudioIfPermitted()
            startTelemetryLoop()
        }
    }

    fun onAppResumed() {
        routingMonitor.refreshDevices()
        if (_uiState.value.hasMicPermission) {
            startLiveAudioIfPermitted()
            startTelemetryLoop()
        }
    }

    fun onAppPaused() {
        // Keep low-latency recording running via Android 14/15 Foreground Service if recording a take!
        if (!_uiState.value.telemetry.isRecording) {
            stopEditorPreview()
            telemetryJob?.cancel()
            engine.stopEngine()
            routingMonitor.abandonStudioAudioFocus()
            _uiState.update { it.copy(engineRunning = false) }
        }
    }

    private fun startLiveAudioIfPermitted() {
        val state = _uiState.value
        if (!state.hasMicPermission) return

        routingMonitor.requestStudioAudioFocus()
        val route = routingMonitor.routeState.value
        engine.setInputDevice(route.inputDeviceId, route.micProfile.nativeOrdinal, route.supportsUnprocessed)
        engine.setOutputDevice(route.outputDeviceId)

        engine.setMonitoringMuted(route.requiresHeadphonePrompt)
        engine.setVocalEarMonitorMuted(!state.liveMonitorEnabled)

        val started = engine.startEngine()
        _uiState.update { it.copy(engineRunning = started, route = route) }
    }

    private fun applyAudioRoute(route: AudioRouteState) {
        val current = _uiState.value
        if (route.requiresHeadphonePrompt && current.telemetry.isRecording) {
            stopRecordingTake()
        }

        engine.setMonitoringMuted(route.requiresHeadphonePrompt)
        engine.setVocalEarMonitorMuted(!current.liveMonitorEnabled)

        if (current.hasMicPermission) {
            engine.setInputDevice(route.inputDeviceId, route.micProfile.nativeOrdinal, route.supportsUnprocessed)
            engine.setOutputDevice(route.outputDeviceId)
            if (!current.engineRunning) {
                val started = engine.startEngine()
                _uiState.update { it.copy(engineRunning = started) }
            }
        }
        applySavedRouteCalibration(route)
        _uiState.update { it.copy(route = route) }
    }

    private fun routeSignature(route: AudioRouteState): String =
        "${route.inputDeviceName.trim()}|${route.outputDeviceName.trim()}"

    private fun applySavedRouteCalibration(route: AudioRouteState) {
        val sig = routeSignature(route)
        val savedMs = calibratedLatencyMap[sig]
        engine.setManualLatencyOverrideMs(savedMs ?: -1f)
    }

    fun startLatencyCalibration() {
        val route = _uiState.value.route
        if (!_uiState.value.engineRunning) {
            startLiveAudioIfPermitted()
        }
        wasCalibratingInTelemetry = true
        engine.startLatencyCalibration()
        _uiState.update {
            it.copy(
                statusBannerMessage = "Calibrating round-trip latency (~1.2s chirp) for ${route.outputDeviceName}..."
            )
        }
    }

    fun resetLatencyCalibrationToAuto() {
        val sig = routeSignature(_uiState.value.route)
        calibratedLatencyMap.remove(sig)
        engine.setManualLatencyOverrideMs(-1f)
        viewModelScope.launch {
            preferencesStore.removeCalibratedDeviceLatency(sig)
        }
        _uiState.update {
            it.copy(statusBannerMessage = "Latency compensation reset to automatic hardware AAudio query")
        }
        clearBannerAfterDelay()
    }

    fun setInputTrimDb(trimDb: Float) {
        val clamped = trimDb.coerceIn(-12f, 18f)
        engine.setInputTrimDb(clamped)
        _uiState.update { it.copy(inputTrimDb = clamped) }
        viewModelScope.launch {
            preferencesStore.saveInputTrimDb(clamped)
        }
    }

    fun setA4ReferenceHz(a4Hz: Float) {
        val clamped = a4Hz.coerceIn(415f, 466f)
        engine.setA4ReferenceHz(clamped)
        _uiState.update {
            it.copy(
                a4ReferenceHz = clamped,
                statusBannerMessage = String.format(
                    java.util.Locale.US,
                    "Concert pitch reference set to A4 = %.0f Hz",
                    clamped
                )
            )
        }
        viewModelScope.launch {
            preferencesStore.saveA4ReferenceHz(clamped)
        }
        clearBannerAfterDelay()
    }

    fun setManualBpm(bpm: Float) {
        val clamped = bpm.coerceIn(65f, 190f)
        engine.setManualBpm(clamped)
    }

    fun registerTapTempo() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (tapTempoEpochsMs.isNotEmpty() && (now - tapTempoEpochsMs.last()) > 2200L) {
            tapTempoEpochsMs.clear()
        }
        if (tapTempoEpochsMs.size >= 6) {
            tapTempoEpochsMs.removeFirst()
        }
        tapTempoEpochsMs.addLast(now)
        if (tapTempoEpochsMs.size >= 2) {
            val spanMs = (tapTempoEpochsMs.last() - tapTempoEpochsMs.first()).toFloat()
            val intervals = (tapTempoEpochsMs.size - 1).toFloat()
            val avgPeriodMs = (spanMs / intervals).coerceIn(315f, 925f)
            val bpm = (60000f / avgPeriodMs).coerceIn(65f, 190f)
            engine.setManualBpm(bpm)
            _uiState.update {
                it.copy(
                    statusBannerMessage = String.format(
                        java.util.Locale.US,
                        "Tap Tempo locked: %.0f BPM (Echo & Count-In synced)",
                        bpm
                    )
                )
            }
            clearBannerAfterDelay()
        } else {
            _uiState.update {
                it.copy(statusBannerMessage = "Tap again on beat to lock BPM...")
            }
            clearBannerAfterDelay()
        }
    }

    fun saveCurrentAsCustomPreset(customName: String) {
        val clean = customName.trim().take(22)
        if (clean.isEmpty()) return
        val s = _uiState.value
        val newPreset = CustomUserPreset(
            id = "usr_${System.currentTimeMillis()}",
            name = clean,
            basePresetOrdinal = s.selectedPreset.nativeOrdinal,
            retuneSpeedMs = s.retuneSpeedMs,
            reverbMix = s.reverbMix,
            harmonyMix = s.harmonyMix,
            formantSemitones = s.formantSemitones,
            humanize = s.humanize,
            flexTune = s.flexTune,
            noteStabilizerMs = s.noteStabilizerMs,
            noteTransitionMs = s.noteTransitionMs,
            vibratoDepthCents = s.vibratoDepthCents,
            transposeSemitones = s.transposeSemitones,
            harmonyVoicingMode = s.harmonyVoicingMode.nativeOrdinal,
            subOctaveMix = s.subOctaveMix,
            doublerMix = s.doublerMix,
            delayMix = s.delayMix,
            delaySubdivision = s.delaySubdivision.nativeOrdinal,
            tubeDrive = s.tubeDrive,
            breathControlStrength = s.breathControlStrength,
            stereoWidth = s.stereoWidth,
        )
        val updated = (s.customPresets + newPreset).takeLast(12)
        _uiState.update {
            it.copy(
                customPresets = updated,
                activeCustomPresetId = newPreset.id,
                statusBannerMessage = "Saved custom preset '${newPreset.name}'!"
            )
        }
        viewModelScope.launch {
            preferencesStore.saveCustomPresets(updated)
        }
        clearBannerAfterDelay()
    }

    fun selectCustomPreset(custom: CustomUserPreset) {
        val base = BuiltInPresets.fromOrdinal(custom.basePresetOrdinal)
        engine.setPreset(base.nativeOrdinal)
        engine.setRetuneSpeedMs(custom.retuneSpeedMs)
        engine.setHumanize(custom.humanize)
        engine.setFlexTune(custom.flexTune)
        engine.setNoteStabilizerMs(custom.noteStabilizerMs)
        engine.setNoteTransitionMs(custom.noteTransitionMs)
        engine.setSustainedVibratoCents(custom.vibratoDepthCents)
        engine.setTransposeSemitones(custom.transposeSemitones)
        engine.setReverbMix(custom.reverbMix)
        engine.setHarmonyMix(custom.harmonyMix)
        engine.setHarmonyVoicingMode(custom.harmonyVoicingMode)
        engine.setSubOctaveMix(custom.subOctaveMix)
        engine.setDoublerMix(custom.doublerMix)
        engine.setDelayMix(custom.delayMix)
        engine.setDelaySubdivision(custom.delaySubdivision)
        engine.setTubeDrive(custom.tubeDrive)
        engine.setBreathControlStrength(custom.breathControlStrength)
        engine.setStereoWidth(custom.stereoWidth)
        engine.setFormantSemitones(custom.formantSemitones)
        engine.setBypassAutoTune(false)
        _uiState.update {
            it.copy(
                selectedPreset = base,
                activeCustomPresetId = custom.id,
                retuneSpeedMs = custom.retuneSpeedMs,
                humanize = custom.humanize,
                flexTune = custom.flexTune,
                noteStabilizerMs = custom.noteStabilizerMs,
                noteTransitionMs = custom.noteTransitionMs,
                vibratoDepthCents = custom.vibratoDepthCents,
                transposeSemitones = custom.transposeSemitones,
                reverbMix = custom.reverbMix,
                harmonyMix = custom.harmonyMix,
                harmonyVoicingMode = HarmonyVoicingUi.fromOrdinal(custom.harmonyVoicingMode),
                subOctaveMix = custom.subOctaveMix,
                doublerMix = custom.doublerMix,
                delayMix = custom.delayMix,
                delaySubdivision = DelaySubdivisionUi.fromOrdinal(custom.delaySubdivision),
                tubeDrive = custom.tubeDrive,
                breathControlStrength = custom.breathControlStrength,
                stereoWidth = custom.stereoWidth,
                formantSemitones = custom.formantSemitones,
                bypassAutoTune = false
            )
        }
        viewModelScope.launch {
            preferencesStore.savePresetAndParameters(
                base.nativeOrdinal,
                custom.retuneSpeedMs,
                custom.reverbMix,
                custom.harmonyMix,
                custom.formantSemitones
            )
            preferencesStore.saveProChainParameters(
                humanize = custom.humanize,
                flexTune = custom.flexTune,
                noteStabilizerMs = custom.noteStabilizerMs,
                noteTransitionMs = custom.noteTransitionMs,
                vibratoDepthCents = custom.vibratoDepthCents,
                transposeSemitones = custom.transposeSemitones,
                harmonyVoicingMode = custom.harmonyVoicingMode,
                subOctaveMix = custom.subOctaveMix,
                doublerMix = custom.doublerMix,
                delayMix = custom.delayMix,
                delaySubdivision = custom.delaySubdivision,
                deEsserStrength = _uiState.value.deEsserStrength,
                plosiveShieldStrength = _uiState.value.plosiveShieldStrength,
                beatDuckingAmount = _uiState.value.beatDuckingAmount,
                noiseGateThresholdDb = _uiState.value.noiseGateThresholdDb
            )
        }
    }

    fun deleteCustomPreset(customId: String) {
        val updated = _uiState.value.customPresets.filterNot { it.id == customId }
        _uiState.update {
            it.copy(
                customPresets = updated,
                activeCustomPresetId = if (it.activeCustomPresetId == customId) null else it.activeCustomPresetId
            )
        }
        viewModelScope.launch {
            preferencesStore.saveCustomPresets(updated)
        }
    }

    fun selectInputDevice(deviceId: Int) {
        routingMonitor.selectInputDevice(deviceId)
    }

    fun selectPreset(preset: VocalPresetUi) {
        engine.setPreset(preset.nativeOrdinal)
        engine.setBypassAutoTune(false)
        _uiState.update {
            it.copy(
                selectedPreset = preset,
                activeCustomPresetId = null,
                retuneSpeedMs = preset.defaultRetuneMs,
                reverbMix = preset.defaultReverbMix,
                harmonyMix = preset.defaultHarmonyMix,
                formantSemitones = preset.defaultFormantSemitones,
                humanize = if (preset.isHardSnap) 0.0f else 0.22f,
                flexTune = 0.0f,
                noteStabilizerMs = 0.0f,
                noteTransitionMs = 0.0f,
                vibratoDepthCents = if (preset.nativeOrdinal == 2) 9.5f else 0.0f,
                transposeSemitones = 0.0f,
                harmonyVoicingMode = HarmonyVoicingUi.CHOIR_3RD_4TH,
                subOctaveMix = if (preset.nativeOrdinal == 8) 0.42f else 0.0f,
                doublerMix = if (preset.nativeOrdinal == 4) 0.35f else 0.14f,
                delayMix = if (preset.nativeOrdinal == 7) 0.34f else 0.08f,
                delaySubdivision = DelaySubdivisionUi.AUTO_ADAPTIVE,
                bypassAutoTune = false
            )
        }
        viewModelScope.launch {
            preferencesStore.savePresetAndParameters(
                preset.nativeOrdinal,
                preset.defaultRetuneMs,
                preset.defaultReverbMix,
                preset.defaultHarmonyMix,
                preset.defaultFormantSemitones
            )
        }
    }

    fun setAutoKeyEnabled(enabled: Boolean) {
        engine.setAutoKeyEnabled(enabled)
        engine.setCustomNoteMask(0)
        val s = _uiState.value
        if (!enabled) {
            engine.setKeyAndScale(s.selectedKey.pitchClass, s.selectedScale.nativeOrdinal)
        }
        _uiState.update { it.copy(autoKeyEnabled = enabled, customNoteMask = 0) }
        viewModelScope.launch {
            preferencesStore.saveKeyAndScale(enabled, s.selectedKey.pitchClass, s.selectedScale.nativeOrdinal)
        }
    }

    fun selectKey(key: MusicalKey) {
        val scale = _uiState.value.selectedScale
        engine.setAutoKeyEnabled(false)
        engine.setKeyAndScale(key.pitchClass, scale.nativeOrdinal)
        _uiState.update { it.copy(autoKeyEnabled = false, selectedKey = key, customNoteMask = 0) }
        viewModelScope.launch {
            preferencesStore.saveKeyAndScale(false, key.pitchClass, scale.nativeOrdinal)
        }
    }

    fun selectScale(scale: MusicalScale) {
        val key = _uiState.value.selectedKey
        engine.setAutoKeyEnabled(false)
        engine.setKeyAndScale(key.pitchClass, scale.nativeOrdinal)
        _uiState.update { it.copy(autoKeyEnabled = false, selectedScale = scale, customNoteMask = 0) }
        viewModelScope.launch {
            preferencesStore.saveKeyAndScale(false, key.pitchClass, scale.nativeOrdinal)
        }
    }

    /**
     * Long-press Note Bypass (v2.2): Toggles an individual semitone pitch class (C..B)
     * in or out of the active Auto-Tune scale target mask (never allows all 12 notes to turn off).
     */
    fun toggleScaleNoteBypass(noteKey: MusicalKey) {
        val s = _uiState.value
        val currentMask = when {
            s.customNoteMask in 1..0x0FFF -> s.customNoteMask
            s.engineRunning && s.telemetry.effectivePitchClassMask in 1..0x0FFF -> s.telemetry.effectivePitchClassMask
            else -> s.selectedScale.defaultPitchClassMask(s.selectedKey)
        }
        val bit = 1 shl noteKey.pitchClass
        val nextMask = (currentMask xor bit) and 0x0FFF
        if (nextMask == 0) return // Must keep at least 1 active pitch target!

        engine.setAutoKeyEnabled(false)
        engine.setCustomNoteMask(nextMask)
        val enabledNow = (nextMask and bit) != 0
        _uiState.update {
            it.copy(
                autoKeyEnabled = false,
                customNoteMask = nextMask,
                telemetry = it.telemetry.copy(effectivePitchClassMask = nextMask),
                statusBannerMessage = if (enabledNow) {
                    "Note ${noteKey.label} enabled in custom scale"
                } else {
                    "Note ${noteKey.label} bypassed (snaps to neighboring scale note)"
                }
            )
        }
        viewModelScope.launch {
            preferencesStore.saveKeyAndScale(
                autoKey = false,
                rootKeyPc = s.selectedKey.pitchClass,
                scaleOrdinal = s.selectedScale.nativeOrdinal,
                customNoteMask = nextMask
            )
        }
        clearBannerAfterDelay()
    }

    fun setStudioViewMode(mode: StudioViewMode) {
        if (_uiState.value.viewMode == mode) return
        _uiState.update {
            it.copy(
                viewMode = mode,
                statusBannerMessage = if (mode == StudioViewMode.NORMAL) {
                    "Normal View: Simple 1-tap Auto-Tune ready"
                } else {
                    "Pro Studio View: Full Pitch, Formant, FX Send & MIDI Console unlocked"
                }
            )
        }
        viewModelScope.launch {
            preferencesStore.saveStudioViewMode(mode)
        }
        clearBannerAfterDelay()
    }

    /**
     * Normal-Mode Perceptual Macro 1 (`TUNE EFFECT` 0..100%):
     * Coordinates Retune Speed + Correction Amount + Flex-Tune + Humanize together so layperson
     * users glide seamlessly from invisible natural polish (0%) to radio pop (55%) to full T-Pain snap (100%)
     * without ever encountering harsh warbling!
     */
    fun setSimpleTuneIntensity(intensity01: Float) {
        val t = intensity01.coerceIn(0f, 1f)
        // Non-linear perceptual curve: 0% -> 95ms, 50% -> 24ms, 85% -> 4ms, 100% -> 0ms
        val inv = 1f - t
        val retuneMs = (95f * inv * inv).coerceIn(0f, 95f)
        val amount = (0.68f + 0.32f * t).coerceIn(0.68f, 1.0f)
        val humanize = (0.45f * inv).coerceIn(0f, 0.45f)
        val flex = (0.35f * inv).coerceIn(0f, 0.35f)

        engine.setBypassAutoTune(false)
        engine.setRetuneSpeedMs(retuneMs)
        engine.setCorrectionAmount(amount)
        engine.setHumanize(humanize)
        engine.setFlexTune(flex)
        _uiState.update {
            it.copy(
                bypassAutoTune = false,
                retuneSpeedMs = retuneMs,
                humanize = humanize,
                flexTune = flex
            )
        }
        persistMacros()
        persistProChain()
    }

    /**
     * Normal-Mode Perceptual Macro 2 (`ECHO & SPACE` 0..100%):
     * Coordinates lush Plate Reverb + subtle Vocal-Ducked Ping-Pong Echo together.
     */
    fun setSimpleSpaceMacro(space01: Float) {
        val s = space01.coerceIn(0f, 1f)
        val rev = (s * 0.48f).coerceIn(0f, 0.55f)
        val dly = (s * 0.24f).coerceIn(0f, 0.40f)
        engine.setReverbMix(rev)
        engine.setDelayMix(dly)
        _uiState.update {
            it.copy(
                reverbMix = rev,
                delayMix = dly
            )
        }
        persistMacros()
        persistProChain()
    }

    fun setHumanize(humanize01: Float) {
        val clamped = humanize01.coerceIn(0f, 1f)
        engine.setHumanize(clamped)
        _uiState.update { it.copy(humanize = clamped) }
        persistProChain()
    }

    fun setFlexTune(flex01: Float) {
        val clamped = flex01.coerceIn(0f, 1f)
        engine.setFlexTune(clamped)
        _uiState.update { it.copy(flexTune = clamped) }
        persistProChain()
    }

    fun setNoteStabilizerMs(stabMs: Float) {
        val clamped = stabMs.coerceIn(0f, 120f)
        engine.setNoteStabilizerMs(clamped)
        _uiState.update { it.copy(noteStabilizerMs = clamped) }
        persistProChain()
    }

    fun setNoteTransitionMs(transitionMs: Float) {
        val clamped = transitionMs.coerceIn(0f, 200f)
        engine.setNoteTransitionMs(clamped)
        _uiState.update { it.copy(noteTransitionMs = clamped) }
        persistProChain()
    }

    fun setHarmonyVoicingMode(mode: HarmonyVoicingUi) {
        engine.setHarmonyVoicingMode(mode.nativeOrdinal)
        _uiState.update { it.copy(harmonyVoicingMode = mode) }
        persistProChain()
    }

    fun setSustainedVibratoCents(cents: Float) {
        val clamped = cents.coerceIn(0f, 35f)
        engine.setSustainedVibratoCents(clamped)
        _uiState.update { it.copy(vibratoDepthCents = clamped) }
        persistProChain()
    }

    fun setTransposeSemitones(semitones: Float) {
        val snapped = kotlin.math.round(semitones.coerceIn(-12f, 12f))
        engine.setTransposeSemitones(snapped)
        _uiState.update { it.copy(transposeSemitones = snapped) }
        persistProChain()
    }

    fun setSubOctaveMix(mix01: Float) {
        val clamped = mix01.coerceIn(0f, 0.60f)
        engine.setSubOctaveMix(clamped)
        _uiState.update { it.copy(subOctaveMix = clamped) }
        persistProChain()
    }

    fun setDoublerMix(mix01: Float) {
        val clamped = mix01.coerceIn(0f, 0.65f)
        engine.setDoublerMix(clamped)
        _uiState.update { it.copy(doublerMix = clamped) }
        persistProChain()
    }

    fun setDelayMix(mix01: Float) {
        val clamped = mix01.coerceIn(0f, 0.50f)
        engine.setDelayMix(clamped)
        _uiState.update { it.copy(delayMix = clamped) }
        persistProChain()
    }

    fun setDelaySubdivision(subdiv: DelaySubdivisionUi) {
        engine.setDelaySubdivision(subdiv.nativeOrdinal)
        _uiState.update { it.copy(delaySubdivision = subdiv) }
        persistProChain()
    }

    fun setDeEsserStrength(strength01: Float) {
        val clamped = strength01.coerceIn(0f, 1f)
        engine.setDeEsserStrength(clamped)
        _uiState.update { it.copy(deEsserStrength = clamped) }
        persistProChain()
    }

    fun onDeEsserCrossoverChange(frequencyHz: Float) {
        val frequency = frequencyHz.coerceIn(3000f, 9000f)
        engine.setDeEsserCrossoverHz(frequency)
        _uiState.update { it.copy(deEsserCrossoverHz = frequency) }
        viewModelScope.launch { preferencesStore.saveDeEsserCrossoverHz(frequency) }
    }

    fun onTubeDriveChange(value: Float) {
        val v = value.coerceIn(0f, 1f)
        engine.setTubeDrive(v)
        _uiState.update { it.copy(tubeDrive = v) }
        persistProChain()
    }

    fun onBreathControlChange(value: Float) {
        val v = value.coerceIn(0f, 1f)
        engine.setBreathControlStrength(v)
        _uiState.update { it.copy(breathControlStrength = v) }
        persistProChain()
    }

    fun onStereoWidthChange(value: Float) {
        val v = value.coerceIn(0f, 1.5f)
        engine.setStereoWidth(v)
        _uiState.update { it.copy(stereoWidth = v) }
        persistProChain()
    }

    fun setPlosiveShieldStrength(strength01: Float) {
        val clamped = strength01.coerceIn(0f, 1f)
        engine.setPlosiveShieldStrength(clamped)
        _uiState.update { it.copy(plosiveShieldStrength = clamped) }
        persistProChain()
    }

    fun setBeatDuckingAmount(amount01: Float) {
        val clamped = amount01.coerceIn(0f, 1f)
        engine.setBeatDuckingAmount(clamped)
        _uiState.update { it.copy(beatDuckingAmount = clamped) }
        persistProChain()
    }

    fun resetVocalCoachStats() {
        resetCoachStatsRequested = true
        _uiState.update {
            it.copy(
                sessionPitchAccuracyPct = 0,
                sessionLowestMidi = 0,
                sessionHighestMidi = 0,
                sessionVoicedFrames = 0
            )
        }
    }

    fun setNoiseGateThresholdDb(thresholdDb: Float) {
        val clamped = thresholdDb.coerceIn(-65f, -28f)
        engine.setNoiseGateThresholdDb(clamped)
        _uiState.update { it.copy(noiseGateThresholdDb = clamped) }
        persistProChain()
    }

    private fun persistProChain() {
        val s = _uiState.value
        viewModelScope.launch {
            preferencesStore.saveProChainParameters(
                humanize = s.humanize,
                flexTune = s.flexTune,
                noteStabilizerMs = s.noteStabilizerMs,
                noteTransitionMs = s.noteTransitionMs,
                vibratoDepthCents = s.vibratoDepthCents,
                transposeSemitones = s.transposeSemitones,
                harmonyVoicingMode = s.harmonyVoicingMode.nativeOrdinal,
                subOctaveMix = s.subOctaveMix,
                doublerMix = s.doublerMix,
                delayMix = s.delayMix,
                delaySubdivision = s.delaySubdivision.nativeOrdinal,
                deEsserStrength = s.deEsserStrength,
                plosiveShieldStrength = s.plosiveShieldStrength,
                tubeDrive = s.tubeDrive,
                breathControlStrength = s.breathControlStrength,
                stereoWidth = s.stereoWidth,
                beatDuckingAmount = s.beatDuckingAmount,
                noiseGateThresholdDb = s.noiseGateThresholdDb
            )
        }
    }

    fun setRetuneSpeedMs(ms: Float) {
        val clamped = ms.coerceIn(0f, 150f)
        engine.setRetuneSpeedMs(clamped)
        _uiState.update { it.copy(retuneSpeedMs = clamped) }
        persistMacros()
    }

    fun setReverbMix(mix: Float) {
        val clamped = mix.coerceIn(0f, 0.60f)
        engine.setReverbMix(clamped)
        _uiState.update { it.copy(reverbMix = clamped) }
        persistMacros()
    }

    fun setHarmonyMix(mix: Float) {
        val clamped = mix.coerceIn(0f, 0.60f)
        engine.setHarmonyMix(clamped)
        _uiState.update { it.copy(harmonyMix = clamped) }
        persistMacros()
    }

    fun setFormantSemitones(semitones: Float) {
        val clamped = semitones.coerceIn(-4.0f, 4.0f)
        engine.setFormantSemitones(clamped)
        _uiState.update { it.copy(formantSemitones = clamped) }
        persistMacros()
    }

    private fun persistMacros() {
        val s = _uiState.value
        viewModelScope.launch {
            preferencesStore.saveMacroOverrides(
                s.retuneSpeedMs,
                s.reverbMix,
                s.harmonyMix,
                s.formantSemitones
            )
        }
    }

    fun toggleDenoiser() {
        val next = !_uiState.value.denoiserEnabled
        engine.setDenoiserEnabled(next)
        _uiState.update { it.copy(denoiserEnabled = next) }
        viewModelScope.launch {
            preferencesStore.saveDenoiserEnabled(next)
        }
    }

    fun onDenoiserSuppressionChange(amount01: Float) {
        val amount = amount01.coerceIn(0f, 1f)
        engine.setDenoiserSuppressionAmount(amount)
        _uiState.update { it.copy(denoiserSuppressionAmount = amount) }
        viewModelScope.launch { preferencesStore.saveDenoiserSuppressionAmount(amount) }
    }

    fun toggleLyricsPad() {
        _uiState.update { it.copy(showLyricsPad = !it.showLyricsPad) }
    }

    fun updateLyricsText(text: String) {
        _uiState.update { it.copy(lyricsText = text) }
        viewModelScope.launch {
            preferencesStore.saveLyricsText(text)
        }
    }

    fun toggleBypassAutoTune() {
        val next = !_uiState.value.bypassAutoTune
        engine.setBypassAutoTune(next)
        _uiState.update { it.copy(bypassAutoTune = next) }
    }

    fun toggleLiveMonitor() {
        val next = !_uiState.value.liveMonitorEnabled
        val route = _uiState.value.route
        engine.setMonitoringMuted(route.requiresHeadphonePrompt)
        engine.setVocalEarMonitorMuted(!next)
        _uiState.update {
            it.copy(
                liveMonitorEnabled = next,
                statusBannerMessage = if (next) {
                    "Live software vocal ear-monitor ON"
                } else {
                    "Direct Monitor ON (Software vocal ear-loop muted; Beat + Pitch + Recording stay live)"
                }
            )
        }
        clearBannerAfterDelay()
    }

    fun setVocalVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1.5f)
        engine.setVocalVolume(clamped)
        _uiState.update { it.copy(vocalVolume = clamped) }
        viewModelScope.launch {
            preferencesStore.saveVocalVolume(clamped)
        }
    }

    fun setInstrumentalVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1.3f)
        engine.setInstrumentalVolume(clamped)
        _uiState.update { it.copy(instrumentalVolume = clamped) }
    }

    fun loadInstrumentalUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDecodingInstrumental = true,
                    statusBannerMessage = "Analyzing song key & BPM..."
                )
            }
            val context = getApplication<Application>().applicationContext
            val preservedSourcePath = withContext(Dispatchers.IO) {
                runCatching {
                    val sourceDir = File(context.filesDir, "editor_sources/instrumentals").apply { mkdirs() }
                    val suffix = (context.contentResolver.getType(uri)?.substringAfter('/') ?: "audio")
                        .filter { it.isLetterOrDigit() }.take(12).ifBlank { "audio" }
                    val destination = File(sourceDir, "instrumental_${System.currentTimeMillis()}.$suffix")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        destination.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Could not open selected instrumental")
                    destination.absolutePath
                }.getOrNull()
            }
            val result = InstrumentalDecoder.decodeFromUri(context, uri)
            result.fold(
                onSuccess = { decoded ->
                    val keyMeta = engine.loadInstrumental(
                        pcmData = decoded.interleavedSamples,
                        numFrames = decoded.numFrames,
                        channels = decoded.channels,
                        sampleRate = decoded.sampleRate,
                        autoApplyKey = true
                    )
                    val keyLocked = keyMeta.size >= 3 && keyMeta[2] == 1
                    val detKey = if (keyLocked) MusicalKey.fromPitchClass(keyMeta[0]) else null
                    val detScale = if (keyLocked) MusicalScale.fromOrdinal(keyMeta[1]) else null
                    val detBpm = if (keyMeta.size >= 4) keyMeta[3].coerceIn(65, 190) else 120

                    val info = InstrumentalTrackInfo(
                        title = decoded.title,
                        durationSec = decoded.durationSec,
                        waveformPeaks = decoded.waveformPeaks,
                        detectedKey = detKey,
                        detectedScale = detScale,
                        detectedBpm = detBpm,
                        sourcePath = preservedSourcePath,
                        sampleRateHz = decoded.sampleRate
                    )

                    engine.setInstrumentalPitchSemitones(0f)

                    _uiState.update { prev ->
                        prev.copy(
                            isDecodingInstrumental = false,
                            instrumentalTrack = info,
                            instrumentalPitchSemitones = 0,
                            loopMarkerStart01 = null,
                            loopMarkerEnd01 = null,
                            selectedKey = detKey ?: prev.selectedKey,
                            selectedScale = detScale ?: prev.selectedScale,
                            autoKeyEnabled = if (keyLocked) false else prev.autoKeyEnabled,
                            statusBannerMessage = if (detKey != null && detScale != null) {
                                "Locked Key: ${detKey.label} ${detScale.shortLabel} • $detBpm BPM"
                            } else {
                                "Instrumental ready ($detBpm BPM): ${decoded.title}"
                            }
                        )
                    }
                    clearBannerAfterDelay()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isDecodingInstrumental = false,
                            statusBannerMessage = "Could not load audio: ${err.message ?: "Unsupported format"}"
                        )
                    }
                    clearBannerAfterDelay()
                }
            )
        }
    }

    fun removeInstrumental() {
        engine.clearInstrumentalLoopRegion()
        engine.setInstrumentalLooping(false)
        engine.setInstrumentalPitchSemitones(0f)
        engine.clearInstrumental()
        _uiState.update {
            it.copy(
                instrumentalTrack = null,
                instrumentalPitchSemitones = 0,
                loopMarkerStart01 = null,
                loopMarkerEnd01 = null,
                autoKeyEnabled = true
            )
        }
        engine.setAutoKeyEnabled(true)
    }

    /**
     * v4.3 Pro Beat Key-Capo (`-6..+6` semitones):
     * Shifts the instrumental backing track pitch cleanly AND automatically shifts the Auto-Tune
     * `Root Key` (and scales BPM proportionally) so vocal pitch correction stays 100% locked to the beat!
     */
    fun setInstrumentalPitchSemitones(semitones: Int) {
        val clamped = semitones.coerceIn(-6, 6)
        val prevShift = _uiState.value.instrumentalPitchSemitones
        if (clamped == prevShift) return
        val delta = clamped - prevShift

        engine.setInstrumentalPitchSemitones(clamped.toFloat())
        val s = _uiState.value
        val track = s.instrumentalTrack
        val baseKey = track?.detectedKey
        val nextKey = if (baseKey != null) {
            MusicalKey.fromPitchClass(baseKey.pitchClass + clamped)
        } else {
            val activePc = if (s.autoKeyEnabled) s.telemetry.activeKey.pitchClass else s.selectedKey.pitchClass
            MusicalKey.fromPitchClass(activePc + delta)
        }
        val nextScale = track?.detectedScale ?: s.selectedScale

        if (track != null) {
            val scaledBpm = (track.detectedBpm.toFloat() * Math.pow(2.0, clamped / 12.0).toFloat())
                .coerceIn(65f, 190f)
            engine.setManualBpm(scaledBpm)
        }

        engine.setAutoKeyEnabled(false)
        engine.setKeyAndScale(nextKey.pitchClass, nextScale.nativeOrdinal)
        _uiState.update {
            it.copy(
                instrumentalPitchSemitones = clamped,
                autoKeyEnabled = false,
                selectedKey = nextKey,
                selectedScale = nextScale,
                customNoteMask = 0,
                statusBannerMessage = if (clamped == 0) {
                    "Beat pitch reset to 0 st • Key: ${nextKey.label} ${nextScale.shortLabel}"
                } else {
                    val sign = if (clamped > 0) "+" else ""
                    "Beat Capo ${sign}${clamped} st → Auto-Tune locked to ${nextKey.label} ${nextScale.shortLabel}"
                }
            )
        }
        viewModelScope.launch {
            preferencesStore.saveKeyAndScale(false, nextKey.pitchClass, nextScale.nativeOrdinal)
        }
        clearBannerAfterDelay()
    }

    fun toggleMetronome() {
        val next = !_uiState.value.metronomeEnabled
        engine.setMetronomeEnabled(next)
        _uiState.update {
            it.copy(
                metronomeEnabled = next,
                statusBannerMessage = if (next) {
                    "BPM Metronome Click ON (Headphone Ear-Monitor only — never recorded)"
                } else {
                    "BPM Metronome Click OFF"
                }
            )
        }
        clearBannerAfterDelay()
    }

    fun toggleReferenceTone() {
        val next = !_uiState.value.referenceToneEnabled
        engine.setReferenceToneEnabled(next)
        val s = _uiState.value
        val activeRoot = if (s.autoKeyEnabled) s.telemetry.activeKey else s.selectedKey
        _uiState.update {
            it.copy(
                referenceToneEnabled = next,
                statusBannerMessage = if (next) {
                    "Root Reference Tone ON (${activeRoot.label}4 — Headphone Monitor only)"
                } else {
                    "Root Reference Tone OFF"
                }
            )
        }
        clearBannerAfterDelay()
    }

    /**
     * v4.3 Recall Recorded Take Chain into Live Studio Console:
     * Restores the exact Preset, Key/Scale, 12-note Custom Mask, and all Pro Pitch/FX sliders
     * stored in a saved take's `.meta.json` sidecar directly onto the live studio rack!
     */
    fun loadTakeChainIntoLiveStudio(take: RecordedTake) {
        val basePreset = BuiltInPresets.fromOrdinal(take.presetOrdinal)
        val key = MusicalKey.fromPitchClass(take.rootKeyPitchClass)
        val scale = MusicalScale.fromOrdinal(take.scaleOrdinal)

        val retune = if (take.retuneSpeedMs >= 0f) take.retuneSpeedMs else basePreset.defaultRetuneMs
        val hum = if (take.humanize >= 0f) take.humanize else (if (basePreset.isHardSnap) 0f else 0.22f)
        val flex = if (take.flexTune >= 0f) take.flexTune else 0f
        val stab = if (take.noteStabilizerMs >= 0f) take.noteStabilizerMs else 0f
        val trans = if (take.noteTransitionMs >= 0f) take.noteTransitionMs else 0f
        val vib = if (take.vibratoDepthCents >= 0f) take.vibratoDepthCents else (if (basePreset.nativeOrdinal == 2) 9.5f else 0f)
        val transpose = take.transposeSemitones.coerceIn(-12f, 12f)
        val formant = if (take.formantSemitones > -50f) take.formantSemitones else basePreset.defaultFormantSemitones
        val rev = if (take.reverbMix >= 0f) take.reverbMix else basePreset.defaultReverbMix
        val harm = if (take.harmonyMix >= 0f) take.harmonyMix else basePreset.defaultHarmonyMix
        val voicing = HarmonyVoicingUi.fromOrdinal(take.harmonyVoicingMode)
        val subOct = if (take.subOctaveMix >= 0f) take.subOctaveMix else (if (basePreset.nativeOrdinal == 8) 0.42f else 0f)
        val dbl = if (take.doublerMix >= 0f) take.doublerMix else (if (basePreset.nativeOrdinal == 4) 0.35f else 0.14f)
        val dly = if (take.delayMix >= 0f) take.delayMix else (if (basePreset.nativeOrdinal == 7) 0.34f else 0.08f)
        val dlySubdiv = DelaySubdivisionUi.fromOrdinal(take.delaySubdivision)
        val beatDuck = take.beatDuckingAmount.coerceIn(0f, 1f)
        val tube = take.tubeDrive.coerceIn(0f, 1f)
        val breath = take.breathControlStrength.coerceIn(0f, 1f)
        val stereoWidth = take.stereoWidth.coerceIn(0f, 1.5f)
        val beatCapo = kotlin.math.round(take.backingPitchSemitones).toInt().coerceIn(-6, 6)

        engine.setPreset(basePreset.nativeOrdinal)
        engine.setAutoKeyEnabled(false)
        engine.setKeyAndScale(key.pitchClass, scale.nativeOrdinal)
        engine.setCustomNoteMask(take.customNoteMask)
        if (_uiState.value.instrumentalTrack != null) {
            engine.setInstrumentalPitchSemitones(beatCapo.toFloat())
            val scaledBpm = (_uiState.value.instrumentalTrack!!.detectedBpm.toFloat() *
                Math.pow(2.0, beatCapo / 12.0).toFloat()).coerceIn(65f, 190f)
            engine.setManualBpm(scaledBpm)
        }
        engine.setRetuneSpeedMs(retune)
        engine.setHumanize(hum)
        engine.setFlexTune(flex)
        engine.setNoteStabilizerMs(stab)
        engine.setNoteTransitionMs(trans)
        engine.setSustainedVibratoCents(vib)
        engine.setTransposeSemitones(transpose)
        engine.setFormantSemitones(formant)
        engine.setReverbMix(rev)
        engine.setHarmonyMix(harm)
        engine.setHarmonyVoicingMode(voicing.nativeOrdinal)
        engine.setSubOctaveMix(subOct)
        engine.setDoublerMix(dbl)
        engine.setDelayMix(dly)
        engine.setDelaySubdivision(dlySubdiv.nativeOrdinal)
        engine.setBeatDuckingAmount(beatDuck)
        engine.setTubeDrive(tube)
        engine.setBreathControlStrength(breath)
        engine.setStereoWidth(stereoWidth)
        engine.setBypassAutoTune(false)

        _uiState.update {
            it.copy(
                selectedPreset = basePreset,
                activeCustomPresetId = null,
                autoKeyEnabled = false,
                selectedKey = key,
                selectedScale = scale,
                customNoteMask = take.customNoteMask,
                instrumentalPitchSemitones = if (it.instrumentalTrack != null) beatCapo else it.instrumentalPitchSemitones,
                retuneSpeedMs = retune,
                humanize = hum,
                flexTune = flex,
                noteStabilizerMs = stab,
                noteTransitionMs = trans,
                vibratoDepthCents = vib,
                transposeSemitones = transpose,
                formantSemitones = formant,
                reverbMix = rev,
                harmonyMix = harm,
                harmonyVoicingMode = voicing,
                subOctaveMix = subOct,
                doublerMix = dbl,
                delayMix = dly,
                delaySubdivision = dlySubdiv,
                beatDuckingAmount = beatDuck,
                tubeDrive = tube,
                breathControlStrength = breath,
                stereoWidth = stereoWidth,
                bypassAutoTune = false,
                showTakesSheet = false,
                statusBannerMessage = "Loaded '${take.title}' vocal chain (${key.label} ${scale.shortLabel} • ${take.effectivePresetLabel})!"
            )
        }
        persistMacros()
        persistProChain()
        viewModelScope.launch {
            preferencesStore.saveKeyAndScale(false, key.pitchClass, scale.nativeOrdinal, take.customNoteMask)
        }
        clearBannerAfterDelay()
    }

    fun toggleInstrumentalPlayback() {
        val current = _uiState.value
        if (current.instrumentalTrack == null) return
        if (current.route.requiresHeadphonePrompt) return
        engine.setInstrumentalPlaying(!current.telemetry.backingPlaying)
    }

    fun toggleInstrumentalLooping() {
        val next = !_uiState.value.telemetry.backingLooping
        if (!next) {
            engine.clearInstrumentalLoopRegion()
        }
        engine.setInstrumentalLooping(next)
        _uiState.update {
            it.copy(
                loopMarkerStart01 = if (next) it.loopMarkerStart01 else null,
                loopMarkerEnd01 = if (next) it.loopMarkerEnd01 else null,
                statusBannerMessage = if (next) "Instrumental loop ON" else "Instrumental loop OFF"
            )
        }
        clearBannerAfterDelay()
    }

    fun cycleAbSectionLoop() {
        val s = _uiState.value
        if (s.instrumentalTrack == null) return
        val curPos = s.telemetry.backingProgress.coerceIn(0f, 1f)
        val a = s.loopMarkerStart01
        val b = s.loopMarkerEnd01

        when {
            a == null -> {
                _uiState.update {
                    it.copy(
                        loopMarkerStart01 = curPos,
                        loopMarkerEnd01 = null,
                        statusBannerMessage = "Loop Point A set — tap 'SET B' at end of hook/verse!"
                    )
                }
            }
            b == null -> {
                val start01 = minOf(a, curPos)
                val end01 = maxOf(a, curPos)
                if (end01 - start01 < 0.015f) {
                    engine.clearInstrumentalLoopRegion()
                    _uiState.update {
                        it.copy(
                            loopMarkerStart01 = null,
                            loopMarkerEnd01 = null,
                            statusBannerMessage = "A-B section too short — cleared loop markers"
                        )
                    }
                } else {
                    engine.setInstrumentalLoopRegion(start01, end01)
                    engine.seekInstrumental(start01)
                    _uiState.update {
                        it.copy(
                            loopMarkerStart01 = start01,
                            loopMarkerEnd01 = end01,
                            statusBannerMessage = "A–B Section Loop active! Tap 'A-B' again to clear."
                        )
                    }
                }
            }
            else -> {
                engine.clearInstrumentalLoopRegion()
                engine.setInstrumentalLooping(false)
                _uiState.update {
                    it.copy(
                        loopMarkerStart01 = null,
                        loopMarkerEnd01 = null,
                        statusBannerMessage = "Cleared A–B section loop"
                    )
                }
            }
        }
        clearBannerAfterDelay()
    }

    fun toggleCountIn() {
        val next = !_uiState.value.countInEnabled
        _uiState.update {
            it.copy(
                countInEnabled = next,
                statusBannerMessage = if (next) {
                    "4-Beat Studio Count-In ON (clicks before recording starts)"
                } else {
                    "Instant Recording ON (0-beat count-in)"
                }
            )
        }
        clearBannerAfterDelay()
    }

    fun seekInstrumental(pos01: Float) {
        engine.seekInstrumental(pos01.coerceIn(0f, 1f))
    }

    fun toggleOverdubLayer(take: RecordedTake) {
        val curId = _uiState.value.activeOverdubTakeId
        if (curId == take.id) {
            clearOverdubLayer()
            return
        }
        takeRepository.stopPreview()
        viewModelScope.launch {
            val s = _uiState.value
            val dryPath = take.dryStemPath
            val overdubWavPath = if (!dryPath.isNullOrBlank() && s.instrumentalTrack != null) {
                // Render a pure vocal-only tuned overdub stem so layering ad-libs/doubles NEVER doubles the beat!
                val context = getApplication<Application>().applicationContext
                val ovdDir = File(context.cacheDir, "overdubs").apply { mkdirs() }
                val ovdFile = File(ovdDir, "${File(take.filePath).nameWithoutExtension}.overdub.wav")
                val basePreset = BuiltInPresets.fromOrdinal(take.presetOrdinal)
                val rendered = withContext(Dispatchers.Default) {
                    engine.renderNonDestructiveTake(
                        dryStemPath = dryPath,
                        outputWavPath = ovdFile.absolutePath,
                        presetOrdinal = basePreset.nativeOrdinal,
                        rootKey = take.rootKeyPitchClass,
                        scaleOrdinal = take.scaleOrdinal,
                        customNoteMask = take.customNoteMask,
                        retuneSpeedMs = if (take.retuneSpeedMs >= 0f) take.retuneSpeedMs else basePreset.defaultRetuneMs,
                        humanize = take.humanize,
                        flexTune = take.flexTune,
                        noteStabilizerMs = take.noteStabilizerMs,
                        noteTransitionMs = take.noteTransitionMs,
                        vibratoDepthCents = take.vibratoDepthCents,
                        transposeSemitones = take.transposeSemitones,
                        formantSemitones = take.formantSemitones,
                        harmonyMix = if (take.harmonyMix >= 0f) take.harmonyMix else basePreset.defaultHarmonyMix,
                        harmonyVoicingMode = take.harmonyVoicingMode,
                        reverbMix = if (take.reverbMix >= 0f) take.reverbMix else basePreset.defaultReverbMix,
                        subOctaveMix = take.subOctaveMix,
                        doublerMix = take.doublerMix,
                        delayMix = take.delayMix,
                        delaySubdivision = take.delaySubdivision,
                        vocalVolume = 1.0f,
                        backingVolume = 0f,
                        beatDuckingAmount = 0f,
                        tubeDrive = take.tubeDrive,
                        stereoWidth = take.stereoWidth,
                        backingStartFrame = 0.0,
                        includeBackingTrack = false,
                        enableDenoiser = take.offlineCleanDenoise,
                        denoiserSuppressionAmount = s.denoiserSuppressionAmount * (if (s.route.micProfile == MicProfileType.EXTERNAL_USB_MIC) 0.25f else 0.65f),
                        latencyShiftMode = 1, // Shift vocal to align dead-on live BackingTrackPlayer!
                        bitsPerSample = 16
                    )
                }
                if (rendered && ovdFile.exists()) ovdFile.absolutePath else take.filePath
            } else {
                take.filePath
            }

            val ok = engine.loadOverdubReference(overdubWavPath, take.backingStartFrame)
            if (ok) {
                _uiState.update {
                    it.copy(
                        activeOverdubTakeId = take.id,
                        activeOverdubTitle = take.title,
                        showTakesSheet = false,
                        playingTakeId = null,
                        statusBannerMessage = "Overdub ready: '${take.title}' vocal stem synced to beat!"
                    )
                }
            } else {
                _uiState.update { it.copy(statusBannerMessage = "Could not load take for overdub") }
            }
            clearBannerAfterDelay()
        }
    }

    fun clearOverdubLayer() {
        engine.clearOverdubReference()
        _uiState.update {
            it.copy(activeOverdubTakeId = null, activeOverdubTitle = null)
        }
    }

    fun toggleRecordingTake() {
        val state = _uiState.value
        if (state.telemetry.isRecording) {
            stopRecordingTake()
            return
        }

        if (!state.hasMicPermission || state.route.requiresHeadphonePrompt) {
            return
        }

        takeRepository.stopPreview()
        if (!state.engineRunning) {
            startLiveAudioIfPermitted()
        }

        val outFile = takeRepository.createNewTakeFile()
        currentRecordingFile = outFile
        val hasBeat = state.instrumentalTrack != null
        val syncStartBeat = hasBeat && !state.telemetry.backingPlaying
        val countInBeats = if (state.countInEnabled) 4 else 0

        ChuneAudioForegroundService.start(getApplication())
        val started = engine.startRecording(outFile.absolutePath, syncStartBeat, countInBeats)
        if (!started) {
            ChuneAudioForegroundService.stop(getApplication())
            currentRecordingFile = null
            _uiState.update { it.copy(statusBannerMessage = "Unable to start recording") }
            clearBannerAfterDelay()
        }
    }

    private fun stopRecordingTake() {
        engine.stopRecording()
        ChuneAudioForegroundService.stop(getApplication())

        val recFile = currentRecordingFile
        currentRecordingFile = null

        // If user cancelled during the 4-beat count-in (0 audio frames -> <= 44-byte RIFF header),
        // clean up the empty orphan WAV + dry stem files instead of writing orphan metadata!
        val wasCancelledBeforeAudio = recFile == null || !recFile.exists() || recFile.length() <= 44L
        if (wasCancelledBeforeAudio) {
            if (recFile != null) {
                runCatching { recFile.delete() }
                runCatching {
                    File(recFile.parentFile, "${recFile.nameWithoutExtension}.dry.wav").delete()
                }
                runCatching {
                    File(recFile.parentFile, "${recFile.nameWithoutExtension}.meta.json").delete()
                }
            }
            if (_uiState.value.instrumentalTrack != null) {
                engine.setInstrumentalPlaying(false)
            }
            refreshSavedTakes()
            _uiState.update {
                it.copy(statusBannerMessage = "Count-in cancelled — no take recorded.")
            }
            clearBannerAfterDelay()
            return
        }

        val s = _uiState.value
        val effectiveKey = if (s.autoKeyEnabled) s.telemetry.activeKey.pitchClass else s.selectedKey.pitchClass
        val effectiveScale = if (s.autoKeyEnabled) s.telemetry.activeScale.nativeOrdinal else s.selectedScale.nativeOrdinal
        val activeCustom = s.customPresets.firstOrNull { it.id == s.activeCustomPresetId }
        takeRepository.writeTakeMetadata(
            masterWavFile = recFile!!,
            presetOrdinal = s.selectedPreset.nativeOrdinal,
            backingStartFrame = engine.getLastRecordingBackingStartFrame(),
            rootKeyPitchClass = effectiveKey,
            scaleOrdinal = effectiveScale,
            customNoteMask = s.customNoteMask,
            customPresetLabel = activeCustom?.name,
            retuneSpeedMs = s.retuneSpeedMs,
            humanize = s.humanize,
            flexTune = s.flexTune,
            noteStabilizerMs = s.noteStabilizerMs,
            noteTransitionMs = s.noteTransitionMs,
            vibratoDepthCents = s.vibratoDepthCents,
            transposeSemitones = s.transposeSemitones,
            reverbMix = s.reverbMix,
            harmonyMix = s.harmonyMix,
            harmonyVoicingMode = s.harmonyVoicingMode.nativeOrdinal,
            subOctaveMix = s.subOctaveMix,
            doublerMix = s.doublerMix,
            delayMix = s.delayMix,
            delaySubdivision = s.delaySubdivision.nativeOrdinal,
            formantSemitones = s.formantSemitones,
            backingPitchSemitones = s.instrumentalPitchSemitones.toFloat(),
            beatDuckingAmount = s.beatDuckingAmount,
            tubeDrive = s.tubeDrive,
            breathControlStrength = s.breathControlStrength,
            stereoWidth = s.stereoWidth,
        )

        if (_uiState.value.instrumentalTrack != null) {
            engine.setInstrumentalPlaying(false)
        }
        refreshSavedTakes()
        _uiState.update {
            it.copy(statusBannerMessage = "Take + Dry Stem saved! Re-tune or export in 'Takes'.")
        }
        clearBannerAfterDelay()
    }

    fun retuneTakeWithPreset(
        take: RecordedTake,
        newPreset: VocalPresetUi,
        useStudioKey: Boolean = false,
        includeBeatMix: Boolean = true,
        offlineCleanDenoise: Boolean = take.offlineCleanDenoise
    ) {
        val dryPath = take.dryStemPath ?: return
        takeRepository.stopPreview()
        viewModelScope.launch {
            val s = _uiState.value
            val targetRoot = if (useStudioKey) {
                if (s.autoKeyEnabled) s.telemetry.activeKey.pitchClass else s.selectedKey.pitchClass
            } else {
                take.rootKeyPitchClass
            }
            val targetScale = if (useStudioKey) {
                if (s.autoKeyEnabled) s.telemetry.activeScale.nativeOrdinal else s.selectedScale.nativeOrdinal
            } else {
                take.scaleOrdinal
            }
            val targetMask = if (useStudioKey) s.customNoteMask else take.customNoteMask
            val targetBeatPitch = if (useStudioKey) s.instrumentalPitchSemitones.toFloat() else take.backingPitchSemitones
            val withBeat = includeBeatMix && (s.instrumentalTrack != null)
            _uiState.update {
                it.copy(
                    processingTakeId = take.id,
                    playingTakeId = null,
                    statusBannerMessage = "Re-tuning '${take.title}' with ${newPreset.title}..."
                )
            }
            val ok = withContext(Dispatchers.Default) {
                engine.renderNonDestructiveTake(
                    dryStemPath = dryPath,
                    outputWavPath = take.filePath,
                    presetOrdinal = newPreset.nativeOrdinal,
                    rootKey = targetRoot,
                    scaleOrdinal = targetScale,
                    customNoteMask = targetMask,
                    retuneSpeedMs = newPreset.defaultRetuneMs,
                    humanize = -1f,
                    formantSemitones = newPreset.defaultFormantSemitones,
                    harmonyMix = newPreset.defaultHarmonyMix,
                    reverbMix = newPreset.defaultReverbMix,
                    vocalVolume = s.vocalVolume,
                    backingVolume = s.instrumentalVolume,
                    backingPitchSemitones = targetBeatPitch,
                    beatDuckingAmount = s.beatDuckingAmount,
                    tubeDrive = s.tubeDrive,
                    stereoWidth = s.stereoWidth,
                    backingStartFrame = take.backingStartFrame,
                    includeBackingTrack = withBeat,
                    enableDenoiser = offlineCleanDenoise,
                    denoiserSuppressionAmount = s.denoiserSuppressionAmount * (if (s.route.micProfile == MicProfileType.EXTERNAL_USB_MIC) 0.25f else 0.65f),
                    latencyShiftMode = if (withBeat) 1 else 0,
                    bitsPerSample = 16
                )
            }
            if (ok) {
                takeRepository.writeTakeMetadata(
                    masterWavFile = File(take.filePath),
                    presetOrdinal = newPreset.nativeOrdinal,
                    backingStartFrame = take.backingStartFrame,
                    rootKeyPitchClass = targetRoot,
                    scaleOrdinal = targetScale,
                    customNoteMask = targetMask,
                    customPresetLabel = null,
                    retuneSpeedMs = newPreset.defaultRetuneMs,
                    reverbMix = newPreset.defaultReverbMix,
                    harmonyMix = newPreset.defaultHarmonyMix,
                    formantSemitones = newPreset.defaultFormantSemitones,
                    backingPitchSemitones = targetBeatPitch,
                    beatDuckingAmount = s.beatDuckingAmount,
                    tubeDrive = s.tubeDrive,
                    stereoWidth = s.stereoWidth,
                    breathControlStrength = s.breathControlStrength,
                    offlineCleanDenoise = offlineCleanDenoise
                )
                refreshSavedTakes()
                _uiState.update {
                    it.copy(
                        processingTakeId = null,
                        statusBannerMessage = if (withBeat) {
                            "Re-rendered '${newPreset.title}' + Beat!"
                        } else {
                            "Re-rendered '${newPreset.title}' (Vocal Only)!"
                        }
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        processingTakeId = null,
                        statusBannerMessage = "Re-tune failed for ${take.title}"
                    )
                }
            }
            clearBannerAfterDelay()
        }
    }

    fun retuneTakeWithCustomPreset(
        take: RecordedTake,
        custom: CustomUserPreset,
        useStudioKey: Boolean = false,
        includeBeatMix: Boolean = true,
        offlineCleanDenoise: Boolean = take.offlineCleanDenoise
    ) {
        val dryPath = take.dryStemPath ?: return
        takeRepository.stopPreview()
        viewModelScope.launch {
            val s = _uiState.value
            val targetRoot = if (useStudioKey) {
                if (s.autoKeyEnabled) s.telemetry.activeKey.pitchClass else s.selectedKey.pitchClass
            } else {
                take.rootKeyPitchClass
            }
            val targetScale = if (useStudioKey) {
                if (s.autoKeyEnabled) s.telemetry.activeScale.nativeOrdinal else s.selectedScale.nativeOrdinal
            } else {
                take.scaleOrdinal
            }
            val targetMask = if (useStudioKey) s.customNoteMask else take.customNoteMask
            val targetBeatPitch = if (useStudioKey) s.instrumentalPitchSemitones.toFloat() else take.backingPitchSemitones
            val withBeat = includeBeatMix && (s.instrumentalTrack != null)
            _uiState.update {
                it.copy(
                    processingTakeId = take.id,
                    playingTakeId = null,
                    statusBannerMessage = "Re-tuning '${take.title}' with '${custom.name}'..."
                )
            }
            val basePreset = BuiltInPresets.fromOrdinal(custom.basePresetOrdinal)
            val ok = withContext(Dispatchers.Default) {
                engine.renderNonDestructiveTake(
                    dryStemPath = dryPath,
                    outputWavPath = take.filePath,
                    presetOrdinal = basePreset.nativeOrdinal,
                    rootKey = targetRoot,
                    scaleOrdinal = targetScale,
                    customNoteMask = targetMask,
                    retuneSpeedMs = custom.retuneSpeedMs,
                    humanize = custom.humanize,
                    flexTune = custom.flexTune,
                    noteStabilizerMs = custom.noteStabilizerMs,
                    noteTransitionMs = custom.noteTransitionMs,
                    vibratoDepthCents = custom.vibratoDepthCents,
                    transposeSemitones = custom.transposeSemitones,
                    formantSemitones = custom.formantSemitones,
                    harmonyMix = custom.harmonyMix,
                    harmonyVoicingMode = custom.harmonyVoicingMode,
                    reverbMix = custom.reverbMix,
                    subOctaveMix = custom.subOctaveMix,
                    doublerMix = custom.doublerMix,
                    delayMix = custom.delayMix,
                    delaySubdivision = custom.delaySubdivision,
                    vocalVolume = s.vocalVolume,
                    backingVolume = s.instrumentalVolume,
                    backingPitchSemitones = targetBeatPitch,
                    beatDuckingAmount = s.beatDuckingAmount,
                    tubeDrive = custom.tubeDrive,
                    stereoWidth = custom.stereoWidth,
                    backingStartFrame = take.backingStartFrame,
                    includeBackingTrack = withBeat,
                    enableDenoiser = offlineCleanDenoise,
                    denoiserSuppressionAmount = s.denoiserSuppressionAmount * (if (s.route.micProfile == MicProfileType.EXTERNAL_USB_MIC) 0.25f else 0.65f),
                    latencyShiftMode = if (withBeat) 1 else 0,
                    bitsPerSample = 16
                )
            }
            if (ok) {
                takeRepository.writeTakeMetadata(
                    masterWavFile = File(take.filePath),
                    presetOrdinal = basePreset.nativeOrdinal,
                    backingStartFrame = take.backingStartFrame,
                    rootKeyPitchClass = targetRoot,
                    scaleOrdinal = targetScale,
                    customNoteMask = targetMask,
                    customPresetLabel = custom.name,
                    retuneSpeedMs = custom.retuneSpeedMs,
                    humanize = custom.humanize,
                    flexTune = custom.flexTune,
                    noteStabilizerMs = custom.noteStabilizerMs,
                    noteTransitionMs = custom.noteTransitionMs,
                    vibratoDepthCents = custom.vibratoDepthCents,
                    transposeSemitones = custom.transposeSemitones,
                    reverbMix = custom.reverbMix,
                    harmonyMix = custom.harmonyMix,
                    harmonyVoicingMode = custom.harmonyVoicingMode,
                    subOctaveMix = custom.subOctaveMix,
                    doublerMix = custom.doublerMix,
                    delayMix = custom.delayMix,
                    delaySubdivision = custom.delaySubdivision,
                    formantSemitones = custom.formantSemitones,
                    backingPitchSemitones = targetBeatPitch,
                    beatDuckingAmount = s.beatDuckingAmount,
                    tubeDrive = custom.tubeDrive,
                    stereoWidth = custom.stereoWidth,
                    breathControlStrength = custom.breathControlStrength,
                    offlineCleanDenoise = offlineCleanDenoise
                )
                refreshSavedTakes()
                _uiState.update {
                    it.copy(
                        processingTakeId = null,
                        statusBannerMessage = if (withBeat) {
                            "Re-rendered with '${custom.name}' + Beat!"
                        } else {
                            "Re-rendered with '${custom.name}' (Vocal Only)!"
                        }
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        processingTakeId = null,
                        statusBannerMessage = "Re-tune failed for ${take.title}"
                    )
                }
            }
            clearBannerAfterDelay()
        }
    }

    /**
     * Live Studio Chain Post-Take Re-Tuning (v2.8 / v3.0):
     * Applies the exact currently dialed live studio preset + macro sliders (`retuneSpeedMs`,
     * `reverbMix`, `harmonyMix`, `formantSemitones`) to a recorded take's dry stem in one tap!
     */
    fun retuneTakeWithLiveStudioChain(
        take: RecordedTake,
        useStudioKey: Boolean = false,
        includeBeatMix: Boolean = true,
        offlineCleanDenoise: Boolean = take.offlineCleanDenoise
    ) {
        val dryPath = take.dryStemPath ?: return
        takeRepository.stopPreview()
        viewModelScope.launch {
            val s = _uiState.value
            val targetRoot = if (useStudioKey) {
                if (s.autoKeyEnabled) s.telemetry.activeKey.pitchClass else s.selectedKey.pitchClass
            } else {
                take.rootKeyPitchClass
            }
            val targetScale = if (useStudioKey) {
                if (s.autoKeyEnabled) s.telemetry.activeScale.nativeOrdinal else s.selectedScale.nativeOrdinal
            } else {
                take.scaleOrdinal
            }
            val targetMask = if (useStudioKey) s.customNoteMask else take.customNoteMask
            val targetBeatPitch = if (useStudioKey) s.instrumentalPitchSemitones.toFloat() else take.backingPitchSemitones
            val withBeat = includeBeatMix && (s.instrumentalTrack != null)
            val activeCustom = s.customPresets.firstOrNull { it.id == s.activeCustomPresetId }
            val chainLabel = activeCustom?.name ?: "${s.selectedPreset.title} (Live)"

            _uiState.update {
                it.copy(
                    processingTakeId = take.id,
                    playingTakeId = null,
                    statusBannerMessage = "Re-tuning '${take.title}' with live studio chain ($chainLabel)..."
                )
            }
            val ok = withContext(Dispatchers.Default) {
                engine.renderNonDestructiveTake(
                    dryStemPath = dryPath,
                    outputWavPath = take.filePath,
                    presetOrdinal = s.selectedPreset.nativeOrdinal,
                    rootKey = targetRoot,
                    scaleOrdinal = targetScale,
                    customNoteMask = targetMask,
                    retuneSpeedMs = s.retuneSpeedMs,
                    humanize = s.humanize,
                    flexTune = s.flexTune,
                    noteStabilizerMs = s.noteStabilizerMs,
                    noteTransitionMs = s.noteTransitionMs,
                    vibratoDepthCents = s.vibratoDepthCents,
                    transposeSemitones = s.transposeSemitones,
                    formantSemitones = s.formantSemitones,
                    harmonyMix = s.harmonyMix,
                    harmonyVoicingMode = s.harmonyVoicingMode.nativeOrdinal,
                    reverbMix = s.reverbMix,
                    subOctaveMix = s.subOctaveMix,
                    doublerMix = s.doublerMix,
                    delayMix = s.delayMix,
                    delaySubdivision = s.delaySubdivision.nativeOrdinal,
                    vocalVolume = s.vocalVolume,
                    backingVolume = s.instrumentalVolume,
                    backingPitchSemitones = targetBeatPitch,
                    beatDuckingAmount = s.beatDuckingAmount,
                    tubeDrive = s.tubeDrive,
                    stereoWidth = s.stereoWidth,
                    backingStartFrame = take.backingStartFrame,
                    includeBackingTrack = withBeat,
                    enableDenoiser = offlineCleanDenoise,
                    denoiserSuppressionAmount = s.denoiserSuppressionAmount * (if (s.route.micProfile == MicProfileType.EXTERNAL_USB_MIC) 0.25f else 0.65f),
                    latencyShiftMode = if (withBeat) 1 else 0,
                    bitsPerSample = 16
                )
            }
            if (ok) {
                takeRepository.writeTakeMetadata(
                    masterWavFile = File(take.filePath),
                    presetOrdinal = s.selectedPreset.nativeOrdinal,
                    backingStartFrame = take.backingStartFrame,
                    rootKeyPitchClass = targetRoot,
                    scaleOrdinal = targetScale,
                    customNoteMask = targetMask,
                    customPresetLabel = activeCustom?.name,
                    retuneSpeedMs = s.retuneSpeedMs,
                    humanize = s.humanize,
                    flexTune = s.flexTune,
                    noteStabilizerMs = s.noteStabilizerMs,
                    noteTransitionMs = s.noteTransitionMs,
                    vibratoDepthCents = s.vibratoDepthCents,
                    transposeSemitones = s.transposeSemitones,
                    reverbMix = s.reverbMix,
                    harmonyMix = s.harmonyMix,
                    harmonyVoicingMode = s.harmonyVoicingMode.nativeOrdinal,
                    subOctaveMix = s.subOctaveMix,
                    doublerMix = s.doublerMix,
                    delayMix = s.delayMix,
                    delaySubdivision = s.delaySubdivision.nativeOrdinal,
                    formantSemitones = s.formantSemitones,
                    backingPitchSemitones = targetBeatPitch,
                    beatDuckingAmount = s.beatDuckingAmount,
                    tubeDrive = s.tubeDrive,
                    stereoWidth = s.stereoWidth,
                    breathControlStrength = s.breathControlStrength,
                    offlineCleanDenoise = offlineCleanDenoise
                )
                refreshSavedTakes()
                _uiState.update {
                    it.copy(
                        processingTakeId = null,
                        statusBannerMessage = if (withBeat) {
                            "Re-rendered '${take.title}' with live sliders + Beat!"
                        } else {
                            "Re-rendered '${take.title}' with live sliders (Vocal Only)!"
                        }
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        processingTakeId = null,
                        statusBannerMessage = "Re-tune failed for ${take.title}"
                    )
                }
            }
            clearBannerAfterDelay()
        }
    }

    fun exportSavedTake(take: RecordedTake, format: ExportFormat) {
        val context = getApplication<Application>().applicationContext
        val s = _uiState.value
        val masterWav = File(take.filePath)
        if (!masterWav.exists()) return

        when (format) {
            ExportFormat.WAV_16 -> {
                takeRepository.shareExportedFile(masterWav, "audio/wav", take.title)
            }

            ExportFormat.WAV_24_STEM -> {
                val dry = take.dryStemPath ?: return
                viewModelScope.launch {
                    _uiState.update { it.copy(processingTakeId = take.id) }
                    val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val out24 = File(exportsDir, "${masterWav.nameWithoutExtension}_24bit_VocalStem.wav")
                    val ok = withContext(Dispatchers.Default) {
                        val preset = BuiltInPresets.fromOrdinal(take.presetOrdinal)
                        engine.renderNonDestructiveTake(
                            dryStemPath = dry,
                            outputWavPath = out24.absolutePath,
                            presetOrdinal = preset.nativeOrdinal,
                            rootKey = take.rootKeyPitchClass,
                            scaleOrdinal = take.scaleOrdinal,
                            customNoteMask = take.customNoteMask,
                            retuneSpeedMs = if (take.retuneSpeedMs >= 0f) take.retuneSpeedMs else preset.defaultRetuneMs,
                            humanize = take.humanize,
                            flexTune = take.flexTune,
                            noteStabilizerMs = take.noteStabilizerMs,
                            noteTransitionMs = take.noteTransitionMs,
                            vibratoDepthCents = take.vibratoDepthCents,
                            transposeSemitones = take.transposeSemitones,
                            formantSemitones = take.formantSemitones,
                            harmonyMix = if (take.harmonyMix >= 0f) take.harmonyMix else preset.defaultHarmonyMix,
                            harmonyVoicingMode = take.harmonyVoicingMode,
                            reverbMix = if (take.reverbMix >= 0f) take.reverbMix else preset.defaultReverbMix,
                            subOctaveMix = take.subOctaveMix,
                            doublerMix = take.doublerMix,
                            delayMix = take.delayMix,
                            delaySubdivision = take.delaySubdivision,
                            vocalVolume = s.vocalVolume,
                            backingVolume = 0f,
                            beatDuckingAmount = 0f,
                            tubeDrive = take.tubeDrive,
                            stereoWidth = take.stereoWidth,
                            backingStartFrame = 0.0,
                            includeBackingTrack = false, // Pure 24-bit studio vocal stem for DAWs!
                            enableDenoiser = take.offlineCleanDenoise,
                            denoiserSuppressionAmount = s.denoiserSuppressionAmount * (if (s.route.micProfile == MicProfileType.EXTERNAL_USB_MIC) 0.25f else 0.65f),
                            latencyShiftMode = 0, // Zero-shift: 1:1 sample-aligned with 01_Dry_Vocal.wav!
                            bitsPerSample = 24
                        )
                    }
                    _uiState.update { it.copy(processingTakeId = null) }
                    if (ok && out24.exists()) {
                        takeRepository.shareExportedFile(out24, "audio/wav", "${take.title} (24-bit Stem)")
                    }
                }
            }

            ExportFormat.STEM_BUNDLE_ZIP -> {
                val dryPath = take.dryStemPath ?: return
                val dryFile = File(dryPath)
                if (!dryFile.exists()) return
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            processingTakeId = take.id,
                            statusBannerMessage = "Bundling Dry + 24-bit Tuned + Master DAW Stems (.zip)..."
                        )
                    }
                    val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val out24 = File(exportsDir, "${masterWav.nameWithoutExtension}_24bit_VocalStem.wav")
                    val preset = BuiltInPresets.fromOrdinal(take.presetOrdinal)
                    val stemOk = withContext(Dispatchers.Default) {
                        engine.renderNonDestructiveTake(
                            dryStemPath = dryPath,
                            outputWavPath = out24.absolutePath,
                            presetOrdinal = preset.nativeOrdinal,
                            rootKey = take.rootKeyPitchClass,
                            scaleOrdinal = take.scaleOrdinal,
                            customNoteMask = take.customNoteMask,
                            retuneSpeedMs = if (take.retuneSpeedMs >= 0f) take.retuneSpeedMs else preset.defaultRetuneMs,
                            humanize = take.humanize,
                            flexTune = take.flexTune,
                            noteStabilizerMs = take.noteStabilizerMs,
                            noteTransitionMs = take.noteTransitionMs,
                            vibratoDepthCents = take.vibratoDepthCents,
                            transposeSemitones = take.transposeSemitones,
                            formantSemitones = take.formantSemitones,
                            harmonyMix = if (take.harmonyMix >= 0f) take.harmonyMix else preset.defaultHarmonyMix,
                            harmonyVoicingMode = take.harmonyVoicingMode,
                            reverbMix = if (take.reverbMix >= 0f) take.reverbMix else preset.defaultReverbMix,
                            subOctaveMix = take.subOctaveMix,
                            doublerMix = take.doublerMix,
                            delayMix = take.delayMix,
                            delaySubdivision = take.delaySubdivision,
                            vocalVolume = s.vocalVolume,
                            backingVolume = 0f,
                            beatDuckingAmount = 0f,
                            tubeDrive = take.tubeDrive,
                            stereoWidth = take.stereoWidth,
                            backingStartFrame = 0.0,
                            includeBackingTrack = false,
                            enableDenoiser = take.offlineCleanDenoise,
                            denoiserSuppressionAmount = s.denoiserSuppressionAmount * (if (s.route.micProfile == MicProfileType.EXTERNAL_USB_MIC) 0.25f else 0.65f),
                            latencyShiftMode = 0, // Zero-shift: 1:1 sample-aligned with 01_Dry_Vocal.wav & 03_Master_Mix.wav!
                            bitsPerSample = 24
                        )
                    }
                    if (!stemOk) {
                        _uiState.update {
                            it.copy(processingTakeId = null, statusBannerMessage = "Stem render failed")
                        }
                        clearBannerAfterDelay()
                        return@launch
                    }
                    val zipRes = TakeExporter.exportDawStemBundleZip(
                        context = context,
                        titleBase = masterWav.nameWithoutExtension,
                        masterMixWav = masterWav,
                        dryStemWav = dryFile,
                        tuned24BitStemWav = out24
                    )
                    _uiState.update { it.copy(processingTakeId = null) }
                    zipRes.onSuccess { zip ->
                        takeRepository.shareExportedFile(zip, "application/zip", "${take.title} • DAW Stems")
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(statusBannerMessage = "ZIP bundle failed: ${err.message}")
                        }
                        clearBannerAfterDelay()
                    }
                }
            }

            ExportFormat.VOCAL_MIDI_MID -> {
                val dryPath = take.dryStemPath ?: return
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            processingTakeId = take.id,
                            statusBannerMessage = "Extracting quantized Vocal Melody MIDI (.mid)..."
                        )
                    }
                    val noteQuads = withContext(Dispatchers.Default) {
                        engine.extractVocalMidiNotes(
                            dryStemPath = dryPath,
                            rootKey = take.rootKeyPitchClass,
                            scaleOrdinal = take.scaleOrdinal,
                            customNoteMask = take.customNoteMask,
                            a4ReferenceHz = s.a4ReferenceHz,
                            transposeSemitones = kotlin.math.round(take.transposeSemitones).toInt()
                        )
                    }
                    val res = TakeExporter.exportVocalMidiFile(
                        context = context,
                        titleBase = masterWav.nameWithoutExtension,
                        flatNoteQuads = noteQuads,
                        bpm = s.telemetry.detectedBpm.coerceIn(65f, 190f)
                    )
                    _uiState.update { it.copy(processingTakeId = null) }
                    res.onSuccess { mid ->
                        val noteCount = noteQuads.size / 4
                        _uiState.update {
                            it.copy(statusBannerMessage = "Exported $noteCount MIDI vocal notes (${mid.name})!")
                        }
                        clearBannerAfterDelay()
                        takeRepository.shareExportedFile(mid, "audio/midi", "${take.title} • Vocal MIDI")
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(statusBannerMessage = "MIDI export: ${err.message}")
                        }
                        clearBannerAfterDelay()
                    }
                }
            }

            ExportFormat.M4A_AAC -> {
                viewModelScope.launch {
                    _uiState.update { it.copy(processingTakeId = take.id) }
                    val res = TakeExporter.exportToM4aAac(context, masterWav, masterWav.nameWithoutExtension)
                    _uiState.update { it.copy(processingTakeId = null) }
                    res.onSuccess { m4a ->
                        takeRepository.shareExportedFile(m4a, "audio/mp4", take.title)
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(statusBannerMessage = "AAC export failed: ${err.message}")
                        }
                        clearBannerAfterDelay()
                    }
                }
            }

            ExportFormat.NEON_VIDEO_MP4 -> {
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            processingTakeId = take.id,
                            statusBannerMessage = "Rendering Neon Visualizer Video (.mp4)..."
                        )
                    }
                    val presetTitle = take.effectivePresetLabel
                    val keyBadge = take.keyBadgeLabel
                    val res = TakeExporter.exportNeonVisualizerMp4(
                        context = context,
                        wavFile = masterWav,
                        title = masterWav.nameWithoutExtension,
                        presetBadge = presetTitle,
                        keyBadge = keyBadge
                    )
                    _uiState.update { it.copy(processingTakeId = null) }
                    res.onSuccess { mp4 ->
                        takeRepository.shareExportedFile(mp4, "video/mp4", "${take.title} • Chune")
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(statusBannerMessage = "Video export failed: ${err.message}")
                        }
                        clearBannerAfterDelay()
                    }
                }
            }
        }
    }

    fun openVocalEditor(take: RecordedTake) {
        takeRepository.stopPreview()
        _uiState.update { it.copy(playingTakeId = null, playingDryStem = false) }
        val dryPath = take.dryStemPath?.takeIf { it.isNotBlank() }
        if (dryPath == null) {
            _uiState.update { it.copy(statusBannerMessage = "This take has no separate dry vocal track. Record a new take to edit vocals independently.") }
            clearBannerAfterDelay()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val vocalRate = takeRepository.readWavSampleRate(dryPath)
            val projectRate = 48_000
            val vocalFrames = (take.durationSec.coerceAtLeast(0.01f) * vocalRate).toLong().coerceAtLeast(1L)
            val instrumental = _uiState.value.instrumentalTrack
            val beatPath = instrumental?.sourcePath?.takeIf { File(it).exists() }
            val beatRate = instrumental?.sampleRateHz ?: projectRate
            val beatFrames = instrumental?.let { (it.durationSec * beatRate).toLong().coerceAtLeast(1L) } ?: 0L
            val freshProject = VocalEditorProject(
                id = java.util.UUID.nameUUIDFromBytes(take.id.toByteArray()).toString(),
                title = take.title,
                sampleRateHz = projectRate,
                vocalSourcePath = dryPath,
                instrumentalSourcePath = beatPath,
                vocalClips = listOf(EditorClip(
                    sourceStartFrame = 0L,
                    sourceEndFrame = vocalFrames,
                    timelineStartFrame = convertAudioFrames(
                        take.backingStartFrame.toLong().coerceAtLeast(0L), beatRate, projectRate
                    ),
                    sourceSampleRateHz = vocalRate
                )),
                instrumentalWaveformPeaks = instrumental?.waveformPeaks ?: emptyList(),
                instrumentalClips = if (beatPath != null && beatFrames > 0L) listOf(EditorClip(
                    sourceStartFrame = 0L,
                    sourceEndFrame = beatFrames,
                    timelineStartFrame = 0L,
                    sourceSampleRateHz = beatRate
                )) else emptyList()
            )
            val project = editorProjectStore.load(freshProject.id).getOrNull()
                ?.takeIf { File(it.vocalSourcePath).exists() }
                ?: freshProject
            editorProjectStore.save(project)
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(showTakesSheet = false, editorHistory = EditorHistory(project),
                    editorPreviewLoading = false, editorPreviewPlaying = false, editorPreviewPositionFrames = 0L) }
            }
        }
    }

    fun closeVocalEditor() {
        stopEditorPreview()
        _uiState.update { it.copy(editorHistory = null, editorPreviewLoading = false) }
    }

    fun toggleEditorPreview(requestedPositionFrames: Long) {
        if (_uiState.value.editorPreviewLoading) return
        if (_uiState.value.editorPreviewPlaying) {
            stopEditorPreview()
            return
        }
        val state = _uiState.value
        val project = state.editorHistory?.project ?: return
        if (state.instrumentalTrack == null) {
            _uiState.update { it.copy(statusBannerMessage = "Load an instrumental to preview both tracks in sync.") }
            clearBannerAfterDelay()
            return
        }
        if (!state.hasMicPermission) {
            _uiState.update { it.copy(statusBannerMessage = "Allow microphone access to start the low-latency audio engine for preview.") }
            clearBannerAfterDelay()
            return
        }
        if (!state.engineRunning) startLiveAudioIfPermitted()
        if (!_uiState.value.engineRunning) {
            _uiState.update { it.copy(statusBannerMessage = "Audio engine could not start; check your audio route and try again.") }
            clearBannerAfterDelay()
            return
        }
        val position = requestedPositionFrames.coerceIn(0L, project.durationFrames)
        val previewFile = File(getApplication<Application>().cacheDir, "editor_preview/${project.id}_preview.wav")
        _uiState.update { it.copy(editorPreviewLoading = true, statusBannerMessage = "Preparing synchronized preview…") }
        viewModelScope.launch {
            val renderResult = withContext(Dispatchers.IO) { VocalEditorPreviewRenderer.render(project, previewFile) }
            renderResult.onFailure { error ->
                _uiState.update { it.copy(editorPreviewLoading = false,
                    statusBannerMessage = "Preview could not be rendered: ${error.message ?: "unsupported source WAV"}") }
                clearBannerAfterDelay()
            }.onSuccess {
                val latestProject = _uiState.value.editorHistory?.project
                if (latestProject == null || latestProject.id != project.id || latestProject.revision != project.revision) {
                    previewFile.delete()
                    _uiState.update { it.copy(editorPreviewLoading = false) }
                    return@onSuccess
                }
                val latest = _uiState.value
                editorPreviewWasBackingPlaying = latest.telemetry.backingPlaying
                editorPreviewBackingPosition01 = latest.telemetry.backingProgress.coerceIn(0f, 1f)
                editorPreviewActiveOverdubId = latest.activeOverdubTakeId
                engine.setInstrumentalPlaying(false)
                val previewLoaded = withContext(Dispatchers.IO) {
                    engine.loadOverdubReference(previewFile.absolutePath, 0.0)
                }
                if (!previewLoaded) {
                    previewFile.delete()
                    _uiState.update { it.copy(editorPreviewLoading = false,
                        statusBannerMessage = "Native audio engine could not load the preview audio.") }
                    clearBannerAfterDelay()
                    return@onSuccess
                }
                editorPreviewFile = previewFile
                engine.setVocalEarMonitorMuted(true)
                val backingDuration = latest.instrumentalTrack?.durationSec?.coerceAtLeast(0.01f) ?: 1f
                val position01 = (position.toFloat() / project.sampleRateHz / backingDuration).coerceIn(0f, 1f)
                engine.seekInstrumental(position01)
                engine.setInstrumentalPlaying(true)
                _uiState.update {
                    it.copy(editorPreviewLoading = false, editorPreviewPlaying = true, editorPreviewPositionFrames = position,
                        statusBannerMessage = "Synchronized preview playing")
                }
                clearBannerAfterDelay()
            }
        }
    }

    fun seekEditorPreview(positionFrames: Long) {
        val project = _uiState.value.editorHistory?.project ?: return
        val position = positionFrames.coerceIn(0L, project.durationFrames)
        _uiState.update { it.copy(editorPreviewPositionFrames = position) }
        if (_uiState.value.editorPreviewPlaying) {
            val backingDuration = _uiState.value.instrumentalTrack?.durationSec?.coerceAtLeast(0.01f) ?: 1f
            engine.seekInstrumental((position.toFloat() / project.sampleRateHz / backingDuration).coerceIn(0f, 1f))
        }
    }

    fun exportEditorMixdown() {
        val project = _uiState.value.editorHistory?.project ?: return
        val sourcePath = project.instrumentalSourcePath
        if (sourcePath.isNullOrBlank() || !File(sourcePath).isFile) {
            _uiState.update { it.copy(statusBannerMessage = "Load a valid instrumental source before exporting the two-track mix.") }
            clearBannerAfterDelay()
            return
        }
        if (_uiState.value.editorExporting) return
        val context = getApplication<Application>().applicationContext
        val safeTitle = project.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "Chune_Project" }
        val output = File(context.cacheDir, "exports/${safeTitle}_24bit_mix.wav")
        _uiState.update { it.copy(editorExporting = true, statusBannerMessage = "Decoding backing and rendering 24-bit clip mix…") }
        viewModelScope.launch {
            val rendered = withContext(Dispatchers.IO) {
                runCatching {
                    val decoded = InstrumentalDecoder.decodeFromUri(context, Uri.fromFile(File(sourcePath))).getOrThrow()
                    val backing = EditorBackingPcm(decoded.interleavedSamples, decoded.channels, decoded.sampleRate)
                    VocalEditorPreviewRenderer.render24BitMix(project, backing, output).getOrThrow()
                }
            }
            _uiState.update { it.copy(editorExporting = false) }
            rendered.onSuccess { file ->
                _uiState.update { it.copy(statusBannerMessage = "24-bit stereo clip mix ready. Studio DSP effects are not printed in this export.") }
                takeRepository.shareExportedFile(file, "audio/wav", "${project.title} • 24-bit Clip Mix")
                clearBannerAfterDelay()
            }.onFailure { error ->
                _uiState.update { it.copy(statusBannerMessage = "Project mix export failed: ${error.message ?: "source or render error"}") }
                clearBannerAfterDelay()
            }
        }
    }

    private fun stopEditorPreview() {
        val current = _uiState.value
        if (!current.editorPreviewPlaying && editorPreviewFile == null) return
        engine.setInstrumentalPlaying(false)
        engine.clearOverdubReference()
        editorPreviewActiveOverdubId?.let { activeId ->
            current.savedTakes.firstOrNull { it.id == activeId }?.let { take ->
                val source = take.dryStemPath?.takeIf { File(it).isFile } ?: take.filePath
                engine.loadOverdubReference(source, take.backingStartFrame)
            }
        }
        engine.seekInstrumental(editorPreviewBackingPosition01)
        if (editorPreviewWasBackingPlaying) engine.setInstrumentalPlaying(true)
        engine.setVocalEarMonitorMuted(!current.liveMonitorEnabled)
        editorPreviewFile?.delete()
        editorPreviewFile = null
        editorPreviewActiveOverdubId = null
        _uiState.update { it.copy(editorPreviewPlaying = false) }
    }

    fun applyEditorChange(change: (VocalEditorProject) -> VocalEditorProject) {
        if (_uiState.value.editorPreviewPlaying) stopEditorPreview()
        var changedProject: VocalEditorProject? = null
        _uiState.update { state ->
            val history = state.editorHistory ?: return@update state
            runCatching { history.apply(change(history.project)) }
                .fold(
                    onSuccess = { changed ->
                        changedProject = changed.project
                        state.copy(editorHistory = changed)
                    },
                    onFailure = { state.copy(statusBannerMessage = it.message ?: "Edit is not available") }
                )
        }
        changedProject?.let { project ->
            viewModelScope.launch(Dispatchers.IO) {
                editorProjectStore.save(project).onFailure { error ->
                    _uiState.update { it.copy(statusBannerMessage = "Project save failed: ${error.message ?: "storage error"}") }
                }
            }
        }
        clearBannerAfterDelay()
    }

    fun undoEditorChange() {
        if (_uiState.value.editorPreviewPlaying) stopEditorPreview()
        _uiState.update { state -> state.copy(editorHistory = state.editorHistory?.undo()) }
        persistCurrentEditorProject()
    }

    fun redoEditorChange() {
        if (_uiState.value.editorPreviewPlaying) stopEditorPreview()
        _uiState.update { state -> state.copy(editorHistory = state.editorHistory?.redo()) }
        persistCurrentEditorProject()
    }

    private fun persistCurrentEditorProject() {
        val project = _uiState.value.editorHistory?.project ?: return
        viewModelScope.launch(Dispatchers.IO) { editorProjectStore.save(project) }
    }

    fun setShowTakesSheet(visible: Boolean) {
        if (!visible) {
            takeRepository.stopPreview()
            _uiState.update { it.copy(showTakesSheet = false, playingTakeId = null, playingDryStem = false) }
        } else {
            refreshSavedTakes()
            _uiState.update { it.copy(showTakesSheet = true) }
        }
    }

    fun togglePlaySavedTake(take: RecordedTake) {
        val activeSlot = takeRepository.togglePreview(take, playDryStem = false) {
            _uiState.update { it.copy(playingTakeId = null, playingDryStem = false) }
        }
        _uiState.update {
            it.copy(
                playingTakeId = if (activeSlot != null) take.id else null,
                playingDryStem = false
            )
        }
    }

    fun togglePlayDryStem(take: RecordedTake) {
        val activeSlot = takeRepository.togglePreview(take, playDryStem = true) {
            _uiState.update { it.copy(playingTakeId = null, playingDryStem = false) }
        }
        _uiState.update {
            it.copy(
                playingTakeId = if (activeSlot != null) take.id else null,
                playingDryStem = (activeSlot != null)
            )
        }
    }

    fun duplicateSavedTake(take: RecordedTake) {
        viewModelScope.launch {
            val clonedName = withContext(Dispatchers.IO) {
                takeRepository.duplicateTake(take)
            }
            refreshSavedTakes()
            _uiState.update {
                it.copy(
                    statusBannerMessage = if (clonedName != null) {
                        "Cloned '${take.title}' → '${clonedName.removeSuffix(".wav").replace('_', ' ')}' for A/B mix!"
                    } else {
                        "Could not clone take"
                    }
                )
            }
            clearBannerAfterDelay()
        }
    }

    fun renameSavedTake(take: RecordedTake, newTitle: String) {
        val newTakeId = takeRepository.renameTake(take, newTitle)
        refreshSavedTakes()
        _uiState.update { prev ->
            val wasActiveOverdub = (prev.activeOverdubTakeId == take.id) && (newTakeId != null)
            val updatedOverdubTitle = newTakeId?.removeSuffix(".wav")?.replace('_', ' ')
            prev.copy(
                activeOverdubTakeId = if (wasActiveOverdub) newTakeId else prev.activeOverdubTakeId,
                activeOverdubTitle = if (wasActiveOverdub) updatedOverdubTitle else prev.activeOverdubTitle,
                statusBannerMessage = if (newTakeId != null) {
                    "Renamed take to '${newTitle.trim()}'"
                } else {
                    "Could not rename take (invalid or duplicate name)"
                }
            )
        }
        clearBannerAfterDelay()
    }

    fun deleteSavedTake(take: RecordedTake) {
        if (_uiState.value.activeOverdubTakeId == take.id) {
            clearOverdubLayer()
        }
        takeRepository.deleteTake(take)
        refreshSavedTakes()
    }

    private fun refreshSavedTakes() {
        val list = takeRepository.listTakes()
        _uiState.update { it.copy(savedTakes = list) }
    }

    private fun clearBannerAfterDelay() {
        bannerClearJob?.cancel()
        bannerClearJob = viewModelScope.launch {
            delay(3800L)
            _uiState.update { it.copy(statusBannerMessage = null) }
        }
    }

    private fun startTelemetryLoop() {
        if (telemetryJob?.isActive == true) return
        telemetryJob = viewModelScope.launch {
            val historyRing = ArrayDeque<Float>(60)
            val targetRing = ArrayDeque<Float>(60)
            val smoothedRing = ArrayDeque<Float>(60)
            var coachVoicedFrames = 0
            var coachInTuneFrames = 0
            var coachMinMidi = 0
            var coachMaxMidi = 0
            repeat(60) {
                historyRing.addLast(0f)
                targetRing.addLast(0f)
                smoothedRing.addLast(0f)
            }

            while (isActive) {
                if (resetCoachStatsRequested) {
                    resetCoachStatsRequested = false
                    coachVoicedFrames = 0
                    coachInTuneFrames = 0
                    coachMinMidi = 0
                    coachMaxMidi = 0
                }
                val snap = engine.pollTelemetry()
                if (wasCalibratingInTelemetry && !snap.isCalibratingLatency) {
                    wasCalibratingInTelemetry = false
                    if (snap.calibrationSucceeded) {
                        val measuredMs = snap.roundTripCompMs
                        val sig = routeSignature(_uiState.value.route)
                        calibratedLatencyMap[sig] = measuredMs
                        viewModelScope.launch {
                            preferencesStore.saveCalibratedDeviceLatency(sig, measuredMs)
                        }
                        _uiState.update {
                            it.copy(
                                statusBannerMessage = String.format(
                                    java.util.Locale.US,
                                    "Calibrated round-trip sync: %.1f ms saved for %s",
                                    measuredMs,
                                    it.route.outputDeviceName
                                )
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                statusBannerMessage = "Calibration signal too quiet — hold headphones closer to the mic & retry"
                            )
                        }
                    }
                    clearBannerAfterDelay()
                } else if (snap.isCalibratingLatency) {
                    wasCalibratingInTelemetry = true
                }

                val curState = _uiState.value
                val a4Ref = curState.a4ReferenceHz.coerceIn(415f, 466f)
                // Align raw sung trace in the same transposed pitch frame as `snap.targetMidi` & `snap.smoothedTargetMidi`
                // so +/-12 st Pro Transpose never splits the ribbon across octaves!
                val transposeOffset = if (curState.bypassAutoTune) 0f else curState.transposeSemitones
                val midiPoint = if (snap.isVoiced && snap.detectedHz > 45f) {
                    (69f + 12f * (kotlin.math.ln(snap.detectedHz / a4Ref) / kotlin.math.ln(2f))) + transposeOffset
                } else {
                    0f
                }
                val snappedTargetPoint = if (snap.isVoiced && snap.targetMidi > 20f) {
                    snap.targetMidi
                } else {
                    0f
                }
                val smoothedOutputPoint = if (snap.isVoiced && snap.smoothedTargetMidi > 20f) {
                    snap.smoothedTargetMidi
                } else {
                    snappedTargetPoint
                }
                if (historyRing.size >= 60) historyRing.removeFirst()
                if (targetRing.size >= 60) targetRing.removeFirst()
                if (smoothedRing.size >= 60) smoothedRing.removeFirst()
                historyRing.addLast(midiPoint)
                targetRing.addLast(snappedTargetPoint)
                smoothedRing.addLast(smoothedOutputPoint)

                if (snap.isVoiced && snap.confidence >= 0.45f && snap.targetMidi in 28f..96f) {
                    coachVoicedFrames++
                    if (kotlin.math.abs(snap.centsError) <= 22f) {
                        coachInTuneFrames++
                    }
                    val midiInt = kotlin.math.round(snap.targetMidi).toInt()
                    if (coachMinMidi == 0 || midiInt < coachMinMidi) coachMinMidi = midiInt
                    if (coachMaxMidi == 0 || midiInt > coachMaxMidi) coachMaxMidi = midiInt
                }
                val accuracyPct = if (coachVoicedFrames > 0) {
                    ((coachInTuneFrames * 100f) / coachVoicedFrames.toFloat()).toInt().coerceIn(0, 100)
                } else {
                    0
                }

                _uiState.update { prev ->
                    prev.copy(
                        telemetry = snap,
                        selectedKey = if (prev.autoKeyEnabled) snap.activeKey else prev.selectedKey,
                        selectedScale = if (prev.autoKeyEnabled) snap.activeScale else prev.selectedScale,
                        pitchHistoryMidi = historyRing.toList(),
                        targetHistoryMidi = targetRing.toList(),
                        smoothedHistoryMidi = smoothedRing.toList(),
                        sessionPitchAccuracyPct = accuracyPct,
                        sessionLowestMidi = coachMinMidi,
                        sessionHighestMidi = coachMaxMidi,
                        sessionVoicedFrames = coachVoicedFrames,
                        editorPreviewPositionFrames = if (prev.editorPreviewPlaying) {
                            val previewProject = prev.editorHistory?.project
                            if (previewProject != null && snap.backingDurationSec > 0f) {
                                (snap.backingPositionSec * previewProject.sampleRateHz)
                                    .toLong().coerceIn(0L, previewProject.durationFrames)
                            } else prev.editorPreviewPositionFrames
                        } else prev.editorPreviewPositionFrames
                    )
                }
                delay(24L)
            }
        }
    }

    override fun onCleared() {
        stopEditorPreview()
        telemetryJob?.cancel()
        ChuneAudioForegroundService.stop(getApplication())
        takeRepository.stopPreview()
        routingMonitor.stop()
        engine.stopRecording()
        engine.stopEngine()
        super.onCleared()
    }
}
