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
- [x] **2.3** Create native host CMake build & test harness (`CMakeLists.txt` / `scripts/run_dsp_tests.sh`) and reproducible Android SDK/NDK setup toolchain script (`scripts/setup_android_toolchain.sh`).
- [x] **2.4** Configure GitHub Actions CI/CD runner workflow (`.github/workflows/android-ci.yml`) to execute C++ DSP tests, Kotlin JVM unit tests, Android Lint, and assemble downloadable Debug & Release APKs.

---

## Phase 3: Real-Time C++17 Auto-Tune & Studio DSP Engine (`app/src/main/cpp/dsp/`)
- [x] **3.1** `DspMath.h` & `BiquadFilter.h`: Fast math utilities, MIDI/Hz/cent conversions, lock-free SPSC ring buffer (`SpscRingBuffer.h`), and zero-allocation 2nd-order Butterworth / Shelf / Peaking biquad filters.
- [x] **3.2** `UniversalMicConditioner.h/.cpp`: Automatic phone mic vs. USB mic conditioning (DC blocker, 85 Hz rumble HPF, phone MEMS high-shelf de-harshing filter, hysteresis noise gate, and adaptive vocal RMS auto-leveler).
- [x] **3.3** `YinPitchDetector.h/.cpp`: Low-latency decimated YIN fundamental frequency ($f_0$) detector (65 Hz – 1000 Hz) with CMNDF, octave-error guard, parabolic interpolation, and voiced/unvoiced confidence estimation.
- [x] **3.4** `ScaleQuantizer.h/.cpp` & `AutoKeyDetector.h/.cpp`: Musical root keys (12 keys) + scales (Chromatic, Major, Minor, Harmonic Minor, Pentatonic, Phrygian/Trap, Blues), 18-cent note-boundary hysteresis, retune speed trajectory smoother, humanize logic, and real-time chroma-based Krumhansl-Schmuckler automatic key & scale detector.
- [x] **3.5** `PitchCorrectorPsola.h/.cpp`: Real-time pitch-synchronous vocal resynthesizer with cross-correlation phase locking, formant-preserving grain windowing, subtle formant shift support (for Hyperpop preset), and automatic unvoiced consonant/sibilant crisp bypass crossfading.
- [x] **3.6** `VocalEffectsChain.h/.cpp`: Studio vocal compressor, presence/warmth EQ, stereo vocal doubler, lush stereo plate reverb, and brickwall soft-knee master limiter.
- [x] **3.7** `Presets.h`: Built-in studio genre presets (*Trap / Hard*, *Modern Pop*, *R&B / Melodic*, *Natural / Indie*, *Hyperpop*, *Studio Raw*) with instant lock-free switching.
- [x] **3.8** `BackingTrackPlayer.h/.cpp` & `WavRecorder.h/.cpp`: Sample-accurate lock-free stereo instrumental player (play/pause/seek/gain/loop) + background thread RIFF WAV recorder.
- [x] **3.9** `ChuneDspPipeline.h/.cpp`: Master real-time processor integrating mic conditioning, auto-key, pitch correction, FX, backing track mixing, metering, and recording with zero heap allocations on the audio thread.

---

## Phase 4: Native C++ DSP Unit Tests & Real-Time Audio Benchmarks (`tests/cpp/`)
- [x] **4.1** Test YIN pitch detector accuracy (< 2.5 cents error across 82 Hz – 784 Hz synthetic glottal vowels; unvoiced noise rejection).
- [x] **4.2** Test scale quantization, hysteresis stability, retune speed trajectories (0 ms instant snap vs. smooth natural glide), and Krumhansl-Schmuckler Auto-Key detection accuracy on harmonic progressions.
- [x] **4.3** Test end-to-end `ChuneDspPipeline`: verified off-pitch sung melody (+39.7 cents sharp) snaps within 3.38 cents of target A4 (440.0 Hz), verified phone mic universal leveler normalizes quiet (-32 dBFS) inputs cleanly, verified WAV recording integrity, and benchmarked single-core real-time CPU load (~9.6% of 1 CPU core at 48 kHz).

---

## Phase 5: Android Oboe Audio Engine, Hardware Routing & Instrumental Decoder
- [x] **5.1** `OboeAudioEngine.h/.cpp` & `jni_bridge.cpp`: Full-duplex Oboe stream manager (`SharingMode::Exclusive`, `PerformanceMode::LowLatency`), dynamic input/output device ID binding, `InputPreset` selection (`VoiceRecognition` vs. `Unprocessed`), stream disconnect auto-recovery, and JNI bridge to Kotlin.
- [x] **5.2** `AudioRoutingMonitor.kt`: Real-time `AudioManager` + `AudioDeviceCallback` hardware monitor detecting built-in phone mic (preferring bottom primary capsule), external USB microphones / audio interfaces, and wired / USB-C / Bluetooth headphones. Enforces mandatory headphone gate when singing on the built-in phone mic.
- [x] **5.3** `InstrumentalDecoder.kt`: Android `MediaExtractor` + `MediaCodec` universal audio decoder supporting MP3, WAV, M4A/AAC, FLAC, and OGG files via Storage Access Framework (`GetContent`), with stereo conversion, waveform peak summary extraction, and automatic song Key & Scale detection upon load.
- [x] **5.4** `TakeRepository.kt`: Manages recorded `.wav` vocal+instrumental studio takes in app storage, playback preview, delete, and instant Android Share Sheet export via `FileProvider`.

---

## Phase 6: Chune Android UI/UX (Jetpack Compose — Black, Green & Yellow Theme)
- [x] **6.1** Theme & Design System (`Color.kt`, `Type.kt`, `Theme.kt`): High-contrast Obsidian Black (`#070907`), Neon Green (`#00E676`), and Cyber Yellow (`#FFD600`) studio visual language in English.
- [x] **6.2** Instant Studio Main Screen (`ChuneStudioScreen.kt`):
  - Top Studio Status Bar: App brand **CHUNE**, live Mic source badge (`PHONE MIC • UNIVERSAL ADAPT` or `USB MIC • STUDIO RAW`), Headphone status indicator, Latency readout, and **Takes** button.
  - Acoustic Headphone Safety Gate Card (shown automatically if Phone Mic is selected without headphones; unlocks instantly upon plugging headphones in).
  - Central Live Pitch Visualizer & Circular Note Lock Meter: Displays detected note, target snapped note, real-time cents deviation arc, and scrolling pitch trace in Neon Green & Yellow.
  - Automatic / Manual Key & Scale Selector Bar (`AUTO-KEY ON` toggle + `C..B` root & `Scale` selector).
  - Horizontal Genre Preset Selector Cards (*Trap / Hard*, *Modern Pop*, *R&B / Melodic*, *Natural / Indie*, *Hyperpop*, *Studio Raw*) + intuitive *Retune* & *Space FX* macro sliders.
  - Instrumental Backing Track Deck: One-tap *Load Instrumental Song*, waveform seek bar, play/pause, auto-detected song key badge, and beat volume slider.
  - Bottom Primary Transport Bar: Instant Live Monitor toggle + prominent **Record / Stop** studio capture button with live timer.
- [x] **6.3** Recorded Takes Bottom Sheet (`TakesBottomSheet.kt`) & JVM Unit Tests (`app/src/test/java/com/chune/app/StudioModelsTest.kt`).

---

## Phase 7: End-to-End CI Runner Execution, APK Build & Issue Resolution
- [x] **7.1** Run all local C++ DSP tests and sanitizers (`ASan`/`UBSan`) in the sandbox (`./scripts/run_dsp_tests.sh` passing 100%).
- [x] **7.2** Commit and push to `arena/dcea2b06-chune` and trigger the GitHub Actions Runner workflow (`android-ci.yml`).
- [x] **7.3** Verify 100% green CI execution across C++17 ASan/UBSan tests, Kotlin JVM unit tests, Android Lint, native NDK `arm64-v8a`/`x86_64` `libchune_audio.so` packaging, and downloadable `Chune-debug-apk` & `Chune-release-apk` artifacts.

---

## Phase 8: Chune v4.0 – v4.5 Pro Studio Evolution & Toolchain Reproducibility
- [x] **8.1** **v4.0 – v4.3.1 Dual-View Studio (`NORMAL | PRO`), Pitch Surgery & DAW Export:** Antares-style `Flex-Tune`, Slate-style `Note Stabilizer`, Waves-style `Note Transition Glide`, 4-Mode Stereo Harmonizer (`+3rd/-4th`, `+3rd/+5th`, `+5th/-4th`, `+Oct/-Oct`), 12 Genre Scales (incl. *Dorian*, *Mixolydian*, *Melodic Minor*, *Hijaz / Phrygian Dominant*), Beat Key-Capo (`-6..+6 st`), Headphone-Exclusive BPM Metronome Click & Root Reference Tone Pad, `LOAD CHAIN`, and Standard Vocal-to-MIDI (`.mid`) + 24-bit DAW Stem ZIP export.
- [x] **8.2** **v4.4.0 In-Repo Toolchain & Concurrency Hardening:** Tracked `toolchain.versions`, `Makefile`, `.devcontainer/devcontainer.json`, self-bootstrapping `scripts/setup_android_toolchain.sh` (Temurin JDK 17 + SDK 35 + NDK 27.2.12479018 + CMake 3.22.1), `scripts/verify_apk_alignment.py` (16-KB ELF `PT_LOAD` + `ZIP_STORED` verification), and 3-stage `scripts/run_dsp_tests.sh` (ASan+UBSan, ThreadSanitizer concurrency Suite 28, `-O3` Release benchmark).
- [x] **8.3** **v4.5.0 Plosive Pop-Filter, Sidechain Beat Pocket, Delay Subdivisions & Live Vocal Coach:** Phase-immune Dynamic Plosive Pop-Filter (`< 130 Hz` transient `"P/B"` burst suppressor vs. `> 280 Hz` harmonic body detector), 5-Mode Tempo-Synced Ping-Pong Delay Subdivisions (`AUTO`, `1/8`, `1/8D`, `1/4`, `1/4T`), Sidechain Vocal Pocket Beat Ducking (`0..100%` up to `-4.5 dB` live & offline render), and Pro Live Vocal Coach Intonation & Sung Range bar (`IN-KEY %` + `RANGE` + 1-tap `RESET`).

## Phase 9: Chune v4.6.0 Studio Tone & Modal Intelligence
- [x] **9.1** Asymmetric Class-A Tube Drive with parallel vocal-air exciter and DC blocking; live optical-compressor gain-reduction readout.
- [x] **9.2** Modal Auto-Key refinement for Trap Phrygian, Dorian, Mixolydian, and Phrygian Dominant; preserve diatonic Major/Natural Minor detection.
- [x] **9.3** Singing-safe breath control, exposed in the Pro mic/dynamics rack and saved/restored with studio/take chains.
- [x] **9.4** C++/Kotlin regression coverage, Android lint/build verification, APK alignment checks, green CI, and v4.6.0 (`versionCode=21`) merged via PR #21.

## Phase 10: Chune v4.7.0 Spatial Width & Mono Compatibility
- [x] **10.1** Real-time Mid/Side width control with mono-safe center and bounded side expansion.
- [x] **10.2** Persist and restore width across Pro settings, custom presets, take sidecars, overdub, and offline exports.
- [x] **10.3** Pro `SPATIAL & FX` control plus regression tests for mono collapse, width expansion, render parity, and realtime CPU.
- [x] **10.4** Bump to v4.7.0 (`versionCode=22`), document, pass C++ sanitizer/benchmark and Android CI, and merge via PR #22.

## Phase 11: Chune v4.8.0 Phrase-Safe Gate Release
- [x] **11.1** Add a 65 ms hysteresis-gate hold below close threshold to preserve quiet phrase endings and reduce chatter.
- [x] **11.2** Extend smooth release to 120 ms; regressions cover held phrase tails and gradual floor closure, with ASan/UBSan and TSan passing.
- [x] **11.3** Bump to v4.8.0 (`versionCode=23`), document, pass C++ and Android CI, and merge via PR #23.

## Phase 12: Signal-Integrity Regression Audit
- [x] **12.1** Verify the Bark denoiser attenuates stationary room hiss while retaining a sustained upper-register voiced tone after noise-floor learning.
- [x] **12.2** Verify the phrase-safe gate both holds quiet phrase endings and returns smoothly to its configured floor.
- [x] **12.3** Cover denoiser bypass/re-enable state clearing, prevent stale overlap-add replay, and pass ASan/UBSan, TSan, release benchmark, and Android CI via PRs #24 and #25.

## Phase 13: Chune v4.8.1 Denoiser Toggle Safety
- [x] **13.1** Reset partial STFT and overlap-add state on enable/disable transitions so toggling cannot emit stale buffered audio.
- [x] **13.2** Bump to v4.8.1 (`versionCode=24`), document, pass signal-integrity regressions and green C++/Android CI; merge via PR #25.

## Phase 14: Microphone Profile Compatibility Matrix
- [x] **14.1** Exercise built-in phone, USB, and wired-headset conditioning at 16, 44.1, and 48 kHz with hot/DC-offset signals and irregular callback chunks.
- [x] **14.2** Verify finite, bounded output; ASan/UBSan, TSan, release benchmark, and Android CI passed in PR #26.

## Phase 15: Chune v4.9.0 Adjustable Bark Denoiser
- [x] **15.1** Add a Pro `DENOISE` slider scaled against the selected microphone profile's default suppression.
- [x] **15.2** Persist the user strength scale and pass the corresponding actual suppression amount to every offline render.
- [x] **15.3** Verify offline suppression changes rendered room-noise level, bump to v4.9.0 (`versionCode=25`), pass C++/Android CI, and merge via PR #27.

## Phase 16: Chune v4.10.0 Adjustable De-Esser Crossover
- [x] **16.1** Expose a persistent 3–9 kHz Pro sibilance crossover control while preserving the existing strength control and mic-profile behavior.
- [x] **16.2** Add regression coverage proving lower crossover catches lower sibilance frequencies more strongly; verify 16/44.1/48 kHz operation.
- [x] **16.3** Bump to v4.10.0 (`versionCode=26`), pass sanitizer/benchmark and Android CI, then merge via PR #28.

## Phase 17: Artifact-Free Live De-Esser Adjustment
- [x] **17.1** Crossfade the de-esser crossover filter over 10 ms when its Pro control changes, retaining filter state and avoiding abrupt coefficient updates.
- [x] **17.2** Add a live-edit regression; ASan/UBSan, TSan, release benchmark, and diff checks pass locally.
- [x] **17.3** Complete Android CI and merge the DSP polish update via PR #29.

## Phase 18: Smooth De-Esser Gain Recovery
- [x] **18.1** Replace fixed per-sample gain smoothing with sample-rate-aware attack and release envelopes to reduce abrupt gain modulation and preserve natural sibilant tails.
- [x] **18.2** Add regression coverage for sustained reduction and smooth return to unity after a pause.
- [x] **18.3** Pass sanitizer/benchmark and Android CI; merge via PR #30.

## Phase 19: Cross-Sample-Rate De-Esser Timing Verification
- [x] **19.1** Compare steady-state reduction and 20 ms recovery across 16, 44.1, and 48 kHz.
- [x] **19.2** Pass sanitizer/benchmark and Android CI; merge via PR #31.

## Phase 20: Sample-Rate-Invariant Bark Denoiser Envelopes
- [x] **20.1** Derive Bark gain attack/release coefficients from millisecond time constants and STFT frame rate while preserving existing 48 kHz behavior.
- [x] **20.2** Verify stationary-noise attenuation and sustained-vocal retention at 16, 44.1, and 48 kHz.
- [x] **20.3** Pass sanitizer/benchmark and Android CI; merge via PR #32.

## Phase 21: Sample-Rate-Invariant Bark Noise-Floor Tracking
- [x] **21.1** Convert ambient noise-floor attack, downward tracking, and singing-time minimum tracking to frame-rate-aware time constants.
- [x] **21.2** Scale the ambient adaptation transition from conservative to faster tracking by elapsed time rather than a fixed frame count.
- [x] **21.3** Pass sanitizer/benchmark and Android CI; merge via PR #33.

## Phase 22: Bark Denoiser Voicing Hangover
- [x] **22.1** Protect the noise estimate and singing-band gain boost through a 45 ms frame-rate-aware hangover after voiced detection falls, avoiding quick detector dropouts at note tails.
- [x] **22.2** Add a regression comparing intermittent voicing dropouts against a continuously voiced reference signal.
- [x] **22.3** Pass sanitizer/benchmark and Android CI; merge via PRs #34 and #35.

## Phase 23: Ambient Noise-Rise Adaptation Regression
- [x] **23.1** Verify the Bark denoiser relearns a persistent increase in ambient noise after initial room-floor calibration.
- [x] **23.2** Pass sanitizer/benchmark and Android CI; merge via PR #36.

## Phase 24: Denoiser Suppression-Bypass Buffer Safety
- [x] **24.1** Prevent stale overlap-add replay across suppression bypass transitions; initial reset-on-transition implementation merged via PR #37.
- [x] **24.2** Add zero-suppression transition regression coverage.
- [x] **24.3** Pass sanitizer/benchmark and Android CI; merge via PR #37.
- [ ] **Follow-up:** PR #39 replaces reset-based bypass with fixed-latency unity-gain processing to avoid a latency jump and short dropout.

## Phase 25: Bark Denoiser Callback-Partition Invariance
- [x] **25.1** Compare contiguous processing with irregular sub-hop callback blocks, including one-sample and partial-hop boundaries.
- [x] **25.2** Pass sanitizer/benchmark and Android CI; merge via PR #38.

## Phase 26: Fixed-Latency Zero-Suppression Mode
- [x] **26.1** Keep STFT processing active at zero suppression so changing the strength does not bypass the denoiser's fixed processing latency.
- [x] **26.2** Verify unity-gain reconstruction with latency alignment at zero suppression.
- [x] **26.3** Pass sanitizer/benchmark and Android CI; merge via PR #39.

## Phase 27: On-the-Go Two-Track Vocal Editor
- [x] **27.1** Audit existing take, dry-stem, instrumental, offline DSP, and export paths; document architecture and staged implementation in `docs/RESEARCH_ON_THE_GO_VOCAL_EDITOR.md` (PR #40).
- [x] **27.2** Implement a first editor slice: frame-addressed non-destructive clips, source-rate and beat-offset mapping, split/trim/delete/nudge, undo/redo, versioned project persistence, saved instrumental source copy, waveform overview, and two-track NORMAL/PRO screen entry from eligible takes.
- [ ] **27.3** Add shared sample-synchronous preview transport, project-level effect state/render parity, remaining contextual NORMAL-only guidance, ripple/fade editing, and high-quality project export.
  - [x] First preview slice: edited vocal clips render to a disposable PCM16 WAV and use the shared backing transport; playback, seek, and playhead follow the timeline.
  - [x] First fade slice: per-clip linear fade-in/out settings persist with projects and are applied during preview rendering.
  - [x] Add a stereo PCM24 WAV render core for edited vocal clips, separate from the realtime PCM16 preview artifact.
  - [x] Expose a stereo PCM24 clip-mixdown export that combines non-destructive vocal and instrumental clips, including fades/gain; share through Android FileProvider.
  - [ ] Print selected project DSP effects into the offline mix and align rendered FX with realtime preview.
  - [ ] Validate preview/export behavior on devices and reach final export parity.

## Phase 28: Chune Logo Rollout
- [x] **28.1** Integrate the supplied un-redrawn logo into the studio header, adaptive launcher icons, and project README.
- [x] **28.2** Produce a compact WebP asset and adaptive-safe padded variant; retain a monochrome notification glyph for Android status-bar requirements.
- [x] **28.3** Document shared asset usage and verify JVM tests, lint, debug/release APK builds, and native APK checks in CI.
- [x] **28.4** Retheme Compose surfaces, accents, typography colors, system bars, pitch-meter traces, and branded visualizer rendering to the logo's midnight-navy / magenta / silver-lilac palette.

## Phase 29: Prism Pulse Motion & Visual FX
- [x] **29.1** Research and document a restrained, accessible motion system and staged visual-FX direction in `docs/MOTION_AND_VISUAL_FX.md`.
- [x] **29.2** Add a spring-tracked, layered playhead halo, active-clip highlight, play/stop fade-through, and restrained edit-button press feedback to the vocal editor.
- [x] **29.3** Extend the motion tokens to NORMAL/PRO view-mode transitions and effect-macro value feedback; platform profiling and reduced-motion device validation remain follow-ups.
- [x] **29.4** Visualize persisted clip fade envelopes in the timeline; do not add reactive FX without effect-specific telemetry.
- [ ] **29.5** Profile on low-end devices and verify reduced-motion/accessibility behavior; add telemetry-driven FX only when tied to actual DSP state.
