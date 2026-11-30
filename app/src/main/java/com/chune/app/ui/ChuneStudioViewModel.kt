package com.chune.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chune.app.audio.AudioEngineController
import com.chune.app.audio.AudioRoutingMonitor
import com.chune.app.audio.InstrumentalDecoder
import com.chune.app.audio.NativeAudioBridge
import com.chune.app.audio.TakeRepository
import com.chune.app.model.AudioRouteState
import com.chune.app.model.BuiltInPresets
import com.chune.app.model.InstrumentalTrackInfo
import com.chune.app.model.LivePitchTelemetry
import com.chune.app.model.MusicalKey
import com.chune.app.model.MusicalScale
import com.chune.app.model.RecordedTake
import com.chune.app.model.VocalPresetUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class StudioUiState(
    val hasMicPermission: Boolean = false,
    val engineRunning: Boolean = false,
    val route: AudioRouteState = AudioRouteState(),
    val selectedPreset: VocalPresetUi = BuiltInPresets.all[0], // Trap / Hard or Modern Pop ready out of the box
    val autoKeyEnabled: Boolean = true,
    val selectedKey: MusicalKey = MusicalKey.C,
    val selectedScale: MusicalScale = MusicalScale.NATURAL_MINOR,
    val retuneSpeedMs: Float = BuiltInPresets.all[0].defaultRetuneMs,
    val reverbMix: Float = BuiltInPresets.all[0].defaultReverbMix,
    val bypassAutoTune: Boolean = false,
    val liveMonitorEnabled: Boolean = true,
    val vocalVolume: Float = 1.0f,
    val instrumentalVolume: Float = 0.72f,
    val instrumentalTrack: InstrumentalTrackInfo? = null,
    val isDecodingInstrumental: Boolean = false,
    val statusBannerMessage: String? = null,
    val telemetry: LivePitchTelemetry = LivePitchTelemetry(),
    val pitchHistoryMidi: List<Float> = List(60) { 0f },
    val savedTakes: List<RecordedTake> = emptyList(),
    val playingTakeId: String? = null,
    val showTakesSheet: Boolean = false
)

class ChuneStudioViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val engine: AudioEngineController = NativeAudioBridge
    private val routingMonitor = AudioRoutingMonitor(application.applicationContext)
    private val takeRepository = TakeRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(
        StudioUiState(
            selectedPreset = BuiltInPresets.all[1], // Default to Modern Pop (versatile radio polish)
            retuneSpeedMs = BuiltInPresets.all[1].defaultRetuneMs,
            reverbMix = BuiltInPresets.all[1].defaultReverbMix
        )
    )
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var telemetryJob: Job? = null

    init {
        engine.init()
        engine.setPreset(BuiltInPresets.all[1].nativeOrdinal)
        engine.setAutoKeyEnabled(true)
        routingMonitor.start()
        refreshSavedTakes()

        // React automatically to microphone / headphone / USB audio plug & unplug events!
        viewModelScope.launch {
            routingMonitor.routeState.collect { newRoute ->
                applyAudioRoute(newRoute)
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
        // If not actively recording a take, pause low-latency stream when app goes to background
        if (!_uiState.value.telemetry.isRecording) {
            telemetryJob?.cancel()
            engine.stopEngine()
            _uiState.update { it.copy(engineRunning = false) }
        }
    }

    private fun startLiveAudioIfPermitted() {
        val state = _uiState.value
        if (!state.hasMicPermission) return

        val route = routingMonitor.routeState.value
        engine.setInputDevice(route.inputDeviceId, route.micProfile.nativeOrdinal, route.supportsUnprocessed)
        engine.setOutputDevice(route.outputDeviceId)

        // Enforce mandatory Acoustic Feedback Safety Gate:
        // Mute speaker output automatically when Phone Mic is active without headphones!
        val shouldMute = route.requiresHeadphonePrompt || !state.liveMonitorEnabled
        engine.setMonitoringMuted(shouldMute)

        val started = engine.startEngine()
        _uiState.update { it.copy(engineRunning = started, route = route) }
    }

    private fun applyAudioRoute(route: AudioRouteState) {
        val current = _uiState.value
        // If user was recording on Phone Mic and abruptly unplugged headphones, stop recording safely to prevent feedback
        if (route.requiresHeadphonePrompt && current.telemetry.isRecording) {
            stopRecordingTake()
        }

        val shouldMute = route.requiresHeadphonePrompt || !current.liveMonitorEnabled
        engine.setMonitoringMuted(shouldMute)

        if (current.hasMicPermission) {
            engine.setInputDevice(route.inputDeviceId, route.micProfile.nativeOrdinal, route.supportsUnprocessed)
            engine.setOutputDevice(route.outputDeviceId)
            if (!current.engineRunning) {
                val started = engine.startEngine()
                _uiState.update { it.copy(engineRunning = started) }
            }
        }
        _uiState.update { it.copy(route = route) }
    }

    fun selectInputDevice(deviceId: Int) {
        routingMonitor.selectInputDevice(deviceId)
    }

    fun selectPreset(preset: VocalPresetUi) {
        engine.setPreset(preset.nativeOrdinal)
        _uiState.update {
            it.copy(
                selectedPreset = preset,
                retuneSpeedMs = preset.defaultRetuneMs,
                reverbMix = preset.defaultReverbMix,
                bypassAutoTune = false
            )
        }
        engine.setBypassAutoTune(false)
    }

    fun setAutoKeyEnabled(enabled: Boolean) {
        engine.setAutoKeyEnabled(enabled)
        if (!enabled) {
            val s = _uiState.value
            engine.setKeyAndScale(s.selectedKey.pitchClass, s.selectedScale.nativeOrdinal)
        }
        _uiState.update { it.copy(autoKeyEnabled = enabled) }
    }

    fun selectKey(key: MusicalKey) {
        val scale = _uiState.value.selectedScale
        engine.setAutoKeyEnabled(false)
        engine.setKeyAndScale(key.pitchClass, scale.nativeOrdinal)
        _uiState.update { it.copy(autoKeyEnabled = false, selectedKey = key) }
    }

    fun selectScale(scale: MusicalScale) {
        val key = _uiState.value.selectedKey
        engine.setAutoKeyEnabled(false)
        engine.setKeyAndScale(key.pitchClass, scale.nativeOrdinal)
        _uiState.update { it.copy(autoKeyEnabled = false, selectedScale = scale) }
    }

    fun setRetuneSpeedMs(ms: Float) {
        val clamped = ms.coerceIn(0f, 150f)
        engine.setRetuneSpeedMs(clamped)
        _uiState.update { it.copy(retuneSpeedMs = clamped) }
    }

    fun setReverbMix(mix: Float) {
        val clamped = mix.coerceIn(0f, 0.60f)
        engine.setReverbMix(clamped)
        _uiState.update { it.copy(reverbMix = clamped) }
    }

    fun toggleBypassAutoTune() {
        val next = !_uiState.value.bypassAutoTune
        engine.setBypassAutoTune(next)
        _uiState.update { it.copy(bypassAutoTune = next) }
    }

    fun toggleLiveMonitor() {
        val next = !_uiState.value.liveMonitorEnabled
        val route = _uiState.value.route
        engine.setMonitoringMuted(route.requiresHeadphonePrompt || !next)
        _uiState.update { it.copy(liveMonitorEnabled = next) }
    }

    fun setInstrumentalVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1.3f)
        engine.setInstrumentalVolume(clamped)
        _uiState.update { it.copy(instrumentalVolume = clamped) }
    }

    fun loadInstrumentalUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isDecodingInstrumental = true, statusBannerMessage = "Loading & analyzing instrumental key...")
            }
            val context = getApplication<Application>().applicationContext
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

                    val info = InstrumentalTrackInfo(
                        title = decoded.title,
                        durationSec = decoded.durationSec,
                        waveformPeaks = decoded.waveformPeaks,
                        detectedKey = detKey,
                        detectedScale = detScale
                    )

                    _uiState.update { prev ->
                        prev.copy(
                            isDecodingInstrumental = false,
                            instrumentalTrack = info,
                            selectedKey = detKey ?: prev.selectedKey,
                            selectedScale = detScale ?: prev.selectedScale,
                            autoKeyEnabled = if (keyLocked) false else prev.autoKeyEnabled,
                            statusBannerMessage = if (detKey != null && detScale != null) {
                                "Auto-Locked Song Key: ${detKey.label} ${detScale.shortLabel}"
                            } else {
                                "Instrumental ready: ${decoded.title}"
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
        engine.clearInstrumental()
        _uiState.update {
            it.copy(instrumentalTrack = null, autoKeyEnabled = true)
        }
        engine.setAutoKeyEnabled(true)
    }

    fun toggleInstrumentalPlayback() {
        val current = _uiState.value
        if (current.instrumentalTrack == null) return
        if (current.route.requiresHeadphonePrompt) return
        engine.setInstrumentalPlaying(!current.telemetry.backingPlaying)
    }

    fun seekInstrumental(pos01: Float) {
        engine.seekInstrumental(pos01.coerceIn(0f, 1f))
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

        // Stop any take preview playback before capturing a live studio take
        takeRepository.stopPreview()
        if (!state.engineRunning) {
            startLiveAudioIfPermitted()
        }

        val outFile = takeRepository.createNewTakeFile()
        val hasBeat = state.instrumentalTrack != null
        val syncStartBeat = hasBeat && !state.telemetry.backingPlaying
        val started = engine.startRecording(outFile.absolutePath, syncStartBeat)
        if (!started) {
            _uiState.update { it.copy(statusBannerMessage = "Unable to start recording") }
            clearBannerAfterDelay()
        }
    }

    private fun stopRecordingTake() {
        engine.stopRecording()
        if (_uiState.value.instrumentalTrack != null) {
            engine.setInstrumentalPlaying(false)
        }
        refreshSavedTakes()
        _uiState.update {
            it.copy(statusBannerMessage = "Take saved! Tap 'Takes' to listen or share.")
        }
        clearBannerAfterDelay()
    }

    fun setShowTakesSheet(visible: Boolean) {
        if (!visible) {
            takeRepository.stopPreview()
            _uiState.update { it.copy(showTakesSheet = false, playingTakeId = null) }
        } else {
            refreshSavedTakes()
            _uiState.update { it.copy(showTakesSheet = true) }
        }
    }

    fun togglePlaySavedTake(take: RecordedTake) {
        val activeId = takeRepository.togglePreview(take) {
            _uiState.update { it.copy(playingTakeId = null) }
        }
        _uiState.update { it.copy(playingTakeId = activeId) }
    }

    fun shareSavedTake(take: RecordedTake) {
        takeRepository.shareTake(take)
    }

    fun deleteSavedTake(take: RecordedTake) {
        takeRepository.deleteTake(take)
        refreshSavedTakes()
    }

    private fun refreshSavedTakes() {
        val list = takeRepository.listTakes()
        _uiState.update { it.copy(savedTakes = list) }
    }

    private fun clearBannerAfterDelay() {
        viewModelScope.launch {
            delay(3800L)
            _uiState.update { it.copy(statusBannerMessage = null) }
        }
    }

    private fun startTelemetryLoop() {
        if (telemetryJob?.isActive == true) return
        telemetryJob = viewModelScope.launch {
            val historyRing = ArrayDeque<Float>(60)
            repeat(60) { historyRing.addLast(0f) }

            while (isActive) {
                val snap = engine.pollTelemetry()
                val midiPoint = if (snap.isVoiced && snap.detectedHz > 45f) {
                    (69f + 12f * (kotlin.math.ln(snap.detectedHz / 440f) / kotlin.math.ln(2f)))
                } else {
                    0f
                }
                if (historyRing.size >= 60) historyRing.removeFirst()
                historyRing.addLast(midiPoint)

                _uiState.update { prev ->
                    prev.copy(
                        telemetry = snap,
                        selectedKey = if (prev.autoKeyEnabled) snap.activeKey else prev.selectedKey,
                        selectedScale = if (prev.autoKeyEnabled) snap.activeScale else prev.selectedScale,
                        pitchHistoryMidi = historyRing.toList()
                    )
                }
                delay(24L) // ~42 FPS smooth reactive pitch meter
            }
        }
    }

    override fun onCleared() {
        telemetryJob?.cancel()
        takeRepository.stopPreview()
        routingMonitor.stop()
        engine.stopRecording()
        engine.stopEngine()
        super.onCleared()
    }
}
