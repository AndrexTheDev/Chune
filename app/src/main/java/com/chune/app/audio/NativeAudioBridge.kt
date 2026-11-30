package com.chune.app.audio

import com.chune.app.model.LivePitchTelemetry
import com.chune.app.model.MusicalKey
import com.chune.app.model.MusicalScale

interface AudioEngineController {
    fun init()
    fun startEngine(): Boolean
    fun stopEngine()
    fun release()
    fun setInputDevice(deviceId: Int, micProfileOrdinal: Int, supportsUnprocessed: Boolean)
    fun setOutputDevice(deviceId: Int)
    fun setMonitoringMuted(muted: Boolean)
    fun setBypassAutoTune(bypass: Boolean)
    fun setPreset(presetOrdinal: Int)
    fun setAutoKeyEnabled(enabled: Boolean)
    fun setKeyAndScale(rootKey: Int, scaleOrdinal: Int)
    fun setRetuneSpeedMs(retuneMs: Float)
    fun setCorrectionAmount(amount01: Float)
    fun setHumanize(humanize01: Float)
    fun setReverbMix(reverb01: Float)
    fun setVocalVolume(gain01: Float)
    fun loadInstrumental(
        pcmData: FloatArray,
        numFrames: Int,
        channels: Int,
        sampleRate: Int,
        autoApplyKey: Boolean
    ): IntArray
    fun clearInstrumental()
    fun setInstrumentalPlaying(playing: Boolean)
    fun seekInstrumental(position01: Float)
    fun setInstrumentalVolume(gain01: Float)
    fun startRecording(filePath: String, syncRestartInstrumental: Boolean): Boolean
    fun stopRecording()
    fun pollTelemetry(): LivePitchTelemetry
}

object NativeAudioBridge : AudioEngineController {
    init {
        System.loadLibrary("chune_audio")
    }

    private val telemetryBuffer = FloatArray(22)

    external fun nativeInit()
    external fun nativeStartEngine(): Boolean
    external fun nativeStopEngine()
    external fun nativeRelease()
    external fun nativeSetInputDevice(deviceId: Int, micProfileOrdinal: Int, supportsUnprocessed: Boolean)
    external fun nativeSetOutputDevice(deviceId: Int)
    external fun nativeSetMonitoringMuted(muted: Boolean)
    external fun nativeSetBypassAutoTune(bypass: Boolean)
    external fun nativeSetPreset(presetOrdinal: Int)
    external fun nativeSetAutoKeyEnabled(enabled: Boolean)
    external fun nativeSetKeyAndScale(rootKey: Int, scaleOrdinal: Int)
    external fun nativeSetRetuneSpeedMs(retuneMs: Float)
    external fun nativeSetCorrectionAmount(amount01: Float)
    external fun nativeSetHumanize(humanize01: Float)
    external fun nativeSetReverbMix(reverb01: Float)
    external fun nativeSetVocalVolume(gain01: Float)
    external fun nativeLoadInstrumental(
        pcmData: FloatArray,
        numFrames: Int,
        channels: Int,
        sampleRate: Int,
        autoApplyKey: Boolean
    ): IntArray
    external fun nativeClearInstrumental()
    external fun nativeSetInstrumentalPlaying(playing: Boolean)
    external fun nativeSeekInstrumental(position01: Float)
    external fun nativeSetInstrumentalVolume(gain01: Float)
    external fun nativeStartRecording(filePath: String, syncRestartInstrumental: Boolean): Boolean
    external fun nativeStopRecording()
    external fun nativePollTelemetry(outArray: FloatArray)

    override fun init() = nativeInit()
    override fun startEngine(): Boolean = nativeStartEngine()
    override fun stopEngine() = nativeStopEngine()
    override fun release() = nativeRelease()

    override fun setInputDevice(deviceId: Int, micProfileOrdinal: Int, supportsUnprocessed: Boolean) =
        nativeSetInputDevice(deviceId, micProfileOrdinal, supportsUnprocessed)

    override fun setOutputDevice(deviceId: Int) = nativeSetOutputDevice(deviceId)
    override fun setMonitoringMuted(muted: Boolean) = nativeSetMonitoringMuted(muted)
    override fun setBypassAutoTune(bypass: Boolean) = nativeSetBypassAutoTune(bypass)
    override fun setPreset(presetOrdinal: Int) = nativeSetPreset(presetOrdinal)
    override fun setAutoKeyEnabled(enabled: Boolean) = nativeSetAutoKeyEnabled(enabled)
    override fun setKeyAndScale(rootKey: Int, scaleOrdinal: Int) = nativeSetKeyAndScale(rootKey, scaleOrdinal)
    override fun setRetuneSpeedMs(retuneMs: Float) = nativeSetRetuneSpeedMs(retuneMs)
    override fun setCorrectionAmount(amount01: Float) = nativeSetCorrectionAmount(amount01)
    override fun setHumanize(humanize01: Float) = nativeSetHumanize(humanize01)
    override fun setReverbMix(reverb01: Float) = nativeSetReverbMix(reverb01)
    override fun setVocalVolume(gain01: Float) = nativeSetVocalVolume(gain01)

    override fun loadInstrumental(
        pcmData: FloatArray,
        numFrames: Int,
        channels: Int,
        sampleRate: Int,
        autoApplyKey: Boolean
    ): IntArray = nativeLoadInstrumental(pcmData, numFrames, channels, sampleRate, autoApplyKey)

    override fun clearInstrumental() = nativeClearInstrumental()
    override fun setInstrumentalPlaying(playing: Boolean) = nativeSetInstrumentalPlaying(playing)
    override fun seekInstrumental(position01: Float) = nativeSeekInstrumental(position01)
    override fun setInstrumentalVolume(gain01: Float) = nativeSetInstrumentalVolume(gain01)
    override fun startRecording(filePath: String, syncRestartInstrumental: Boolean): Boolean =
        nativeStartRecording(filePath, syncRestartInstrumental)
    override fun stopRecording() = nativeStopRecording()

    @Synchronized
    override fun pollTelemetry(): LivePitchTelemetry {
        nativePollTelemetry(telemetryBuffer)
        val isVoiced = telemetryBuffer[4] > 0.5f
        val noteClass = telemetryBuffer[5].toInt()
        val octave = telemetryBuffer[6].toInt()
        val noteStr = if (isVoiced) MusicalKey.fromPitchClass(noteClass).label else "—"

        return LivePitchTelemetry(
            detectedHz = telemetryBuffer[0],
            targetNoteName = noteStr,
            targetOctave = octave,
            centsError = telemetryBuffer[2],
            confidence = telemetryBuffer[3],
            isVoiced = isVoiced,
            activeKey = MusicalKey.fromPitchClass(telemetryBuffer[7].toInt()),
            activeScale = MusicalScale.fromOrdinal(telemetryBuffer[8].toInt()),
            autoKeyLocked = telemetryBuffer[9] > 0.5f,
            inputLevelDb = telemetryBuffer[10],
            outputLevelDb = telemetryBuffer[11],
            autoGainBoostDb = telemetryBuffer[12],
            backingPlaying = telemetryBuffer[14] > 0.5f,
            backingProgress = telemetryBuffer[15],
            backingPositionSec = telemetryBuffer[16],
            backingDurationSec = telemetryBuffer[17],
            isRecording = telemetryBuffer[18] > 0.5f,
            recordedDurationSec = telemetryBuffer[19],
            latencyMs = telemetryBuffer[20],
            sampleRateHz = telemetryBuffer[21].toInt().coerceAtLeast(44100)
        )
    }
}
