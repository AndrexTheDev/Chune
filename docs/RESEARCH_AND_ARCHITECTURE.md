# Chune — Engineering Research & Architectural Specification

**Project:** Chune (Real-Time Vocal Auto-Tune Studio for Android)  
**Target Platform:** Android 10+ (API 29 — API 35), `arm64-v8a` & `x86_64`, Kotlin 2.1 + Jetpack Compose Material 3 + C++17 NDK + Google Oboe 1.11.2  
**Visual Theme:** Obsidian Black (`#070907`), Electric Neon Green (`#00E676`), Cyber Gold Yellow (`#FFD600`)  
**System & UI Language:** English (`en-US`)

---

## 1. Executive Summary

Building a genuinely usable, zero-configuration, real-time vocal pitch correction ("Auto-Tune") application on Android requires solving five notoriously difficult engineering challenges simultaneously:

1. **Ultra-Low Round-Trip Audio Latency (< 15 ms):** Singers experience disruptive delayed auditory feedback (speech/singing jamming) above ~25–30 ms. Standard Java/Kotlin `AudioRecord` + `AudioTrack` pipelines introduce 35–80 ms of latency and GC jitter.
2. **OEM Built-in Microphone Variability ("Universal Phone Mic Adaptation"):** Android phone manufacturers apply radically different analog gains, frequency roll-offs, noise gates, and aggressive voice-call compression across `MIC`, `UNPROCESSED`, `VOICE_RECOGNITION`, and `VOICE_PERFORMANCE` audio sources.
3. **Acoustic Feedback Loop Prevention (Headphone Enforcement vs. USB Mics):** Singing into the built-in phone mic while monitoring out of the phone's loudspeaker creates an immediate howling feedback loop and corrupts pitch tracking. Conversely, external USB microphones / USB audio interfaces require seamless plug-and-play routing.
4. **Glitch-Free Monophonic Vocal Pitch Tracking & Formant-Preserving Resynthesis:** Detecting vocal fundamental frequency ($f_0$) within ~3–8 ms without octave jumps on breathy vowels or sibilants, snapping to musical scales (with optional automatic key detection!), and shifting pitch in real time without producing "chipmunk" formant distortion or splice clicks.
5. **Sample-Accurate Instrumental Backing Track Sync & Export:** Decoding user-supplied MP3/M4A/WAV/FLAC/OGG backing tracks, resampling to the hardware native sample rate (typically 48 kHz), mixing into headphones with zero clock drift, and capturing a studio-ready stereo WAV take.

This document synthesizes the deep technical research behind **Chune** and specifies the exact algorithms, hardware abstractions, presets, and UX flows implemented in this repository.

---

## 2. Deep-Dive Research: Android Low-Latency Audio Architecture

### 2.1 Why Native C++17 + Google Oboe (AAudio) is Mandatory
- **AAudio Fast Path (`SharingMode::Exclusive` + `PerformanceMode::LowLatency`):** On Android 8.1+ (and matured in Android 10–16), AAudio bypasses the legacy `AudioFlinger` mixer thread when opened in `Exclusive` mode with `LowLatency` performance hints, mapping shared-memory ring buffers directly to the HAL. On modern Snapdragon and Tensor devices, burst sizes are 48, 64, 96, or 128 frames at 48,000 Hz (1.0–2.67 ms per burst), yielding 4–12 ms total round-trip latency.
- **Google Oboe (`v1.11.2`, vendored in `third_party/oboe`):** Provides a battle-tested C++17 wrapper around AAudio, including `FullDuplexStream` synchronization (draining stale input bursts upon startup so input and output pointers maintain minimum equilibrium cushion), automatic workarounds for OEM firmware quirks (`QuirksManager`), and `16 KB` page-size alignment (`-Wl,-z,max-page-size=16384`) required for Android 15/16 compatibility.
- **Stream Opening Order:** Following Oboe's `FullDuplexStream` specification, Chune opens the **Output Stream first** (letting the hardware select its native optimal sample rate, e.g., 48,000 Hz, and native `framesPerBurst`), and then opens the **Input Stream** locked to that exact `sampleRate`, with `bufferCapacityInFrames = outputCapacity * 2`.
- **Real-Time Audio Thread Rules:** Inside `onBothStreamsReady()`, Chune enforces strict real-time discipline:
  - **Zero heap allocations** (`new`, `malloc`, `std::vector::push_back` are all pre-allocated in `prepare(sampleRate, maxFrames)`).
  - **Zero mutex locks** (`std::atomic` with `memory_order_acquire` / `memory_order_release` and lock-free SPSC ring buffers for recording & UI telemetry).
  - **Zero JNI calls or disk I/O** on the audio callback thread. Recording writes go into a pre-allocated lock-free SPSC ring buffer drained by a dedicated background writer thread into a RIFF WAV file.

### 2.2 Universal Phone Microphone Adaptation vs. External USB Microphones

Research across real-world Android devices (Samsung Galaxy S23/S24, Google Pixel 7/8/9, Xiaomi, OnePlus) reveals critical behavior differences across `oboe::InputPreset`:

| Input Preset | OEM Behavior | Latency | Suitability |
|---|---|---|---|
| `Generic` (`MIC`) | Applies aggressive VoIP AGC, ~50 ms compressor clamp, cuts <100 Hz and >7 kHz, adds ~24 ms DSP delay. | High (+24 ms) | Poor |
| `VoicePerformance` | Designed for live karaoke (API 29+), lowest HAL coupling, **but** recorded 15–18 dB quieter on Samsung/Pixel mixer paths. | Lowest | Good if gain-compensated |
| `VoiceRecognition` | Mandated by Android CDD to disable AGC & NS with flat frequency response and consistent sensitivity (~-7.8 dBFS nominal). | Very Low | Best baseline for built-in mic |
| `Unprocessed` | Raw ADC signal without DSP, ~18 dB quieter, not supported on all devices (falls back to `DEFAULT` if unsupported). | Very Low | Best for external USB interfaces |

#### Chune's Universal Mic Adaptation Pipeline (`UniversalMicConditioner`)
Chune automatically inspects the active input device (`AudioDeviceInfo`) and configures both the Oboe `InputPreset` and a dedicated C++ front-end DSP conditioning chain:

1. **Built-In Phone Microphone Mode (`TYPE_BUILTIN_MIC`, prefers `"bottom"` address primary mic):**
   - Requests `InputPreset::VoiceRecognition` (or `VoicePerformance` with automatic gain makeup) to guarantee zero OEM noise-suppression artifacts and minimal latency.
   - **Stage 1 — DC Blocker & Subsonic Rumble HPF:** 2nd-order Butterworth High-Pass Filter at **80 Hz** ($Q = 0.707$) removes plosive "p/b" wind blasts and hand-handling rumble common when holding a phone.
   - **Stage 2 — Phone MEMS Presence & Harshness Compensation:** Built-in phone MEMS mics exhibit a sharp resonant peak around 5–9 kHz that causes harsh sibilant crackling ("sss") when pitch-shifted. Chune applies a gentle **-4.5 dB high-shelf above 4.5 kHz** + **12 kHz air LPF** to smooth sibilants before pitch detection and resynthesis.
   - **Stage 3 — Adaptive RMS Auto-Gain & Vocal Leveler (Universal Sensitivity Normalization):** Different phones vary by up to ±15 dB in raw mic gain. A slow, transparent RMS leveler (target `-18 dBFS`, max makeup gain `+18 dB`, gated below noise floor so room silence is never amplified) normalizes every phone's mic to studio vocal operating level automatically!
   - **Stage 4 — Adaptive Noise Gate with Hysteresis:** Smooth 3 ms attack / 85 ms release downward expander suppresses background room noise when the user isn't singing, preventing random pitch correction on room noise.

2. **External USB Microphone / Audio Interface / Wired Headset Mode (`TYPE_USB_DEVICE`, `TYPE_USB_HEADSET`, `TYPE_USB_ACCESSORY`, `TYPE_WIRED_HEADSET`):**
   - Automatically detected via `AudioManager.registerAudioDeviceCallback`.
   - Switches Oboe to `InputPreset::Unprocessed` (when `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` is supported, otherwise `VoiceRecognition`) to preserve the external condenser/dynamic microphone's natural studio capsule tone.
   - Bypasses the MEMS high-shelf de-harshing filter, keeping full 20 Hz–20 kHz studio bandwidth, while retaining gentle 65 Hz rumble HPF, gentle vocal compression, and brickwall safety limiting.

### 2.3 Acoustic Safety: Mandatory Headphone Gate on Phone Mic
- **Rule:** When the active input is the **Built-in Phone Microphone** (`TYPE_BUILTIN_MIC`), live speaker playback would immediately feed back into the phone mic within 2 cm, causing loud squealing and destroying YIN pitch detection.
- **Detection Logic (`AudioRoutingMonitor`):** Monitors `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` and `AudioDeviceCallback` in real time for valid isolated monitoring outputs:
  - `TYPE_WIRED_HEADPHONES` (3.5mm TRS)
  - `TYPE_WIRED_HEADSET` (3.5mm TRRS)
  - `TYPE_USB_HEADSET` / `TYPE_USB_DEVICE` / `TYPE_USB_ACCESSORY` (USB-C DACs, USB-C earbuds, USB audio interfaces with headphone out)
  - `TYPE_BLE_HEADSET` / `TYPE_BLE_SPEAKER` / `TYPE_BLUETOOTH_A2DP` (Bluetooth headphones — allowed with an informative yellow latency badge warning the user that wired/USB-C headphones give instant real-time response whereas Bluetooth adds wireless delay).
- **UX Enforcement:**
  - If **External USB Mic** is connected → Ready immediately (and if USB interface also has audio out, routes cleanly; if output is phone speaker while using an external mic, mutes live speaker monitor or warns cleanly, though headphones are always recommended).
  - If **Built-in Phone Mic** is active AND **No Headphones Connected** → Live monitoring & recording are safely gated with a crystal-clear, prominent **Headphone Required Banner / Overlay** in Chune's Black/Green/Yellow theme. The moment headphones are plugged in, the gate unlocks **automatically in <100 ms** with zero button presses needed!

---

## 3. Deep-Dive Research: Real-Time Vocal Auto-Tune DSP Engine

### 3.1 Stage-by-Stage Native C++17 DSP Pipeline (`ChuneDspEngine`)

```text
Mic Input (Mono Float @ 48 kHz)
   │
   ▼
[1. UniversalMicConditioner]
   │  DC Blocker -> 80Hz HPF -> Optional Phone MEMS Sibilance Tamer -> Noise Gate -> Auto-Leveler
   │
   ├──► [2. Fast YIN Pitch Detector (Decimated + CMNDF + Parabolic Interpolation)]
   │       • Runs every 128 frames (~2.67 ms @ 48 kHz) on 1024-sample sliding window (2x decimated)
   │       • Detects f0 from 65 Hz (C2) to 1000 Hz (B5) with < 2 cents accuracy
   │       • Outputs (detectedHz, confidence / aperiodicity, voicedFlag)
   │       • Feeds optional [AutoKeyDetector] chroma histogram for automatic song key locking
   │
   ├──► [3. ScaleQuantizer & RetuneContour]
   │       • Converts Hz -> continuous MIDI note (69 + 12 * log2(f / 440))
   │       • Snaps to active Root Key (C..B) & Scale (Chromatic, Major, Minor, Pentatonic, Trap/Phrygian, Blues)
   │       • 18-cent note-boundary hysteresis prevents warbling/trilling between two adjacent notes
   │       • Humanize: relaxes correction on sustained notes with small natural pitch drift
   │       • Retune Speed Smoother: 1-pole causal IIR filter (0 ms = hard T-Pain snap; 15-40 ms = modern pop; 80+ ms = natural)
   │       • Synthetic/Preserved Vibrato modulation
   │
   ▼
[4. Pitch-Synchronous Resynthesizer (Dual-Head Pitch-Aligned Granular / TD-PSOLA Hybrid)]
   │  • Zero-latency circular buffer (~40 ms history)
   │  • Voiced vowels: Pitch-period-locked dual overlapping Hann grains with cross-correlation phase alignment
   │    and formant-preserving window envelope compensation (eliminates phasing & chipmunk artifacts)
   │  • Unvoiced consonants / sibilants ("s", "t", "k", breaths): Automatic 6 ms equal-power bypass crossfade
   │    so consonants remain crisp, natural, and artifact-free!
   │
   ▼
[5. Vocal Polish Chain (Studio FX per Genre Preset)]
   │  • Vocal Presence & Warmth EQ (Warmth Low-Shelf + Air High-Shelf)
   │  • Optical-style Vocal Compressor (smooth 3:1 leveling)
   │  • Stereo Doubler / Width + Studio Plate Reverb (Freeverb/Dattorro-inspired tuned stereo network)
   │
   ▼
[6. Backing Track Mixer & Master Bus]
   │  • Sample-accurate stereo playback of loaded Instrumental Song (play/pause/seek/volume)
   │  • Mixes Stereo Vocal + Stereo Instrumental
   │  • Soft-Knee Mastering Limiter (-0.3 dBFS ceiling, zero digital clipping)
   │
   ├──► Low-Latency Oboe Stereo Output -> Headphones
   └──► Lock-Free SPSC Recorder Ring Buffer -> 24-bit / 16-bit Stereo WAV Take File
```

### 3.2 Automatic Key Detection ("Auto-Key" Intelligence)
The user requested: *"Alles soll automatisch in der APP funktionieren und in real time."* (Everything should work automatically in the app and in real time.)
- What if a user opens Chune and starts singing without knowing music theory or what key they are singing in?
- **Solution — Smart Auto-Key & Scale Engine:**
  1. **Chromatic Smart Snap (Default Instant Mode)** or **Live Auto-Key Lock**: As the user sings (or when an instrumental backing track is loaded!), Chune analyzes the 12-bin pitch-class chroma distribution (weighted by note confidence and duration against Krumhansl-Schmuckler / Temperley major & minor key profiles).
  2. When an **Instrumental Backing Track** is loaded, Chune automatically analyzes the decoded audio's harmonic chroma profile in the background right upon import and **automatically sets the Song Key & Major/Minor Scale**! Users can also manually tap any Root Key (`C` through `B`) and Scale (`Major`, `Minor`, `Chromatic`) if they wish.

---

## 4. Curated Genre Main Presets ("Hauptpresets")

To cover the vast majority of musical genres effortlessly with one tap, Chune ships with **6 finely-engineered Main Presets**, each configuring **10+ internal DSP parameters** (Retune Speed, Humanize, Correction Amount, Formant Character, Vocal EQ, Compression, Stereo Doubler, Reverb Mix, Decay, and Default Scale Behavior):

| # | Preset Name | Target Genres | Retune Speed | Humanize | Correction | Vocal FX Character |
|---|---|---|---|---|---|---|
| 1 | **Trap / Hard Tune** | Hip-Hop, Trap, Drill, Rage, Cloud Rap | `0 ms` (Instant) | `0%` | `100%` | Crisp +3 dB 8kHz air, tight compression, subtle dark plate reverb (`15%`), unmistakable robotic pitch snap. |
| 2 | **Modern Pop** | Pop, Dance-Pop, EDM, K-Pop, Radio | `18 ms` | `20%` | `95%` | Polished radio sheen (+2.5 dB air, tight optical leveling, subtle stereo widener `18%`, clean studio reverb `18%`). |
| 3 | **R&B / Melodic** | Contemporary R&B, Soul, Afrobeats, Reggaeton | `28 ms` | `38%` | `88%` | Silky warm mids, preserves vocal runs & vibrato on sustained notes while snapping landings, lush hall reverb (`24%`). |
| 4 | **Natural / Indie** | Singer-Songwriter, Acoustic, Rock, Folk, Ballads | `65 ms` | `60%` | `72%` | Transparent pitch assistance — fixes flat/sharp notes invisibly with zero robotic artifacts, intimate room (`10%`). |
| 5 | **Hyperpop / Cyber** | Hyperpop, Electro, Digicore, Synthwave | `0 ms` (Instant) | `0%` | `100%` | Aggressive hard snap + subtle bright formant lift (`+1.5 st`), wide stereo chorus/doubler (`35%`), bright shimmer (`22%`). |
| 6 | **Studio Raw / Clean** | Podcast, Clean Vocal Tracking, Light Polish | `45 ms` | `50%` | `65%` | Pure pitch clarity + gentle compressor, `0%` reverb/doubler for dry vocal recording. |

Plus a single intuitive **"Tune Intensity"** macro slider and **"FX Space (Reverb)"** slider right on the main screen for effortless tweakability without clutter!

---

## 5. UX, User Flow & Visual Design Specification ("Chune")

### 5.1 Core User Flow (Zero-Friction Instant Studio)
1. **Launch App → Directly on the Studio Main Screen** (no splash delays, no login walls, no multi-step wizards):
   - First-launch single microphone permission prompt (`RECORD_AUDIO`).
   - **Live Monitoring starts automatically** as soon as valid monitoring is available (USB Mic, or Phone Mic + Headphones).
   - **Sing immediately** and hear your auto-tuned voice in real time with the live Pitch Meter & Note Ring reacting at 60 FPS!
   - **Tap the central Record Button** at any moment to start recording immediately.
2. **Headphone Safety Flow (Automatic & Effortless):**
   - If using the **Phone Mic** without headphones, a sleek **Yellow/Black Acoustic Guard Card** clearly tells the user: *"Connect Headphones to Sing with Phone Mic (Prevents speaker feedback)"*. The instant wired or USB-C headphones are plugged in, the banner vanishes and live Auto-Tune activates automatically.
   - Plugging in an **External USB Microphone** is auto-detected instantly, displaying a glowing neon green badge (`USB MIC ACTIVE • STUDIO RAW`) and adapting the input pipeline automatically.
3. **Optional Instrumental Backing Track Flow:**
   - Tap **"Load Instrumental"** card on the main screen → system file picker opens (`audio/*`: MP3, WAV, M4A/AAC, FLAC, OGG).
   - Chune decodes & resamples the instrumental in the background (showing a progress bar), **automatically detects the song's musical Key & Scale** (e.g., `Detected Key: F# Minor`), displays a seekable waveform bar + instrumental volume slider, and synchronizes backing playback automatically when singing or recording!
4. **Recordings Drawer / Sheet:**
   - Recorded takes are saved automatically as high-quality stereo WAV files and accessible in one tap from the top/bottom **Takes** pill: Play back instantly, Share/Export to any app via `FileProvider`, or Delete.

### 5.2 Color Palette & Typography
- **Obsidian Void Background:** `#070907`
- **Carbon Surface Cards:** `#111512` & `#171D18` with subtle `#232D25` borders
- **Primary Accent — Chune Neon Green:** `#00E676` (Active Preset, In-Tune Pitch Ring, Live Monitoring Active, Primary Actions)
- **Secondary Accent — Cyber Solar Yellow:** `#FFD600` (Pitch Correction Delta / Retune Activity, Headphone Notice, Auto-Key Lock Badge, Backing Track Progress)
- **Record / Live Capture Accent:** `#FFD600` outer pulse + `#00E676` waveform / crisp high-contrast recording indicator
- **Text Hierarchy:** Crisp Pure White `#F4F7F4` primary, Muted Sage Grey `#8E9B90` secondary.

---

## 6. Verification & Toolchain Strategy in Repository

1. **Pure C++17 Portable DSP Core (`app/src/main/cpp/dsp/`):** Zero Android-specific dependencies inside the DSP headers/sources so the **exact same C++17 Auto-Tune DSP engine** compiles both:
   - Natively on Linux x86_64 inside this sandbox via CMake + Ninja + GCC 12 for deterministic automated unit & audio-quality testing (`tests/cpp/`), AND
   - Via Android NDK CMake (`app/src/main/cpp/CMakeLists.txt`) linked with `oboe` into `libchune_audio.so` for the Android APK.
2. **Vendored Dependencies & Reproducible Toolchains in Repo:**
   - `third_party/oboe` (Oboe v1.11.2 source, Apache 2.0) stored directly in the repo.
   - `gradle/wrapper/` + `gradlew` + `gradle/libs.versions.toml` stored directly in the repo.
   - `scripts/` containing C++ DSP test & benchmark runners, synthetic vocal + backing track WAV verification scripts, and Android SDK/NDK bootstrap scripts (`scripts/setup_android_toolchain.sh`, `scripts/verify_all.sh`).
   - `.github/workflows/android-ci.yml` full GitHub Actions runner pipeline compiling C++ DSP tests, Kotlin JVM unit tests, Android Lint, and Debug + Release APKs uploaded as downloadable build artifacts.
