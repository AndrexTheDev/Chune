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
    fun setVocalEarMonitorMuted(muted: Boolean)
    fun setBypassAutoTune(bypass: Boolean)
    fun setDenoiserEnabled(enabled: Boolean)
    fun setDenoiserSuppressionAmount(amount01: Float)
    fun setPreset(presetOrdinal: Int)
    fun setAutoKeyEnabled(enabled: Boolean)
    fun setKeyAndScale(rootKey: Int, scaleOrdinal: Int)
    fun setCustomNoteMask(mask12: Int)
    fun setRetuneSpeedMs(retuneMs: Float)
    fun setCorrectionAmount(amount01: Float)
    fun setHumanize(humanize01: Float)
    fun setFlexTune(flex01: Float)
    fun setNoteStabilizerMs(stabMs: Float)
    fun setNoteTransitionMs(transitionMs: Float)
    fun setSustainedVibratoCents(cents: Float)
    fun setTransposeSemitones(semitones: Float)
    fun setFormantSemitones(semitones: Float)
    fun setReverbMix(reverb01: Float)
    fun setHarmonyMix(harmony01: Float)
    fun setHarmonyVoicingMode(voicingOrdinal: Int)
    fun setSubOctaveMix(sub01: Float)
    fun setDoublerMix(doubler01: Float)
    fun setDelayMix(delay01: Float)
    fun setDelaySubdivision(subdivOrdinal: Int)
    fun setDeEsserStrength(strength01: Float)
    fun setDeEsserCrossoverHz(frequencyHz: Float)
    fun setPlosiveShieldStrength(strength01: Float)
    fun setTubeDrive(value: Float)
    fun setBreathControlStrength(value: Float)
    fun setStereoWidth(value: Float)
    fun setBeatDuckingAmount(amount01: Float)
    fun setNoiseGateThresholdDb(thresholdDb: Float)
    fun setVocalVolume(gain01: Float)
    fun setInputTrimDb(trimDb: Float)
    fun setA4ReferenceHz(a4Hz: Float)
    fun setManualBpm(bpm: Float)
    fun startLatencyCalibration()
    fun setManualLatencyOverrideMs(latencyMs: Float)
    fun loadInstrumental(
        pcmData: FloatArray,
        numFrames: Int,
        channels: Int,
        sampleRate: Int,
        autoApplyKey: Boolean
    ): IntArray
    fun clearInstrumental()
    fun setInstrumentalPlaying(playing: Boolean)
    fun setInstrumentalLooping(looping: Boolean)
    fun setInstrumentalLoopRegion(start01: Float, end01: Float)
    fun clearInstrumentalLoopRegion()
    fun seekInstrumental(position01: Float)
    fun setInstrumentalVolume(gain01: Float)
    fun setInstrumentalPitchSemitones(semitones: Float)
    fun setMetronomeEnabled(enabled: Boolean)
    fun setReferenceToneEnabled(enabled: Boolean)
    fun loadOverdubReference(wavPath: String, backingStartFrame: Double = 0.0): Boolean
    fun clearOverdubReference()
    fun startRecording(filePath: String, syncRestartInstrumental: Boolean, countInBeats: Int = 0): Boolean
    fun getLastRecordingBackingStartFrame(): Double
    fun stopRecording()
    fun renderNonDestructiveTake(
        dryStemPath: String,
        outputWavPath: String,
        presetOrdinal: Int,
        rootKey: Int,
        scaleOrdinal: Int,
        customNoteMask: Int = 0,
        retuneSpeedMs: Float,
        humanize: Float = -1f,
        flexTune: Float = -1f,
        noteStabilizerMs: Float = -1f,
        noteTransitionMs: Float = -1f,
        vibratoDepthCents: Float = -1f,
        transposeSemitones: Float = 0f,
        formantSemitones: Float,
        harmonyMix: Float,
        harmonyVoicingMode: Int = 0,
        reverbMix: Float,
        subOctaveMix: Float = -1f,
        doublerMix: Float = -1f,
        delayMix: Float = -1f,
        delaySubdivision: Int = 0,
        vocalVolume: Float,
        backingVolume: Float,
        backingPitchSemitones: Float = -99f,
        beatDuckingAmount: Float = -1f,
        tubeDrive: Float = 0f,
        stereoWidth: Float = 1f,
        backingStartFrame: Double,
        includeBackingTrack: Boolean,
        enableDenoiser: Boolean = false,
        denoiserSuppressionAmount: Float = 0.65f,
        latencyShiftMode: Int = -1,
        bitsPerSample: Int
    ): Boolean
    fun extractVocalMidiNotes(
        dryStemPath: String,
        rootKey: Int,
        scaleOrdinal: Int,
        customNoteMask: Int = 0,
        a4ReferenceHz: Float = 440f,
        transposeSemitones: Int = 0
    ): IntArray
    fun pollTelemetry(): LivePitchTelemetry
}

object NativeAudioBridge : AudioEngineController {
    init {
        System.loadLibrary("chune_audio")
    }

    private val telemetryBuffer = FloatArray(37)

    external fun nativeInit()
    external fun nativeStartEngine(): Boolean
    external fun nativeStopEngine()
    external fun nativeRelease()
    external fun nativeSetInputDevice(deviceId: Int, micProfileOrdinal: Int, supportsUnprocessed: Boolean)
    external fun nativeSetOutputDevice(deviceId: Int)
    external fun nativeSetMonitoringMuted(muted: Boolean)
    external fun nativeSetVocalEarMonitorMuted(muted: Boolean)
    external fun nativeSetBypassAutoTune(bypass: Boolean)
    external fun nativeSetDenoiserEnabled(enabled: Boolean)
    external fun nativeSetDenoiserSuppressionAmount(amount01: Float)
    external fun nativeSetPreset(presetOrdinal: Int)
    external fun nativeSetAutoKeyEnabled(enabled: Boolean)
    external fun nativeSetKeyAndScale(rootKey: Int, scaleOrdinal: Int)
    external fun nativeSetCustomNoteMask(mask12: Int)
    external fun nativeSetRetuneSpeedMs(retuneMs: Float)
    external fun nativeSetCorrectionAmount(amount01: Float)
    external fun nativeSetHumanize(humanize01: Float)
    external fun nativeSetFlexTune(flex01: Float)
    external fun nativeSetNoteStabilizerMs(stabMs: Float)
    external fun nativeSetNoteTransitionMs(transitionMs: Float)
    external fun nativeSetSustainedVibratoCents(cents: Float)
    external fun nativeSetTransposeSemitones(semitones: Float)
    external fun nativeSetFormantSemitones(semitones: Float)
    external fun nativeSetReverbMix(reverb01: Float)
    external fun nativeSetHarmonyMix(harmony01: Float)
    external fun nativeSetHarmonyVoicingMode(voicingOrdinal: Int)
    external fun nativeSetSubOctaveMix(sub01: Float)
    external fun nativeSetDoublerMix(doubler01: Float)
    external fun nativeSetDelayMix(delay01: Float)
    external fun nativeSetDelaySubdivision(subdivOrdinal: Int)
    external fun nativeSetDeEsserStrength(strength01: Float)
    external fun nativeSetDeEsserCrossoverHz(frequencyHz: Float)
    external fun nativeSetPlosiveShieldStrength(strength01: Float)
    external fun nativeSetTubeDrive(value: Float)
    external fun nativeSetBreathControlStrength(value: Float)
    external fun nativeSetStereoWidth(value: Float)
    external fun nativeSetBeatDuckingAmount(amount01: Float)
    external fun nativeSetNoiseGateThresholdDb(thresholdDb: Float)
    external fun nativeSetVocalVolume(gain01: Float)
    external fun nativeSetInputTrimDb(trimDb: Float)
    external fun nativeSetA4ReferenceHz(a4Hz: Float)
    external fun nativeSetManualBpm(bpm: Float)
    external fun nativeStartLatencyCalibration()
    external fun nativeSetManualLatencyOverrideMs(latencyMs: Float)
    external fun nativeLoadInstrumental(
        pcmData: FloatArray,
        numFrames: Int,
        channels: Int,
        sampleRate: Int,
        autoApplyKey: Boolean
    ): IntArray
    external fun nativeClearInstrumental()
    external fun nativeSetInstrumentalPlaying(playing: Boolean)
    external fun nativeSetInstrumentalLooping(looping: Boolean)
    external fun nativeSetInstrumentalLoopRegion(start01: Float, end01: Float)
    external fun nativeClearInstrumentalLoopRegion()
    external fun nativeSeekInstrumental(position01: Float)
    external fun nativeSetInstrumentalVolume(gain01: Float)
    external fun nativeSetInstrumentalPitchSemitones(semitones: Float)
    external fun nativeSetMetronomeEnabled(enabled: Boolean)
    external fun nativeSetReferenceToneEnabled(enabled: Boolean)
    external fun nativeLoadOverdubReference(wavPath: String, backingStartFrame: Double): Boolean
    external fun nativeClearOverdubReference()
    external fun nativeStartRecording(filePath: String, syncRestartInstrumental: Boolean, countInBeats: Int): Boolean
    external fun nativeGetLastRecordingBackingStartFrame(): Double
    external fun nativeStopRecording()
    external fun nativeRenderNonDestructiveTake(
        dryStemPath: String,
        outputWavPath: String,
        presetOrdinal: Int,
        rootKey: Int,
        scaleOrdinal: Int,
        customNoteMask: Int,
        retuneSpeedMs: Float,
        humanize: Float,
        flexTune: Float,
        noteStabilizerMs: Float,
        noteTransitionMs: Float,
        vibratoDepthCents: Float,
        transposeSemitones: Float,
        formantSemitones: Float,
        harmonyMix: Float,
        harmonyVoicingMode: Int,
        reverbMix: Float,
        subOctaveMix: Float,
        doublerMix: Float,
        delayMix: Float,
        delaySubdivision: Int,
        vocalVolume: Float,
        backingVolume: Float,
        backingPitchSemitones: Float,
        beatDuckingAmount: Float,
        tubeDrive: Float,
        stereoWidth: Float,
        backingStartFrame: Double,
        includeBackingTrack: Boolean,
        enableDenoiser: Boolean,
        denoiserSuppressionAmount: Float,
        latencyShiftMode: Int,
        bitsPerSample: Int
    ): Boolean
    external fun nativeExtractVocalMidiNotes(
        dryStemPath: String,
        rootKey: Int,
        scaleOrdinal: Int,
        customNoteMask: Int,
        a4ReferenceHz: Float,
        transposeSemitones: Int
    ): IntArray
    external fun nativePollTelemetry(outArray: FloatArray)

    override fun init() = nativeInit()
    override fun startEngine(): Boolean = nativeStartEngine()
    override fun stopEngine() = nativeStopEngine()
    override fun release() = nativeRelease()

    override fun setInputDevice(deviceId: Int, micProfileOrdinal: Int, supportsUnprocessed: Boolean) =
        nativeSetInputDevice(deviceId, micProfileOrdinal, supportsUnprocessed)

    override fun setOutputDevice(deviceId: Int) = nativeSetOutputDevice(deviceId)
    override fun setMonitoringMuted(muted: Boolean) = nativeSetMonitoringMuted(muted)
    override fun setVocalEarMonitorMuted(muted: Boolean) = nativeSetVocalEarMonitorMuted(muted)
    override fun setBypassAutoTune(bypass: Boolean) = nativeSetBypassAutoTune(bypass)
    override fun setDenoiserEnabled(enabled: Boolean) = nativeSetDenoiserEnabled(enabled)
    override fun setDenoiserSuppressionAmount(amount01: Float) = nativeSetDenoiserSuppressionAmount(amount01)
    override fun setPreset(presetOrdinal: Int) = nativeSetPreset(presetOrdinal)
    override fun setAutoKeyEnabled(enabled: Boolean) = nativeSetAutoKeyEnabled(enabled)
    override fun setKeyAndScale(rootKey: Int, scaleOrdinal: Int) = nativeSetKeyAndScale(rootKey, scaleOrdinal)
    override fun setCustomNoteMask(mask12: Int) = nativeSetCustomNoteMask(mask12)
    override fun setRetuneSpeedMs(retuneMs: Float) = nativeSetRetuneSpeedMs(retuneMs)
    override fun setCorrectionAmount(amount01: Float) = nativeSetCorrectionAmount(amount01)
    override fun setHumanize(humanize01: Float) = nativeSetHumanize(humanize01)
    override fun setFlexTune(flex01: Float) = nativeSetFlexTune(flex01)
    override fun setNoteStabilizerMs(stabMs: Float) = nativeSetNoteStabilizerMs(stabMs)
    override fun setNoteTransitionMs(transitionMs: Float) = nativeSetNoteTransitionMs(transitionMs)
    override fun setSustainedVibratoCents(cents: Float) = nativeSetSustainedVibratoCents(cents)
    override fun setTransposeSemitones(semitones: Float) = nativeSetTransposeSemitones(semitones)
    override fun setFormantSemitones(semitones: Float) = nativeSetFormantSemitones(semitones)
    override fun setReverbMix(reverb01: Float) = nativeSetReverbMix(reverb01)
    override fun setHarmonyMix(harmony01: Float) = nativeSetHarmonyMix(harmony01)
    override fun setHarmonyVoicingMode(voicingOrdinal: Int) = nativeSetHarmonyVoicingMode(voicingOrdinal)
    override fun setSubOctaveMix(sub01: Float) = nativeSetSubOctaveMix(sub01)
    override fun setDoublerMix(doubler01: Float) = nativeSetDoublerMix(doubler01)
    override fun setDelayMix(delay01: Float) = nativeSetDelayMix(delay01)
    override fun setDelaySubdivision(subdivOrdinal: Int) = nativeSetDelaySubdivision(subdivOrdinal)
    override fun setDeEsserStrength(strength01: Float) = nativeSetDeEsserStrength(strength01)
    override fun setDeEsserCrossoverHz(frequencyHz: Float) = nativeSetDeEsserCrossoverHz(frequencyHz)
    override fun setPlosiveShieldStrength(strength01: Float) = nativeSetPlosiveShieldStrength(strength01)
    override fun setTubeDrive(value: Float) = nativeSetTubeDrive(value)
    override fun setBreathControlStrength(value: Float) = nativeSetBreathControlStrength(value)
    override fun setStereoWidth(value: Float) = nativeSetStereoWidth(value)
    override fun setBeatDuckingAmount(amount01: Float) = nativeSetBeatDuckingAmount(amount01)
    override fun setNoiseGateThresholdDb(thresholdDb: Float) = nativeSetNoiseGateThresholdDb(thresholdDb)
    override fun setVocalVolume(gain01: Float) = nativeSetVocalVolume(gain01)
    override fun setInputTrimDb(trimDb: Float) = nativeSetInputTrimDb(trimDb)
    override fun setA4ReferenceHz(a4Hz: Float) = nativeSetA4ReferenceHz(a4Hz)
    override fun setManualBpm(bpm: Float) = nativeSetManualBpm(bpm)
    override fun startLatencyCalibration() = nativeStartLatencyCalibration()
    override fun setManualLatencyOverrideMs(latencyMs: Float) = nativeSetManualLatencyOverrideMs(latencyMs)

    override fun loadInstrumental(
        pcmData: FloatArray,
        numFrames: Int,
        channels: Int,
        sampleRate: Int,
        autoApplyKey: Boolean
    ): IntArray = nativeLoadInstrumental(pcmData, numFrames, channels, sampleRate, autoApplyKey)

    override fun clearInstrumental() = nativeClearInstrumental()
    override fun setInstrumentalPlaying(playing: Boolean) = nativeSetInstrumentalPlaying(playing)
    override fun setInstrumentalLooping(looping: Boolean) = nativeSetInstrumentalLooping(looping)
    override fun setInstrumentalLoopRegion(start01: Float, end01: Float) =
        nativeSetInstrumentalLoopRegion(start01, end01)
    override fun clearInstrumentalLoopRegion() = nativeClearInstrumentalLoopRegion()
    override fun seekInstrumental(position01: Float) = nativeSeekInstrumental(position01)
    override fun setInstrumentalVolume(gain01: Float) = nativeSetInstrumentalVolume(gain01)
    override fun setInstrumentalPitchSemitones(semitones: Float) =
        nativeSetInstrumentalPitchSemitones(semitones)
    override fun setMetronomeEnabled(enabled: Boolean) = nativeSetMetronomeEnabled(enabled)
    override fun setReferenceToneEnabled(enabled: Boolean) = nativeSetReferenceToneEnabled(enabled)

    override fun loadOverdubReference(wavPath: String, backingStartFrame: Double): Boolean =
        nativeLoadOverdubReference(wavPath, backingStartFrame)
    override fun clearOverdubReference() = nativeClearOverdubReference()

    override fun startRecording(filePath: String, syncRestartInstrumental: Boolean, countInBeats: Int): Boolean =
        nativeStartRecording(filePath, syncRestartInstrumental, countInBeats)

    override fun getLastRecordingBackingStartFrame(): Double =
        nativeGetLastRecordingBackingStartFrame()

    override fun stopRecording() = nativeStopRecording()

    override fun renderNonDestructiveTake(
        dryStemPath: String,
        outputWavPath: String,
        presetOrdinal: Int,
        rootKey: Int,
        scaleOrdinal: Int,
        customNoteMask: Int,
        retuneSpeedMs: Float,
        humanize: Float,
        flexTune: Float,
        noteStabilizerMs: Float,
        noteTransitionMs: Float,
        vibratoDepthCents: Float,
        transposeSemitones: Float,
        formantSemitones: Float,
        harmonyMix: Float,
        harmonyVoicingMode: Int,
        reverbMix: Float,
        subOctaveMix: Float,
        doublerMix: Float,
        delayMix: Float,
        delaySubdivision: Int,
        vocalVolume: Float,
        backingVolume: Float,
        backingPitchSemitones: Float,
        beatDuckingAmount: Float,
        tubeDrive: Float,
        stereoWidth: Float,
        backingStartFrame: Double,
        includeBackingTrack: Boolean,
        enableDenoiser: Boolean,
        denoiserSuppressionAmount: Float,
        latencyShiftMode: Int,
        bitsPerSample: Int
    ): Boolean = nativeRenderNonDestructiveTake(
        dryStemPath,
        outputWavPath,
        presetOrdinal,
        rootKey,
        scaleOrdinal,
        customNoteMask,
        retuneSpeedMs,
        humanize,
        flexTune,
        noteStabilizerMs,
        noteTransitionMs,
        vibratoDepthCents,
        transposeSemitones,
        formantSemitones,
        harmonyMix,
        harmonyVoicingMode,
        reverbMix,
        subOctaveMix,
        doublerMix,
        delayMix,
        delaySubdivision,
        vocalVolume,
        backingVolume,
        backingPitchSemitones,
        beatDuckingAmount,
        tubeDrive,
        stereoWidth,
        backingStartFrame,
        includeBackingTrack,
        enableDenoiser,
        denoiserSuppressionAmount,
        latencyShiftMode,
        bitsPerSample
    )

    override fun extractVocalMidiNotes(
        dryStemPath: String,
        rootKey: Int,
        scaleOrdinal: Int,
        customNoteMask: Int,
        a4ReferenceHz: Float,
        transposeSemitones: Int
    ): IntArray = nativeExtractVocalMidiNotes(
        dryStemPath,
        rootKey,
        scaleOrdinal,
        customNoteMask,
        a4ReferenceHz,
        transposeSemitones
    )

    @Synchronized
    override fun pollTelemetry(): LivePitchTelemetry {
        nativePollTelemetry(telemetryBuffer)
        val isVoiced = telemetryBuffer[4] > 0.5f
        val noteClass = telemetryBuffer[5].toInt()
        val octave = telemetryBuffer[6].toInt()
        val noteStr = if (isVoiced) MusicalKey.fromPitchClass(noteClass).label else "—"

        return LivePitchTelemetry(
            detectedHz = telemetryBuffer[0],
            targetMidi = telemetryBuffer[1],
            smoothedTargetMidi = telemetryBuffer[32],
            targetNoteName = noteStr,
            targetOctave = octave,
            centsError = telemetryBuffer[2],
            confidence = telemetryBuffer[3],
            isVoiced = isVoiced,
            activeKey = MusicalKey.fromPitchClass(telemetryBuffer[7].toInt()),
            activeScale = MusicalScale.fromOrdinal(telemetryBuffer[8].toInt()),
            autoKeyLocked = telemetryBuffer[9] > 0.5f,
            detectedBpm = telemetryBuffer[22].coerceIn(65f, 190f),
            inputLevelDb = telemetryBuffer[10],
            outputLevelDb = telemetryBuffer[11],
            autoGainBoostDb = telemetryBuffer[12],
            deEsserReductionDb = telemetryBuffer[23],
            plosiveReductionDb = telemetryBuffer[33],
            beatDuckingDb = telemetryBuffer[34],
            compReductionDb = telemetryBuffer[35],
            breathReductionDb = telemetryBuffer[36],
            backingPlaying = telemetryBuffer[14] > 0.5f,
            backingProgress = telemetryBuffer[15],
            backingPositionSec = telemetryBuffer[16],
            backingDurationSec = telemetryBuffer[17],
            isRecording = telemetryBuffer[18] > 0.5f,
            recordedDurationSec = telemetryBuffer[19],
            latencyMs = telemetryBuffer[20],
            sampleRateHz = telemetryBuffer[21].toInt().coerceAtLeast(44100),
            xRunCount = telemetryBuffer[24].toInt(),
            overdubLoaded = telemetryBuffer[25] > 0.5f,
            isCalibratingLatency = telemetryBuffer[26] > 0.5f,
            roundTripCompMs = telemetryBuffer[27].coerceIn(0f, 350f),
            countInBeat = telemetryBuffer[28].toInt().coerceAtLeast(0),
            backingLooping = telemetryBuffer[29] > 0.5f,
            effectivePitchClassMask = telemetryBuffer[30].toInt() and 0x0FFF,
            calibrationSucceeded = telemetryBuffer[31] > 0.5f
        )
    }
}
