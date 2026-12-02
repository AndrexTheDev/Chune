#include "OboeAudioEngine.h"
#include <cmath>
#include <jni.h>
#include <memory>
#include <mutex>
#include <string>

namespace {
std::mutex gEngineMutex;
std::unique_ptr<chune::audio::OboeAudioEngine> gEngine;

chune::audio::OboeAudioEngine* getOrCreateEngine() {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    if (!gEngine) {
        gEngine = std::make_unique<chune::audio::OboeAudioEngine>();
    }
    return gEngine.get();
}
} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeInit(JNIEnv* /*env*/, jobject /*thiz*/) {
    getOrCreateEngine();
}

JNIEXPORT jboolean JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeStartEngine(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getOrCreateEngine()->startEngine() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeStopEngine(JNIEnv* /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    if (gEngine) {
        gEngine->stopEngine();
    }
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeRelease(JNIEnv* /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    if (gEngine) {
        gEngine->stopEngine();
        gEngine.reset();
    }
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetInputDevice(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint deviceId,
    jint micProfileOrdinal,
    jboolean supportsUnprocessed) {
    auto profile = static_cast<chune::dsp::MicProfile>(micProfileOrdinal);
    getOrCreateEngine()->setInputDevice(deviceId, profile, supportsUnprocessed == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetOutputDevice(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint deviceId) {
    getOrCreateEngine()->setOutputDevice(deviceId);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetMonitoringMuted(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean muted) {
    getOrCreateEngine()->dsp().setMonitoringMuted(muted == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetVocalEarMonitorMuted(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean muted) {
    getOrCreateEngine()->dsp().setVocalEarMonitorMuted(muted == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetBypassAutoTune(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean bypass) {
    getOrCreateEngine()->dsp().setBypassAutoTune(bypass == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetDenoiserEnabled(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean enabled) {
    getOrCreateEngine()->dsp().setDenoiserEnabled(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetDenoiserSuppressionAmount(
    JNIEnv* /*env*/, jobject /*thiz*/, jfloat amount01) {
    getOrCreateEngine()->dsp().setDenoiserSuppressionAmount(amount01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetPreset(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint presetOrdinal) {
    getOrCreateEngine()->dsp().setPreset(static_cast<chune::dsp::PresetId>(presetOrdinal));
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetAutoKeyEnabled(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean enabled) {
    getOrCreateEngine()->dsp().setAutoKeyEnabled(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetKeyAndScale(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint rootKey,
    jint scaleOrdinal) {
    getOrCreateEngine()->dsp().setKeyAndScale(
        rootKey,
        static_cast<chune::dsp::ScaleType>(scaleOrdinal));
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetCustomNoteMask(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint mask12) {
    getOrCreateEngine()->dsp().setCustomNoteMask(static_cast<uint16_t>(mask12 & 0x0FFF));
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetRetuneSpeedMs(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat retuneMs) {
    getOrCreateEngine()->dsp().setRetuneSpeedMs(retuneMs);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetCorrectionAmount(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat amount01) {
    getOrCreateEngine()->dsp().setCorrectionAmount(amount01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetHumanize(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat humanize01) {
    getOrCreateEngine()->dsp().setHumanize(humanize01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetFlexTune(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat flex01) {
    getOrCreateEngine()->dsp().setFlexTune(flex01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetNoteStabilizerMs(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat stabMs) {
    getOrCreateEngine()->dsp().setNoteStabilizerMs(stabMs);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetNoteTransitionMs(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat transitionMs) {
    getOrCreateEngine()->dsp().setNoteTransitionMs(transitionMs);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetSustainedVibratoCents(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat cents) {
    getOrCreateEngine()->dsp().setSustainedVibratoCents(cents);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetTransposeSemitones(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat semitones) {
    getOrCreateEngine()->dsp().setTransposeSemitones(semitones);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetFormantSemitones(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat semitones) {
    getOrCreateEngine()->dsp().setFormantSemitones(semitones);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetReverbMix(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat reverb01) {
    getOrCreateEngine()->dsp().setReverbMix(reverb01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetHarmonyMix(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat harmony01) {
    getOrCreateEngine()->dsp().setHarmonyMix(harmony01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetHarmonyVoicingMode(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint voicingOrdinal) {
    getOrCreateEngine()->dsp().setHarmonyVoicingMode(static_cast<int32_t>(voicingOrdinal));
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetSubOctaveMix(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat sub01) {
    getOrCreateEngine()->dsp().setSubOctaveMix(sub01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetDoublerMix(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat doubler01) {
    getOrCreateEngine()->dsp().setDoublerMix(doubler01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetDelayMix(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat delay01) {
    getOrCreateEngine()->dsp().setDelayMix(delay01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetDelaySubdivision(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint subdivOrdinal) {
    getOrCreateEngine()->dsp().setDelaySubdivision(subdivOrdinal);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetDeEsserStrength(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat strength01) {
    getOrCreateEngine()->dsp().setDeEsserStrength(strength01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetPlosiveShieldStrength(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat strength01) {
    getOrCreateEngine()->dsp().setPlosiveShieldStrength(strength01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetDeEsserCrossoverHz(
    JNIEnv* /*env*/, jobject /*thiz*/, jfloat frequencyHz) {
    getOrCreateEngine()->dsp().setDeEsserCrossoverHz(frequencyHz);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetTubeDrive(JNIEnv*, jobject, jfloat value) {
    getOrCreateEngine()->dsp().setTubeDrive(value);
}
JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetStereoWidth(JNIEnv*, jobject, jfloat value) {
    getOrCreateEngine()->dsp().setStereoWidth(value);
}
JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetBreathControlStrength(JNIEnv*, jobject, jfloat value) {
    getOrCreateEngine()->dsp().setBreathControlStrength(value);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetBeatDuckingAmount(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat amount01) {
    getOrCreateEngine()->dsp().setBeatDuckingAmount(amount01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetNoiseGateThresholdDb(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat thresholdDb) {
    getOrCreateEngine()->dsp().setNoiseGateThresholdDb(thresholdDb);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetVocalVolume(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat gain01) {
    getOrCreateEngine()->dsp().setVocalVolume(gain01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetInputTrimDb(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat trimDb) {
    getOrCreateEngine()->dsp().setInputTrimDb(trimDb);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetA4ReferenceHz(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat a4Hz) {
    getOrCreateEngine()->dsp().setA4ReferenceHz(a4Hz);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetManualBpm(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat bpm) {
    getOrCreateEngine()->dsp().setManualBpm(bpm);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeStartLatencyCalibration(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    getOrCreateEngine()->dsp().startChirpLatencyCalibration();
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetManualLatencyOverrideMs(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat latencyMs) {
    getOrCreateEngine()->dsp().setManualLatencyOverrideMs(latencyMs);
}

JNIEXPORT jintArray JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeLoadInstrumental(
    JNIEnv* env,
    jobject /*thiz*/,
    jfloatArray pcmData,
    jint numFrames,
    jint channels,
    jint sampleRate,
    jboolean autoApplyKey) {

    jint resultMeta[4] = {0, 2, 0, 120}; // [rootKey, scaleOrdinal, lockedFlag, detectedBpmRounded]
    if (pcmData != nullptr && numFrames > 0) {
        jfloat* ptr = env->GetFloatArrayElements(pcmData, nullptr);
        if (ptr != nullptr) {
            auto* eng = getOrCreateEngine();
            auto detected = eng->dsp().loadInstrumentalTrack(
                ptr, numFrames, channels, sampleRate, autoApplyKey == JNI_TRUE);
            resultMeta[0] = detected.rootKey;
            resultMeta[1] = static_cast<jint>(detected.scale);
            resultMeta[2] = detected.locked ? 1 : 0;
            resultMeta[3] = static_cast<jint>(std::lround(eng->dsp().getDetectedBpm()));
            env->ReleaseFloatArrayElements(pcmData, ptr, JNI_ABORT);
        }
    }
    jintArray out = env->NewIntArray(4);
    if (out != nullptr) {
        env->SetIntArrayRegion(out, 0, 4, resultMeta);
    }
    return out;
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeClearInstrumental(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    getOrCreateEngine()->dsp().clearInstrumentalTrack();
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetInstrumentalPlaying(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean playing) {
    getOrCreateEngine()->dsp().setInstrumentalPlaying(playing == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetInstrumentalLooping(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean looping) {
    getOrCreateEngine()->dsp().setInstrumentalLooping(looping == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetInstrumentalLoopRegion(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat start01,
    jfloat end01) {
    getOrCreateEngine()->dsp().setInstrumentalLoopRegionNormalized(start01, end01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeClearInstrumentalLoopRegion(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    getOrCreateEngine()->dsp().clearInstrumentalLoopRegion();
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSeekInstrumental(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat position01) {
    getOrCreateEngine()->dsp().seekInstrumentalNormalized(position01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetInstrumentalVolume(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat gain01) {
    getOrCreateEngine()->dsp().setInstrumentalVolume(gain01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetInstrumentalPitchSemitones(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat semitones) {
    getOrCreateEngine()->dsp().setInstrumentalPitchSemitones(semitones);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetMetronomeEnabled(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean enabled) {
    getOrCreateEngine()->dsp().setMetronomeEnabled(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetReferenceToneEnabled(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean enabled) {
    getOrCreateEngine()->dsp().setReferenceToneEnabled(enabled == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeLoadOverdubReference(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring wavPath,
    jdouble backingStartFrame) {
    if (wavPath == nullptr) return JNI_FALSE;
    const char* raw = env->GetStringUTFChars(wavPath, nullptr);
    if (!raw) return JNI_FALSE;
    std::string pathStr(raw);
    env->ReleaseStringUTFChars(wavPath, raw);
    return getOrCreateEngine()->dsp().loadOverdubReferenceWav(pathStr, backingStartFrame) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeClearOverdubReference(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    getOrCreateEngine()->dsp().clearOverdubReference();
}

JNIEXPORT jboolean JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeStartRecording(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring filePath,
    jboolean syncRestartInstrumental,
    jint countInBeats) {
    if (filePath == nullptr) return JNI_FALSE;
    const char* rawPath = env->GetStringUTFChars(filePath, nullptr);
    if (!rawPath) return JNI_FALSE;
    std::string pathStr(rawPath);
    env->ReleaseStringUTFChars(filePath, rawPath);

    const bool ok = getOrCreateEngine()->dsp().startRecordingTake(
        pathStr, syncRestartInstrumental == JNI_TRUE, static_cast<int32_t>(countInBeats));
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jdouble JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeGetLastRecordingBackingStartFrame(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    return getOrCreateEngine()->dsp().getLastRecordingBackingStartFrame();
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeStopRecording(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    getOrCreateEngine()->dsp().stopRecordingTake();
}

JNIEXPORT jboolean JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeRenderNonDestructiveTake(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring dryStemPath,
    jstring outputWavPath,
    jint presetOrdinal,
    jint rootKey,
    jint scaleOrdinal,
    jint customNoteMask,
    jfloat retuneSpeedMs,
    jfloat humanize,
    jfloat flexTune,
    jfloat noteStabilizerMs,
    jfloat noteTransitionMs,
    jfloat vibratoDepthCents,
    jfloat transposeSemitones,
    jfloat formantSemitones,
    jfloat harmonyMix,
    jint harmonyVoicingMode,
    jfloat reverbMix,
    jfloat subOctaveMix,
    jfloat doublerMix,
    jfloat delayMix,
    jint delaySubdivision,
    jfloat vocalVolume,
    jfloat backingVolume,
    jfloat backingPitchSemitones,
    jfloat beatDuckingAmount,
    jfloat tubeDrive,
    jfloat stereoWidth,
    jdouble backingStartFrame,
    jboolean includeBackingTrack,
    jboolean enableDenoiser,
    jfloat denoiserSuppressionAmount,
    jint latencyShiftMode,
    jint bitsPerSample) {

    if (!dryStemPath || !outputWavPath) return JNI_FALSE;
    const char* rawDry = env->GetStringUTFChars(dryStemPath, nullptr);
    const char* rawOut = env->GetStringUTFChars(outputWavPath, nullptr);
    if (!rawDry || !rawOut) {
        if (rawDry) env->ReleaseStringUTFChars(dryStemPath, rawDry);
        if (rawOut) env->ReleaseStringUTFChars(outputWavPath, rawOut);
        return JNI_FALSE;
    }
    std::string dryStr(rawDry);
    std::string outStr(rawOut);
    env->ReleaseStringUTFChars(dryStemPath, rawDry);
    env->ReleaseStringUTFChars(outputWavPath, rawOut);

    auto* engine = getOrCreateEngine();
    chune::dsp::NonDestructiveRemixParams params{};
    params.presetId = static_cast<chune::dsp::PresetId>(presetOrdinal);
    params.rootKey = rootKey;
    params.scaleType = static_cast<chune::dsp::ScaleType>(scaleOrdinal);
    params.customNoteMask = static_cast<uint16_t>(customNoteMask & 0x0FFF);
    params.retuneSpeedMs = retuneSpeedMs;
    params.humanize = humanize;
    params.flexTune = flexTune;
    params.noteStabilizerMs = noteStabilizerMs;
    params.noteTransitionMs = noteTransitionMs;
    params.vibratoDepthCents = vibratoDepthCents;
    params.transposeSemitones = transposeSemitones;
    params.formantSemitones = formantSemitones;
    params.harmonyMix = harmonyMix;
    params.harmonyVoicingMode = static_cast<int32_t>(harmonyVoicingMode);
    params.reverbMix = reverbMix;
    params.subOctaveMix = subOctaveMix;
    params.doublerMix = doublerMix;
    params.delayMix = delayMix;
    params.delaySubdivision = static_cast<int32_t>(delaySubdivision);
    params.vocalVolume = vocalVolume;
    params.backingVolume = backingVolume;
    params.backingPitchSemitones = (backingPitchSemitones < -50.0f)
        ? engine->dsp().getInstrumentalPitchSemitones()
        : backingPitchSemitones;
    params.beatDuckingAmount = (beatDuckingAmount < 0.0f)
        ? engine->dsp().getBeatDuckingAmount()
        : beatDuckingAmount;
    params.tubeDrive = tubeDrive;
    params.stereoWidth = stereoWidth;
    params.a4ReferenceHz = engine->dsp().getA4ReferenceHz();
    params.bpm = engine->dsp().getDetectedBpm();
    params.latencyCompensationMs = engine->dsp().getRoundTripLatencyMs();
    params.backingStartFrame = backingStartFrame;
    params.includeBackingTrack = (includeBackingTrack == JNI_TRUE);
    params.enableDenoiser = (enableDenoiser == JNI_TRUE);
    params.denoiserSuppressionAmount = std::clamp(denoiserSuppressionAmount, 0.0f, 1.0f);
    params.latencyShiftMode = static_cast<int32_t>(latencyShiftMode);
    params.outputBitsPerSample = static_cast<int16_t>(bitsPerSample);

    return engine->dsp().renderNonDestructiveTake(dryStr, outStr, params) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jintArray JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeExtractVocalMidiNotes(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring dryStemPath,
    jint rootKey,
    jint scaleOrdinal,
    jint customNoteMask,
    jfloat a4ReferenceHz,
    jint transposeSemitones) {

    if (!dryStemPath) return env->NewIntArray(0);
    const char* rawDry = env->GetStringUTFChars(dryStemPath, nullptr);
    if (!rawDry) return env->NewIntArray(0);
    std::string dryStr(rawDry);
    env->ReleaseStringUTFChars(dryStemPath, rawDry);

    const auto notes = chune::dsp::ChuneDspPipeline::extractVocalMidiNotes(
        dryStr,
        rootKey,
        static_cast<chune::dsp::ScaleType>(scaleOrdinal),
        static_cast<uint16_t>(customNoteMask & 0x0FFF),
        a4ReferenceHz,
        static_cast<int32_t>(transposeSemitones));

    const jsize flatLen = static_cast<jsize>(notes.size() * 4);
    jintArray result = env->NewIntArray(flatLen);
    if (!result || flatLen == 0) return result;

    std::vector<jint> flat(static_cast<size_t>(flatLen));
    for (size_t i = 0; i < notes.size(); ++i) {
        flat[i * 4 + 0] = notes[i].midiNote;
        flat[i * 4 + 1] = notes[i].velocity;
        flat[i * 4 + 2] = notes[i].startMs;
        flat[i * 4 + 3] = notes[i].durationMs;
    }
    env->SetIntArrayRegion(result, 0, flatLen, flat.data());
    return result;
}

/**
 * Packed telemetry float[26] for zero-object-churn 60 FPS UI polling:
 *  [0] detectedHz
 *  [1] targetMidi
 *  [2] centsError
 *  [3] pitchConfidence
 *  [4] isVoiced (1f/0f)
 *  [5] targetNoteClass (0..11)
 *  [6] targetOctave
 *  [7] activeRootKey (0..11)
 *  [8] activeScaleType
 *  [9] autoKeyLocked (1f/0f)
 * [10] inputLevelDb
 * [11] outputLevelDb
 * [12] autoGainBoostDb
 * [13] backingTrackLoaded (1f/0f)
 * [14] backingTrackPlaying (1f/0f)
 * [15] backingTrackProgress (0..1)
 * [16] backingTrackPositionSec
 * [17] backingTrackDurationSec
 * [18] isRecording (1f/0f)
 * [19] recordedDurationSec
 * [20] estimatedLatencyMs
 * [21] sampleRate
 * [22] detectedBpm
 * [23] deEsserReductionDb
 * [24] xRunCount
 * [25] overdubLoaded (1f/0f)
 */
JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativePollTelemetry(
    JNIEnv* env,
    jobject /*thiz*/,
    jfloatArray outArray) {

    if (outArray == nullptr || env->GetArrayLength(outArray) < 37) return;

    auto* engine = getOrCreateEngine();
    engine->pollHardwareDiagnostics();
    const auto snap = engine->dsp().getTelemetry();

    jfloat packed[37];
    packed[0] = snap.detectedHz;
    packed[1] = snap.targetMidi;
    packed[2] = snap.centsError;
    packed[3] = snap.pitchConfidence;
    packed[4] = snap.isVoiced ? 1.0f : 0.0f;
    packed[5] = static_cast<jfloat>(snap.targetNoteClass);
    packed[6] = static_cast<jfloat>(snap.targetOctave);
    packed[7] = static_cast<jfloat>(snap.activeRootKey);
    packed[8] = static_cast<jfloat>(snap.activeScaleType);
    packed[9] = snap.autoKeyLocked ? 1.0f : 0.0f;
    packed[10] = snap.inputLevelDb;
    packed[11] = snap.outputLevelDb;
    packed[12] = snap.autoGainBoostDb;
    packed[13] = snap.backingTrackLoaded ? 1.0f : 0.0f;
    packed[14] = snap.backingTrackPlaying ? 1.0f : 0.0f;
    packed[15] = snap.backingTrackProgress;
    packed[16] = snap.backingTrackPositionSec;
    packed[17] = snap.backingTrackDurationSec;
    packed[18] = snap.isRecording ? 1.0f : 0.0f;
    packed[19] = snap.recordedDurationSec;
    packed[20] = static_cast<jfloat>(engine->getEstimatedLatencyMs());
    packed[21] = static_cast<jfloat>(engine->getActiveSampleRate());
    packed[22] = snap.detectedBpm;
    packed[23] = snap.deEsserReductionDb;
    packed[24] = static_cast<jfloat>(engine->getXRunCount());
    packed[25] = engine->dsp().hasOverdubReference() ? 1.0f : 0.0f;
    packed[26] = engine->dsp().isCalibratingLatency() ? 1.0f : 0.0f;
    packed[27] = engine->dsp().getRoundTripLatencyMs();
    packed[28] = static_cast<jfloat>(engine->dsp().getCountInBeatNumber());
    packed[29] = engine->dsp().isInstrumentalLooping() ? 1.0f : 0.0f;
    packed[30] = static_cast<jfloat>(engine->dsp().getEffectivePitchClassMask());
    packed[31] = engine->dsp().hasValidCalibrationResult() ? 1.0f : 0.0f;
    packed[32] = snap.smoothedTargetMidi;
    packed[33] = snap.plosiveReductionDb;
    packed[34] = snap.beatDuckingDb;
    packed[35] = snap.compReductionDb;
    packed[36] = snap.breathReductionDb;

    env->SetFloatArrayRegion(outArray, 0, 37, packed);
}

} // extern "C"
