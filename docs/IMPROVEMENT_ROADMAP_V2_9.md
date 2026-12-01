# Chune v2.9 — Hardware Direct Monitor Mode (Separated Acoustic Feedback Guard vs. Ear-Monitor Mute), Exact 24-Bit Video Envelope & Persisted Vocal Fader

Building systematically on **Chune v2.8** (`f6ba85a`), **Chune v2.9** resolves a critical studio hardware-interface recording bug discovered in `ChuneDspPipeline` + `ChuneStudioViewModel`, fixes a signed-byte peak-envelope distortion bug in `TakeExporter.kt`, and adds a persisted **Lead Vocal Mix Fader (`VOCAL`)** for live & recorded vocal-to-beat balancing:

---

## Technical Findings & v2.9 Engineering Milestones

### M2.9.1 — Decoupled Acoustic Feedback Safety Gate (`acousticSafetyMuted_`) vs. Hardware Direct Monitor Mode (`vocalMonitorMuted_`)
- **Critical Studio Bug Found (`ChuneDspPipeline.cpp` lines 242, 255, 456, 474 & `ChuneStudioViewModel.kt` line 614):**
  - Previously, a single boolean `monitorMuted_` controlled **both** the mandatory Phone-Mic Acoustic Feedback Safety Gate (`route.requiresHeadphonePrompt`) **and** the user's bottom-bar `LIVE / MUTED` ear-monitor toggle (`toggleLiveMonitor()`).
  - Whenever a singer using a **USB Audio Interface / USB Condenser Mic with hardware zero-latency direct monitoring** (e.g. Focusrite Scarlett, Rode NT-USB, Shure MV7) tapped **`LIVE -> MUTED`** to eliminate double-monitoring comb-filtering in their headphones while singing overChune's instrumental beat:
    1. `ChuneDspPipeline::processFullDuplex` zeroed `monoMicScratch_[i] = 0.0f` -> killing live pitch tracking & `PitchMeterVisualizer`!
    2. `stereoOutputInterleaved` zeroed **both** the vocal **and** the instrumental backing track + count-in click -> muting the beat in their headphones!
    3. Step 6 (`if (!muted && recValidCount > 0)`) **skipped `recorder_.pushStereoFrames` and `dryStemRecorder_.pushMonoFrames` completely** — producing an empty `0.0 s` recording while the UI showed `RECORD` active!
- **Solution:**
  - Separate `monitorMuted_` cleanly into two orthogonal atomic controls across `ChuneDspPipeline`, JNI (`jni_bridge.cpp`), `NativeAudioBridge.kt`, and `ChuneStudioViewModel.kt`:
    1. `setMonitoringMuted(bool safetyMuted)` — strict **Acoustic Feedback Safety Gate** (`route.requiresHeadphonePrompt` / `BECOMING_NOISY` / incoming call `AudioFocus`): mutes speaker output & halts recording to guarantee zero speaker howling.
    2. `setVocalEarMonitorMuted(bool directMonitorMute)` — **Hardware Direct Monitor Mode** (`LIVE` vs `DIRECT`): keeps the full microphone -> Auto-Tune DSP -> Pitch Visualizer -> Beat-Synced Stereo Master `.wav` & `.dry.wav` stem recorders **100% live and active**, keeps **Instrumental Beat + Overdub + 4-Beat Count-In Click** playing cleanly in the headphones, and omits *only* the software vocal loop (`vocL` / `vocR`) from `liveMonL` / `liveMonR`!

### M2.9.2 — Exact Little-Endian 16-Bit & 24-Bit Signed PCM Video Envelope Extractor (`TakeExporter.kt`)
- **Real Audio-Visual Bug Found (`TakeExporter.kt` lines 428–432):**
  - `extractFrameEnvelope` stepped through WAV bytes by `bytesPerSample * hdr.channels`, reading only `buf[i + bytesPerSample - 1].toInt()` without aligning `pos` (`(f * hdr.dataLength) / numVideoFrames`) to the multi-byte frame boundary (`frameAlign = bytesPerSample * hdr.channels`)!
  - Whenever `(f * hdr.dataLength) / numVideoFrames` was not an integer multiple of `4` (16-bit stereo) or `6` (24-bit stereo) — which occurs on **~75% of video frames** — `raf.seek(pos)` landed mid-sample on an arbitrary **LSB or middle byte** instead of the signed MSB! Quiet `-48 dBFS` room tone whose LSB toggled between `0xFF` (`-1`) and `0x80` (`-128`) falsely spiked `abs(hi) / 128f = 1.0f`, making the Neon Video ring jitter wildly during silent vocal pauses!
- **Solution:**
  - Align every seek offset strictly to `frameAlign = bytesPerSample * hdr.channels` (`alignedRel = (rawRel / frameAlign) * frameAlign`), and reconstruct full signed 16-bit (`Short`) or 24-bit (`s24`) PCM samples across channels in an extracted pure-Kotlin helper `computePcmPeakNormalized(buf, validBytes, bitsPerSample, channels)` directly covered by JVM unit tests!

### M2.9.3 — Persisted Lead Vocal Mix Fader (`VOCAL`, `0% .. 150%`) with Tap-to-Reset (`100%`)
- **Studio Mix Workflow (`ChuneStudioScreen.kt`, `ChuneStudioViewModel.kt`, `StudioPreferencesStore.kt`):**
  - While `ChuneDspPipeline` already supported `setVocalVolume(0.0f .. 1.8f)` and `BackingTrackDeck` exposed a beat volume slider, singers had no UI control to boost an intimate vocal (`+3.5 dB` / `150%`) over a loud mastered 2-track instrumental or tuck ad-libs (`75%`) into the pocket!
  - Expose a responsive **`VOCAL`** mix fader (`0% .. 150%`, default `100%` unity, tap label to reset to `100%`) in the Fine-Tune Macro rack and persist `vocalVolume` in `StudioPreferencesStore`.
