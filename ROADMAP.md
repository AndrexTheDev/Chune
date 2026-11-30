# Chune — Detailed Implementation Roadmap

This roadmap tracks the end-to-end engineering, DSP verification, Android application implementation, toolchain packaging, and GitHub Actions CI/CD verification for **Chune**.

---

## Phase 1: Systematic Research & Architecture Blueprint
- [x] **1.1** Research Android ultra-low-latency audio pipelines (AAudio, Google Oboe `FullDuplexStream`, exclusive mode, burst sizing, 16 KB page alignment).
- [x] **1.2** Research OEM phone microphone characteristics (`VOICE_RECOGNITION` vs. `UNPROCESSED` vs. `VOICE_PERFORMANCE`), MEMS sibilance roll-off, automatic RMS gain normalization, and USB microphone (`TYPE_USB_DEVICE` / `TYPE_USB_HEADSET`) plug-and-play behavior.
- [x] **1.3** Research real-time monophonic vocal pitch tracking (decimated YIN + CMNDF + parabolic refinement), musical scale quantization with hysteresis, Krumhansl-Schmuckler auto-key detection, and formant-preserving pitch-synchronous overlap-add (PSOLA / phase-aligned dual-grain) resynthesis.
- [x] **1.4** Document complete engineering architecture in `docs/RESEARCH_AND_ARCHITECTURE.md`.

---

## Phase 2: Repository Toolchains & Build Infrastructure
- [x] **2.1** Vendor Google Oboe `v1.11.2` C++ library directly in `third_party/oboe/`.
- [x] **2.2** Store official Gradle Wrapper (`8.11.1` — `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `gradle-wrapper.properties`) and centralized version catalog (`gradle/libs.versions.toml`) in the repository.
- [ ] **2.3** Create native host CMake build & test harness (`CMakeLists.txt` / `scripts/run_dsp_tests.sh`) and reproducible Android SDK/NDK setup toolchain script (`scripts/setup_android_toolchain.sh`).
- [ ] **2.4** Configure GitHub Actions CI/CD runner workflow (`.github/workflows/android-ci.yml`) to execute C++ DSP tests, Kotlin JVM unit tests, Android Lint, and assemble downloadable Debug & Release APKs.

---

## Phase 3: Real-Time C++17 Auto-Tune & Studio DSP Engine (`app/src/main/cpp/dsp/`)
- [ ] **3.1** `DspMath.h` & `BiquadFilter.h`: Fast math utilities, MIDI/Hz/cent conversions, lock-free SPSC ring buffer (`SpscRingBuffer.h`), and zero-allocation 2nd-order Butterworth / Shelf / Peaking biquad filters.
- [ ] **3.2** `UniversalMicConditioner.h/.cpp`: Automatic phone mic vs. USB mic conditioning (DC blocker, 80 Hz rumble HPF, phone MEMS high-shelf de-harshing filter, hysteresis noise gate, and adaptive vocal RMS auto-leveler).
- [ ] **3.3** `YinPitchDetector.h/.cpp`: Low-latency decimated YIN fundamental frequency ($f_0$) detector (65 Hz – 1000 Hz) with CMNDF, octave-error guard, parabolic interpolation, and voiced/unvoiced confidence estimation.
- [ ] **3.4** `ScaleQuantizer.h/.cpp` & `AutoKeyDetector.h/.cpp`: Musical root keys (12 keys) + scales (Chromatic, Major, Minor, Pentatonic, Phrygian/Trap, Blues), 18-cent note-boundary hysteresis, retune speed trajectory smoother, humanize logic, and real-time chroma-based Krumhansl-Schmuckler automatic key & scale detector.
- [ ] **3.5** `PitchCorrectorPsola.h/.cpp`: Real-time pitch-synchronous vocal resynthesizer with cross-correlation phase locking, formant-preserving grain windowing, subtle formant shift support (for Hyperpop preset), and automatic unvoiced consonant/sibilant crisp bypass crossfading.
- [ ] **3.6** `VocalEffectsChain.h/.cpp`: Studio vocal compressor, presence/warmth EQ, stereo vocal doubler, lush stereo plate reverb, and brickwall soft-knee master limiter.
- [ ] **3.7** `Presets.h`: Built-in studio genre presets (*Trap / Hard Tune*, *Modern Pop*, *R&B / Melodic*, *Natural / Indie*, *Hyperpop / Cyber*, *Studio Raw*) with instant lock-free switching.
- [ ] **3.8** `BackingTrackPlayer.h/.cpp` & `WavWriter.h/.cpp`: Sample-accurate lock-free stereo instrumental player (play/pause/seek/gain/loop) + background thread RIFF WAV recorder.
- [ ] **3.9** `ChuneDspPipeline.h/.cpp`: Master real-time processor integrating mic conditioning, auto-key, pitch correction, FX, backing track mixing, metering, and recording with zero heap allocations on the audio thread.

---

## Phase 4: Native C++ DSP Unit Tests & Real-Time Audio Benchmarks (`tests/cpp/`)
- [ ] **4.1** Test YIN pitch detector accuracy (< 2 cents error across 80 Hz – 880 Hz synthetic glottal vowels and vibrato signals; unvoiced noise rejection).
- [ ] **4.2** Test scale quantization, hysteresis stability, retune speed trajectories (0 ms instant snap vs. smooth natural glide), and Krumhansl-Schmuckler Auto-Key detection accuracy on C Major / A Minor / F# Minor progressions.
- [ ] **4.3** Test end-to-end `ChuneDspPipeline`: verify off-pitch sung melody (e.g., +38 cents sharp / -42 cents flat) is tuned accurately onto target scale notes, verify phone mic universal leveler normalizes quiet (-32 dBFS) and loud (-8 dBFS) inputs cleanly, verify backing track mixing & WAV recording integrity, and benchmark single-core real-time CPU load (< 5% CPU at 48 kHz).

---

## Phase 5: Android Oboe Audio Engine, Hardware Routing & Instrumental Decoder
- [ ] **5.1** `OboeAudioEngine.h/.cpp` & `jni_bridge.cpp`: Full-duplex Oboe stream manager (`SharingMode::Exclusive`, `PerformanceMode::LowLatency`), dynamic input/output device ID binding, `InputPreset` selection (`VoiceRecognition` vs. `Unprocessed`), stream disconnect auto-recovery, and JNI bridge to Kotlin.
- [ ] **5.2** `AudioRoutingMonitor.kt`: Real-time `AudioManager` + `AudioDeviceCallback` hardware monitor detecting built-in phone mic (preferring bottom primary capsule), external USB microphones / audio interfaces, and wired / USB-C / Bluetooth headphones. Enforces mandatory headphone gate when singing on the built-in phone mic.
- [ ] **5.3** `InstrumentalDecoder.kt`: Android `MediaExtractor` + `MediaCodec` universal audio decoder supporting MP3, WAV, M4A/AAC, FLAC, and OGG files via Storage Access Framework (`GetContent`), with high-quality stereo resampling to engine sample rate, waveform peak summary extraction, and automatic song Key & Scale detection upon load.
- [ ] **5.4** `TakeRepository.kt`: Manages recorded `.wav` vocal+instrumental studio takes in app storage, playback preview, rename/delete, and instant Android Share Sheet export via `FileProvider`.

---

## Phase 6: Chune Android UI/UX (Jetpack Compose — Black, Green & Yellow Theme)
- [ ] **6.1** Theme & Design System (`Color.kt`, `Type.kt`, `Theme.kt`): High-contrast Obsidian Black (`#070907`), Neon Green (`#00E676`), and Cyber Yellow (`#FFD600`) studio visual language. Everything in clean, intuitive English.
- [ ] **6.2** Instant Studio Main Screen (`ChuneStudioScreen.kt`):
  - Top Studio Status Bar: App brand **CHUNE**, live Mic source badge (`PHONE MIC • ADAPTED` or `USB MIC • RAW`), Headphone status indicator, Latency readout, and **Takes** button.
  - Acoustic Headphone Safety Gate Overlay (shown automatically if Phone Mic is selected without headphones; unlocks instantly upon plugging headphones in).
  - Central Live Pitch Visualizer & Circular Note Lock Meter: Displays detected note, target snapped note, real-time cents deviation needle, and scrolling pitch trace in Neon Green & Yellow.
  - Automatic / Manual Key & Scale Selector Bar (`AUTO KEY` toggle + `C..B` root & `Major / Minor / Chromatic` pills).
  - Horizontal Genre Preset Selector Cards (*Trap / Hard*, *Modern Pop*, *R&B / Melodic*, *Natural*, *Hyperpop*, *Studio Raw*) + intuitive *Tune Speed* & *Studio Reverb* macro sliders.
  - Instrumental Backing Track Deck: One-tap *Load Instrumental*, waveform seek bar, play/pause, auto-detected song key badge, and backing track volume slider.
  - Bottom Primary Transport Bar: Instant Live Monitor toggle + prominent **Record / Stop** studio capture button with live timer & input level halo.
- [ ] **6.3** Recorded Takes Bottom Sheet (`TakesSheet.kt`) & JVM Unit Tests (`app/src/test/`).

---

## Phase 7: End-to-End CI Runner Execution, APK Build & Issue Resolution
- [ ] **7.1** Run all local C++ DSP tests, sanitizers (`ASan`/`UBSan`), and Python spectral verification scripts in the sandbox.
- [ ] **7.2** Commit and push to `arena/dcea2b06-chune` and trigger the GitHub Actions Runner workflow (`android-ci.yml`).
- [ ] **7.3** Monitor GitHub Actions Runner logs systematically via `gh`, diagnose and resolve 100% of any compiler, NDK, Compose, Lint, or test issues until every job is green and the compiled `Chune-debug.apk` & `Chune-release-unsigned.apk` artifacts are verified.
