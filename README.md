# Chune — Real-Time Vocal Auto-Tune Studio for Android

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/chune_brand_logo.webp" alt="Chune app logo" width="220" />
</p>

**Chune** is a native, ultra-low-latency real-time vocal pitch-correction ("Auto-Tune") studio application for Android, built with **Kotlin 2.1**, **Jetpack Compose (Material 3)**, **C++17 (Android NDK)**, and **Google Oboe v1.11.2 (AAudio)**.

Designed with a logo-matched **Midnight Navy (`#050817`), glossy Magenta (`#F13A91`), and Silver-Lilac Chrome (`#C7C9E2`)** studio interface in English, Chune delivers an effortless, zero-friction workflow: **open the app and immediately sing & record in real time**.

---

## Key Features (Chune v4.10 — Adjustable De-Esser Crossover)

### 0. Clean Dual-View Split: **`NORMAL`** (Layperson) vs. **`PRO`** (Vocal Producer & Audio Engineer)
- **`NORMAL` View (Default — Zero-Jargon 1-Tap Flow):** Built specifically for singers, creators, and laypeople who want studio-grade vocals in 3 seconds without confusing audio engineering numbers (`ms`, `Hz`, `dB`, `cents`). Features a simplified **"IN TUNE • LOCKED"** Pitch Ring, automatic **Smart Auto-Key**, plain-language **10-Style Carousel**, **3 coordinated perceptual macro sliders** (`TUNE EFFECT`: *Natural → Modern → Robotic*; `ECHO & SPACE`: lush Reverb + ducked Echo; `VOICE LEVEL`: `0..150%`), and streamlined 1-tap Video/Audio sharing.
- **`PRO` View (Full Studio Console, Offline Render Parity & DAW Export):** Instant 1-tap toggle in the top header (`NORMAL | PRO`, persisted via `DataStore` alongside all Pro console parameters, Custom User Presets, and per-take `.meta.json` sidecars!) unlocking **12-Note Custom Scale Surgery** across **12 Genre Scales** (*including Dorian, Mixolydian, Melodic Minor, and Hijaz / Phrygian Dominant*), **Live Vocal Coach Intonation & Range Bar (`IN-KEY %` + `RANGE` + 1-Tap `RESET`)**, **1-Tap Root Reference Tone Pad (`TONE C4..B4`)**, **Live BPM Metronome Click (`CLICK`, Headphone Monitor Only)**, **Beat Key-Capo Sync (`-6..+6 st` synced with Auto-Tune Root Key)**, **Sidechain Beat Pocket Ducking (`VOCAL POCKET`, up to `-4.5 dB` automatic beat carve when singing live & in offline mixes)**, **1-Tap Take Chain Recall (`LOAD CHAIN`)**, **3-Trace Transposed Pitch Contour Ribbon** (*Quantized Staircase + Smoothed Output Trajectory + Transposed Sung Pitch*), **Hardware Input/Trim/Chirp Sync Strip**, and a **3-Tab Precision DSP Rack**:
  1. **`PITCH SURGERY`:** `RETUNE` (`0–120 ms`), Antares-style `FLEX-TUNE` (`0–100%` expressive bend window), `HUMANIZE` (`0–100%`), Slate-style `STABILIZE` (`0–120 ms` anti-flutter note hold), Waves-style `GLIDE` (`0–200 ms` inter-note portamento transition speed), `VIBRATO` (`0–35 ct`), 14-pole LPC `THROAT` formant (`-4..+4 st`), and `TRANSPOSE` (`-12..+12 st`) — honored 1:1 across live singing, offline Post-Take Re-Tuning, 24-bit DAW Stems, Overdubs, and Vocal-to-MIDI!
  2. **`SPATIAL & FX`:** Dedicated wet/send faders for `REVERB`, `HARMONY` with **4 Selectable Stereo Voicing Modes** (`+3rd/-4th`, `+3rd/+5th`, `+5th/-4th`, `+Oct/-Oct`), `-12 st SUB-OCTAVE`, `STEREO DOUBLER`, a phase-safe Mid/Side `STEREO WIDTH` control (`0% MONO SAFE` → `100% NEUTRAL` → `150% WIDE`), `BPM PING-PONG DELAY` with **5 Selectable Tempo Subdivisions** (`AUTO`, `1/8`, `1/8D`, `1/4`, `1/4T`), asymmetric `TUBE DRIVE` with parallel Air Exciter, and `VOCAL VOL`.
  3. **`MIC & DYNAMICS`:** 24-Band Bark AI Denoiser with an adjustable `0–100%` suppression slider (scaled from the active mic profile's transparent default), Split-Band `DE-ESSER` with adjustable `3–9 kHz` sibilance crossover and live `-X.X dB` gain-reduction telemetry, **Dynamic Plosive `POP FILTER`** (`< 130 Hz` transient *"P/B"* air-blast clamp with live `-X.X dB` telemetry), singing-safe `BREATH TAMER`, live `OPTICAL COMP` reduction, and Hysteresis `NOISE GATE` (`-65..-28 dB`) with a phrase-safe 65 ms hold and smooth 120 ms release. Bark denoiser toggles clear partial STFT/overlap-add state to prevent stale audio replay.
  - Plus **Vocal-to-MIDI (`.mid`) Export** (Standard MIDI File Format 0, `480 PPQ`, BPM tempo meta-event) alongside **24-bit DAW Vocal Stems**, **DAW `.zip` Stem Bundles**, **Non-Destructive Post-Take Re-Tuning**, **Dry/Wet A/B Audition**, and **Sample-Accurate Ad-Lib Overdubbing**.

### 1. Instant Zero-Friction & Non-Destructive Studio Flow
- **Open & Sing Immediately:** Launches directly onto the live studio screen with automatic real-time monitoring (**`LIVE` Ear-Monitor** vs. **`DIRECT` Hardware Interface Monitor** mode that mutes software vocal ear-loop comb-filtering while keeping Beat + Pitch + Recording 100% live!), optional **4-Beat BPM Studio Count-In (`4B`)**, interactive **Tap-Tempo / Manual BPM Sync (`65–190 BPM`)**, **Concert Pitch Reference (`A4 = 432 / 440 / 444 Hz`)**, live **Throat / Formant (`-4.0..+4.0 st`)** sculpting and **Lead Vocal Mix (`0..150%`)** fader (with tap-to-reset labels across all 5 macro sliders), persistent Jetpack `DataStore` settings (including **Vocal Mix**, **Mic Preamp Trim**, user-saved **Custom Presets**, and per-device **Acoustic Chirp Latency Calibration**), a 1-tap collapsible **Lyrics Pad**, and an Android 14/15 `microphone|mediaPlayback` Foreground Service for uninterrupted recording.
- **Optional Instrumental Backing Track (Auto-Key + Auto-BPM + A–B Section Loop):** Load any **MP3, WAV (16/24/32-bit PCM & 32-bit IEEE Float), M4A/AAC, FLAC (16/24/32-bit), or OGG** instrumental song from your phone via a single-buffer zero-OOM decoder. Chune decodes it into RAM for zero-jitter playback, renders an interactive seekable waveform with 1-tap **Beat Loop** & **A–B Hook/Verse Section Loop**, **automatically detects both the song's musical Key/Scale and BPM**, and synchronizes tempo-locked delay & recording.
- **Real-Time Beat-Sync Recording + Non-Destructive Post-Take Re-Tuning, Dry/Wet A/B Audition & Cloning:** Every take captures both a **real-time round-trip-latency-compensated stereo master `.wav`** (via a lock-free `BeatSyncDelayLine` so live headphones stay `<12 ms` instant while recorded vocals land dead-on the beat!) and a sample-accurate conditioned `.dry.wav` vocal stem alongside pure-Kotlin `.meta.json` harmonic & macro metadata (`rootKey`, `scale`, `customNoteMask`, `customPresetLabel`, `retune/reverb/harmony/formant`, `offlineCleanDenoise`). Audition the raw **`PLAY DRY`** stem vs. Tuned Master in 1 tap, clone takes (`CLONE A/B`) for side-by-side vocal comparisons, toggle **`MIX: + BEAT` vs. `MIX: VOCAL ONLY`** (Acapella) and **`NR CLEAN`** offline 24-Bark denoising directly in the Post Re-Tune strip, re-render with either the take's original key or the current Studio Key/Scale, apply your **Live Studio Sliders (`⚡ LIVE STUDIO SLIDERS`)**, switch between any of the **10 built-in presets** *or* saved **Custom User Presets** offline, layer **Sample-Accurate Beat-Synced Vocal-Only Ad-Lib Overdubs**, or export zero-shift **24-bit DAW Vocal Stems**, **DAW Stem Bundles (`.zip`)**, **16-bit WAV**, **256 kbps AAC (`.m4a`)**, or a **Branded 720×1280 Neon Visualizer Video (`.mp4`)**!

### 2. Universal Microphone Adaptation, USB Mic & Chirp Sync Calibration
- **Automatic Hardware Routing & Interruption Guard (`AudioRoutingMonitor`):** Plug-and-play support for **External USB Microphones & USB Audio Interfaces** (`TYPE_USB_DEVICE`, `TYPE_USB_HEADSET`, `InputPreset::Unprocessed`) as well as **Wired Headset Mics** and the **Built-in Phone Microphone** (automatically preferring the primary bottom capsule), plus a manual `-12..+18 dB` **Mic Preamp Trim**, instant `ACTION_AUDIO_BECOMING_NOISY` headphone-unplug speaker protection, and Android `AudioFocusRequest` phone-call pause/resume handling.
- **Matched-Filter Acoustic Chirp Calibrator (`LatencyCalibrator`):** Combines live Oboe input+output stream latency diagnostics with an optional 1-tap `1.15 s` logarithmic sine-sweep (`800 Hz → 4.2 kHz`) loopback calibrator (supporting both Input 1 & Input 2 on multi-channel USB audio interfaces + verified SNR confidence persistence) using normalized matched-filter correlation + 3-point parabolic sub-sample peak interpolation to measure true physical DAC → Headphones → Mic → ADC round-trip delay within `< 0.05 ms`.
- **Universal Phone Mic Conditioner v2 (`UniversalMicConditioner` + `BarkSpectralDenoiser`):** Normalizes raw microphone differences across Android OEMs automatically using a DC blocker, 85 Hz plosive/rumble Butterworth HPF, **Split-Band Dynamic Vocal De-Esser** (`> 4.8 kHz`, clamping harsh MEMS *"S/Sh"* spikes while keeping open vowels airy), **24-Bark Singing-Safe Spectral Denoiser**, hysteresis noise gate, and adaptive vocal RMS auto-leveler (`-18 dBFS` studio target).
- **Mandatory Acoustic Feedback Guard:** When singing into the **Built-in Phone Microphone**, Chune requires **Headphones** to prevent speaker-to-microphone feedback loops. A clear status card guides the user and unlocks live monitoring **automatically in <100 ms** the moment headphones are plugged in.

### 3. Real-Time C++17 Auto-Tune DSP Engine v4.0 (`libchune_audio.so`)
- **Sub-12 ms Low-Latency Oboe + ADPF Pipeline:** Exclusive-mode AAudio full-duplex callback with Android Dynamic Performance Framework (`setPerformanceHintEnabled(true)`), `oboe::LatencyTuner`, zero heap allocations (`~3.24%` single-core CPU @ 48 kHz!), and 16 KB ELF page alignment (Android 15/16 ready).
- **FFT-Accelerated Probabilistic `pYIN` Pitch Tracker + Dual-Trace Pitch Staircase Visualizer + Vocal-to-MIDI Extractor:** Radix-2 Wiener-Khinchin cross-correlation (`FastFft` + ARM NEON) with multi-candidate Beta-prior valley scoring, rendered live as a dual-trace **Magenta Snapped Target Staircase + Silver-Lilac Sung Pitch Curve** — plus offline `extractVocalMidiNotes` melody transcription to Standard `.mid` files.
- **Smart Auto-Key, Flex-Tune, Note Stabilizer, Transpose, Concert Pitch (`432/440/444 Hz`), Tap-BPM & Custom 12-Note Bypass:** Real-time Krumhansl-Schmuckler chroma key detection + 12 root keys (`C`–`B`), 8 scales (*Chromatic, Major, Minor, Harmonic Minor, Major/Minor Pentatonic, Blues, Dark Trap Phrygian*), Antares-style `Flex-Tune` expressive window, Slate-style `Note Stabilizer` anti-flutter hold (`0–120 ms`), `-12..+12 st` pitch `Transpose`, selectable `432 / 440 / 444 Hz` concert pitch tuning, **persistent long-press per-semitone Note Bypass** (`uint16_t` 12-bit pitch-class mask), 18-cent hysteresis, and delayed-onset `5.6 Hz` sustained vibrato.
- **GCI Epoch TD-PSOLA + 14-Pole LPC Throat/Formant Sculpting:** Glottal Closure Instant phase-locked overlap-add paired with 14-pole Levinson-Durbin Linear Predictive Coding vocal-tract envelope synthesis (`-4.0..+4.0 st` live Throat slider + saved per Custom Preset & Take) — keeping harmonies, deep Trap throat shifts, and Hyperpop vocal lifts clean and natural.

### 4. Built-In Genre Main Presets (10 Studio Presets + Custom User Presets)
1. **Trap / Hard** — `0 ms` instant robotic pitch snap, crisp 6.5 kHz air, tight compression, dark plate reverb (*Hip-Hop, Trap, Drill, Rage*).
2. **Modern Pop** — `16 ms` tight radio gloss, stereo vocal doubler, upfront optical leveling (*Pop, Dance, EDM, K-Pop*).
3. **R&B / Melodic** — `28 ms` silky glide preserving vocal runs & vibrato with lush hall space (*R&B, Soul, Afrobeats*).
4. **Choir Harmony** — `12 ms` snap + **Scale-Locked Diatonic `+3rd` & `-4th` Vocal Harmony Stack** with LPC formant preservation.
5. **Ad-Lib Echo** — `4 ms` crisp snap + **Vocal-Ducked BPM-Synced Stereo Ping-Pong Delay** (*Melodic Rap, Ad-Libs*).
6. **Dark Octave** — `2 ms` hard snap + **`-12 st` Deep Sub-Octave Vocal Layer & `-2.6 st` Dark Throat Formant** (*Dark Trap, Drill*).
7. **Lo-Fi Phone** — `8 ms` snap + **`380 Hz–3.3 kHz` Vintage Telephone Bandpass & Warm Tube Grit** (*Intros, Bridges, Lo-Fi*).
8. **Natural / Indie** — `65 ms` invisible pitch assistance with intimate acoustic room (*Singer-Songwriter, Rock, Ballads*).
9. **Hyperpop** — `0 ms` hard cyber snap + `+1.8 st` bright LPC formant lift + wide stereo chorus (*Hyperpop, Digicore, Electro*).
10. **Studio Raw** — `38 ms` clean dry vocal polish with `0%` wet space FX (*Clean Tracking, Vocals Only*).

---

## Repository Structure

```text
Chune/
├── .devcontainer/devcontainer.json    # Reproducible Codespaces / VS Code Dev Container (JDK 17 + NDK 27.2 + CMake)
├── .github/workflows/android-ci.yml   # GitHub Actions CI: ASan/UBSan + TSan + Lint + JVM Tests + 16KB ELF APKs
├── Makefile                           # Unified CLI shortcuts (make test-dsp, test-tsan, setup-toolchain, apk)
├── toolchain.versions                 # Pinned single-source-of-truth manifest (SDK 35, NDK 27.2, Gradle 8.11.1, Oboe 1.11.2)
├── gradlew / gradlew.bat / gradle/    # In-repo Gradle 8.11.1 wrapper + centralized libs.versions.toml catalog
├── docs/
│   ├── RESEARCH_AND_ARCHITECTURE.md            # Deep-dive Android audio & DSP engineering specification (v1.0)
│   ├── IMPROVEMENT_ROADMAP_V2.md               # Systematic research & detailed engineering roadmap for Chune v2.0
│   ├── RESEARCH_BEST_AUTOTUNE_DUAL_VIEW_V4_0.md # Benchmark & systematic NORMAL | PRO Dual-View architecture (v4.0)
│   └── SYSTEM_AND_BETA_TEST_REPORT_V4_3.md     # Full German System, User-Persona & Beta Chaos Test Report
├── ROADMAP.md                         # Project roadmap & completed milestone tracker
├── scripts/
│   ├── run_dsp_tests.sh               # CMake/Ninja OR direct g++/clang++ fallback runner (ASan/UBSan + TSan + -O3 Bench)
│   ├── setup_android_toolchain.sh     # Self-contained Temurin JDK 17 + Android SDK 35 + NDK 27.2 + CMake 3.22 bootstrapper
│   └── verify_apk_alignment.py        # Verifies arm64-v8a/x86_64 JNI packaging, ZIP_STORED mmap & 16-KB PT_LOAD ELF alignment
├── third_party/oboe/                  # Vendored Google Oboe v1.11.2 low-latency C++ audio library (in-tree)
├── tests/cpp/test_chune_dsp.cpp       # 29 deterministic C++17 DSP, User-Journey, Chaos-Fuzz & TSan Concurrency suites
└── app/
    ├── build.gradle.kts               # Android app module (API 29–35, Compose, NDK CMake, v4.10.0)
    └── src/
        ├── main/cpp/                  # OboeAudioEngine, JNI bridge, and portable C++17 DSP core (dsp/)
        ├── main/java/com/chune/app/   # Kotlin Compose UI, ViewModel, AudioRoutingMonitor, InstrumentalDecoder
        └── test/java/com/chune/app/   # Kotlin JVM unit tests
```

---

## Building & Testing

### Run Native C++17 Auto-Tune DSP Tests & Benchmark (Linux / macOS)
```bash
./scripts/run_dsp_tests.sh
```

### Build Android APK Locally
```bash
# Bootstrap Android SDK 35 + NDK 27.2.12479018 if not already installed:
./scripts/setup_android_toolchain.sh

# Run JVM tests, Android Lint, and build Debug + Release APKs:
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

### Download Prebuilt APK from GitHub Actions
Every push runs `.github/workflows/android-ci.yml` on the GitHub Runner and publishes `Chune-debug-apk` and `Chune-release-apk` directly in the workflow run **Artifacts**.
