# Chune — Real-Time Vocal Auto-Tune Studio for Android

**Chune** is a native, ultra-low-latency real-time vocal pitch-correction ("Auto-Tune") studio application for Android, built with **Kotlin 2.1**, **Jetpack Compose (Material 3)**, **C++17 (Android NDK)**, and **Google Oboe v1.11.2 (AAudio)**.

Designed with a sleek **Obsidian Black (`#070907`), Neon Green (`#00E676`), and Cyber Yellow (`#FFD600`)** studio interface in English, Chune delivers an effortless, zero-friction workflow: **open the app and immediately sing & record in real time**.

---

## Key Features

### 1. Instant Zero-Friction User Flow
- **Open & Sing Immediately:** Launches directly onto the live studio screen with automatic real-time monitoring and one-tap recording.
- **Optional Instrumental Backing Track:** Load any **MP3, WAV, M4A/AAC, FLAC, or OGG** instrumental song from your phone. Chune decodes it into RAM for zero-jitter playback, renders an interactive seekable waveform, **automatically detects the song's musical Key & Scale**, and synchronizes playback when recording.
- **1-Tap WAV Studio Takes:** Captures crystal-clear 16-bit stereo WAV takes (tuned vocals + instrumental mix) via a lock-free SPSC ring buffer, ready to preview or share/export via Android's native Share Sheet.

### 2. Universal Microphone Adaptation & USB Mic Support
- **Automatic Hardware Routing (`AudioRoutingMonitor`):** Plug-and-play support for **External USB Microphones & USB Audio Interfaces** (`TYPE_USB_DEVICE`, `TYPE_USB_HEADSET`, `InputPreset::Unprocessed`) as well as **Wired Headset Mics** and the **Built-in Phone Microphone** (automatically preferring the primary bottom capsule).
- **Universal Phone Mic Conditioner (`UniversalMicConditioner`):** Normalizes raw microphone differences across Android OEMs automatically using a DC blocker, 85 Hz plosive/rumble Butterworth HPF, phone MEMS harsh-sibilance shelf tamer, hysteresis noise gate, and adaptive vocal RMS auto-leveler (`-18 dBFS` studio target).
- **Mandatory Acoustic Feedback Guard:** When singing into the **Built-in Phone Microphone**, Chune requires **Headphones** to prevent speaker-to-microphone feedback loops. A clear status card guides the user and unlocks live monitoring **automatically in <100 ms** the moment headphones are plugged in.

### 3. Real-Time C++17 Auto-Tune DSP Engine (`libchune_audio.so`)
- **Sub-12 ms Low-Latency Oboe Pipeline:** Exclusive-mode AAudio full-duplex callback with zero heap allocations, zero locks, and 16 KB ELF page alignment (Android 15/16 ready).
- **Decimated YIN Pitch Tracker:** Tracks vocal $f_0$ (65 Hz – 1000 Hz) every ~2.67 ms with CMNDF normalization and parabolic sub-sample interpolation (< 2 cents accuracy).
- **Smart Auto-Key & Scale Quantizer:** Real-time Krumhansl-Schmuckler chroma key detection + 12 root keys (`C`–`B`) and 8 scales (*Chromatic, Major, Minor, Harmonic Minor, Major/Minor Pentatonic, Blues, Dark Trap Phrygian*) with 18-cent note-boundary hysteresis.
- **Formant-Safe Phase-Aligned PSOLA Resynthesis:** Pitch-synchronous dual-grain overlap-add with waveform cross-correlation phase locking and automatic 4.5 ms unvoiced consonant bypass so *"s"*, *"t"*, and *"k"* diction stays crisp and natural.

### 4. Built-In Genre Main Presets
1. **Trap / Hard** — `0 ms` instant robotic pitch snap, crisp 6.5 kHz air, tight compression, dark plate reverb (*Hip-Hop, Trap, Drill, Rage*).
2. **Modern Pop** — `16 ms` tight radio gloss, stereo vocal doubler, upfront optical leveling (*Pop, Dance, EDM, K-Pop*).
3. **R&B / Melodic** — `28 ms` silky glide preserving vocal runs & vibrato with lush hall space (*R&B, Soul, Afrobeats*).
4. **Natural / Indie** — `65 ms` invisible pitch assistance with intimate acoustic room (*Singer-Songwriter, Rock, Ballads*).
5. **Hyperpop** — `0 ms` hard cyber snap + `+1.8 st` bright formant lift + wide stereo chorus (*Hyperpop, Digicore, Electro*).
6. **Studio Raw** — `38 ms` clean dry vocal polish with `0%` wet space FX (*Clean Tracking, Vocals Only*).

---

## Repository Structure

```text
Chune/
├── .github/workflows/android-ci.yml   # GitHub Actions CI: C++ ASan tests + Lint + Unit Tests + Debug/Release APKs
├── docs/
│   ├── RESEARCH_AND_ARCHITECTURE.md   # Deep-dive Android audio & DSP engineering specification (v1.0)
│   └── IMPROVEMENT_ROADMAP_V2.md      # Systematic research & detailed engineering roadmap for Chune v2.0
├── ROADMAP.md                         # v1.0 project roadmap & completed milestone tracker
├── scripts/
│   ├── run_dsp_tests.sh               # Builds & runs host C++17 DSP unit tests (ASan/UBSan + CPU benchmark)
│   └── setup_android_toolchain.sh     # Reproducible Android SDK 35 + NDK 27.2 + CMake 3.22 bootstrapper
├── third_party/oboe/                  # Vendored Google Oboe v1.11.2 low-latency C++ audio library
├── tests/cpp/test_chune_dsp.cpp       # Deterministic C++17 DSP unit tests & pitch-snap accuracy suite
└── app/
    ├── build.gradle.kts               # Android app module (API 29–35, Compose, NDK CMake)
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
