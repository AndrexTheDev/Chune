#include "OboeAudioEngine.h"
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
Java_com_chune_app_audio_NativeAudioBridge_nativeSetBypassAutoTune(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jboolean bypass) {
    getOrCreateEngine()->dsp().setBypassAutoTune(bypass == JNI_TRUE);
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
Java_com_chune_app_audio_NativeAudioBridge_nativeSetReverbMix(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat reverb01) {
    getOrCreateEngine()->dsp().setReverbMix(reverb01);
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeSetVocalVolume(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat gain01) {
    getOrCreateEngine()->dsp().setVocalVolume(gain01);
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

    jint resultMeta[3] = {0, 2, 0}; // [rootKey, scaleOrdinal, lockedFlag]
    if (pcmData != nullptr && numFrames > 0) {
        jfloat* ptr = env->GetFloatArrayElements(pcmData, nullptr);
        if (ptr != nullptr) {
            auto detected = getOrCreateEngine()->dsp().loadInstrumentalTrack(
                ptr, numFrames, channels, sampleRate, autoApplyKey == JNI_TRUE);
            resultMeta[0] = detected.rootKey;
            resultMeta[1] = static_cast<jint>(detected.scale);
            resultMeta[2] = detected.locked ? 1 : 0;
            env->ReleaseFloatArrayElements(pcmData, ptr, JNI_ABORT);
        }
    }
    jintArray out = env->NewIntArray(3);
    if (out != nullptr) {
        env->SetIntArrayRegion(out, 0, 3, resultMeta);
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

JNIEXPORT jboolean JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeStartRecording(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring filePath,
    jboolean syncRestartInstrumental) {
    if (filePath == nullptr) return JNI_FALSE;
    const char* rawPath = env->GetStringUTFChars(filePath, nullptr);
    if (!rawPath) return JNI_FALSE;
    std::string pathStr(rawPath);
    env->ReleaseStringUTFChars(filePath, rawPath);

    const bool ok = getOrCreateEngine()->dsp().startRecordingTake(
        pathStr, syncRestartInstrumental == JNI_TRUE);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativeStopRecording(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    getOrCreateEngine()->dsp().stopRecordingTake();
}

/**
 * Packed telemetry float[20] for zero-object-churn 60 FPS UI polling:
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
 */
JNIEXPORT void JNICALL
Java_com_chune_app_audio_NativeAudioBridge_nativePollTelemetry(
    JNIEnv* env,
    jobject /*thiz*/,
    jfloatArray outArray) {

    if (outArray == nullptr || env->GetArrayLength(outArray) < 22) return;

    auto* engine = getOrCreateEngine();
    const auto snap = engine->dsp().getTelemetry();

    jfloat packed[22];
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

    env->SetFloatArrayRegion(outArray, 0, 22, packed);
}

} // extern "C"
