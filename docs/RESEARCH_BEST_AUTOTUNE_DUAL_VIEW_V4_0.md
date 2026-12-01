# Chune v4.0 Master Research & Dual-View Architecture Specification
## Building the #1 Auto-Tune Vocal Studio App on the Market (`NORMAL` Beginner View + `PRO` Engineer View)

---

## 1. Market & Competitive Benchmark Analysis (Desktop Studio Standards vs. Mobile Apps)

### 1.1 Desktop Industry Benchmarks
1. **Antares Auto-Tune Pro 11 / Auto-Tune Artist:**
   - **Dual-Tier UI Paradigm:** Explicitly separates **Basic View** (circular pitch ring + core knobs so artists track without distraction) from **Advanced View** (custom 12-note scale bypass, **Flex-Tune** expressive pitch window, **Humanize** sustained-note relaxation, **Vibrato Depth/Onset**, **Formant/Throat Length**, **Transpose**, and **MIDI Output**).
2. **Waves Tune Real-Time:**
   - **Separated Speed vs. Note Transition:** Distinguishes how fast a held vowel settles (**Retune Speed**) from how fast a slide between two notes snaps (**Note Transition / Tolerance**), plus 43 musical scales and per-note exclusion.
3. **Slate Digital MetaTune:**
   - **"The Orb" Macro UX + Note Stabilizer + Vocal Doubler + Key Heatmap:** Combines a 1-touch central visual gauge with a **Note Stabilizer** (`0 / 40 / 80 ms` anti-flutter hold) that eliminates short consonant/scoop warbling even at `0 ms` T-Pain hard-tune speeds, plus built-in micro-pitch stereo doubling.

### 1.2 Mobile Market Leaders & User Pain Points (Voloco vs. BandLab AutoPitch)
1. **Voloco (70M+ downloads):**
   - *Strengths:* Instant real-time headphone monitoring ("open -> load beat -> pick preset -> record").
   - *Major User Complaints:*
     1. **"Sounds like a literal robot / out of key"** — beginners don't know how to set musical keys or dial back `0 ms` hard snap to a natural vocal polish.
     2. **"Recorded vocals lag behind the beat"** — lack of sample-accurate acoustic round-trip latency calibration + delayed master recording compensation.
     3. **"Can't hear myself over the beat / harsh phone mic 'S' spikes"** — weak mic auto-leveling and no split-band dynamic de-essing.
     4. **"Too basic for serious artists"** — lacks throat/formant control, Flex-Tune, note transition smoothing, sub-octave/doubler/delay sends, 24-bit DAW stem export, and MIDI vocal extraction.
2. **BandLab AutoPitch:**
   - *Strengths:* Multi-track DAW context and 1-slider AutoPitch intensity.
   - *Major User Complaints:*
     1. **Overwhelming DAW UI on a phone screen** — beginners get lost in tracks, buses, and menus before singing a single note.
     2. **Higher mobile round-trip latency** & `16-bit / 44.1 kHz` export ceiling.

---

## 2. Strategic Conclusion: How Chune Becomes Undisputed #1

To beat **Voloco** on *effortless instant fun* **AND** beat **BandLab / Desktop Lite plugins** on *vocal sound quality & engineering depth*, Chune must **never force a beginner to stare at 25 studio controls**, nor **cripple a producer/artist behind toy-like 1-button presets**.

### The Solution: Persistent Top-Bar Dual-Mode Architecture (`NORMAL` | `PRO`)
Both modes run on the **exact same ultra-low-latency C++17 + Oboe real-time DSP engine (`~3.5%` single-core CPU @ `48 kHz`)** and share takes, presets, and beat sync seamlessly — switching between `NORMAL` and `PRO` happens in **0 ms without audio interruption** and is persisted in `DataStore`.

---

## 3. View 1: `NORMAL` Mode — Zero-Friction Layperson / Creator View
**Design Philosophy:** *"3 Seconds from App Launch to Sounding Like a Hit Record."* Zero audio jargon (`Hz`, `dBFS`, `Formant`, `Bitmask`, `Hysteresis`, `A4=432Hz`, `De-Esser` are completely hidden).

1. **Clean Header:**
   - App Brand + **`NORMAL | PRO`** Segmented Mode Switch + **`LYRICS`** + **`TAKES (N)`**.
   - Simple 1-pill Hardware Readiness Status: **`✓ Ready to Sing (Headphones Connected)`** or friendly **`Plug in Wired Headphones to Hear Yourself Live`** card.
2. **Hero Central Pitch Ring (`PitchMeterVisualizer` Simplified):**
   - Large glowing Note Display (`A`, `C#`, `F#`) + `"IN TUNE"` / `"SING NOW"` badge + clean input pulse bar (no technical cents/Hz/XRun/de-esser readouts cluttering the eye).
3. **Optional 1-Tap Song / Beat Card:**
   - **`+ Load Song / Beat`** -> Play/Pause, Loop toggle, simple seek waveform, and automatic background Auto-Key + Auto-BPM lock (`"Matched to Song Automatically"`).
4. **Curated Style Cards (`Preset` Carousel):**
   - Big tactile genre cards (*Trap / Hard, Modern Pop, R&B / Melodic, Choir Harmony, Hyperpop, Natural...*). Tapping a card sets the entire DSP chain + automatic key tracking (`Auto-Key ON`).
5. **Only 3 Intuitive Macro Sliders (Plain Human Language):**
   - **`TUNE EFFECT` (`0% Natural` → `100% Full Robotic Snap`)**: Unified perceptual macro mapping simultaneously to `retuneSpeedMs` (`85 ms → 0 ms`), `correctionAmount` (`0.65 → 1.0`), and `flexTune` (`0.45 → 0.0`) so beginners never get accidental "ugly robot warble"!
   - **`ECHO & SPACE` (`0% Dry` → `100% Lush Studio`)**: Unified spatial macro controlling plate reverb + subtle ducked echo.
   - **`VOICE LEVEL` (`0%` → `150%`)**: Simple vocal loudness over the beat.
6. **Giant One-Thumb Transport Dock:**
   - **`HEAR VOICE (ON/OFF)`** + Giant **`● RECORD`** button (automatically saves take + dry stem; opens `Takes` to play, share **Neon Video `.mp4`**, or share **Audio `.m4a`**).

---

## 4. View 2: `PRO` Mode — Flagship Vocal Producer & Audio Engineer Console
**Design Philosophy:** *"Antares Auto-Tune Pro + Slate MetaTune + Hardware Interface Console in Your Pocket."*

Unlocks **every existing v3.1 studio feature** PLUS **6 high-impact C++17 DSP & DAW capabilities** that no mobile Auto-Tune app offers together:

### 4.1 New Pro Pitch & Expression DSP (`ScaleQuantizer` v4.0 + `PitchCorrectorPsola`)
1. **`FLEX-TUNE` (`0..100%` Expressive Pitch Window — Antares Pro Benchmark):**
   - Allows intentional expressive vocal scoops, blues bends, and wide soulful runs (> threshold cents from scale notes) to pass smoothly while snapping settled notes tightly into pitch!
2. **`NOTE STABILIZER` (`OFF / 35 ms / 75 ms` Anti-Flutter Hold — Slate MetaTune Benchmark):**
   - Prevents brief consonant plosives (`"k/t/p"`) or micro-scoops from triggering unwanted 1-semitone stair-step jumps during `0 ms` Trap Hard-Tune singing.
3. **`HUMANIZE` (`0..100%`) & `NATURAL VIBRATO` (`0..35 cents` Synth/Enhancer):**
   - Exposes Chune's C++17 `humanize_` sustained-note relaxation and delayed-onset `5.6 Hz` studio vibrato synthesizer directly as Pro controls!
4. **`TRANSPOSE / OCTAVE SHIFT` (`-12 .. +12 semitones` with 14-Pole LPC Formant Preservation):**
   - Real-time post-quantizer semitone/octave shift (`-12 st` deep monster/drill lead, `+12 st` crystal octave lead, or `±N st` key modulation) while keeping vocal tract formants intact via Chune's 14-pole Levinson-Durbin LPC envelope filter!

### 4.2 New Pro Vocal Chain & Spatial Send Matrix (`VocalEffectsChain` v4.0)
5. **Dedicated Pro FX Rack Sliders (Beyond Basic `SPACE` & `HARMONY`):**
   - **`SUB-OCTAVE` (`0..100%`)**: Independent `-12 st` deep chest sub-harmony layer on *any* preset.
   - **`STEREO DOUBLER` (`0..100%`)**: Modulated L/R Haas + micro-pitch vocal widener (`14 ms / 21 ms`).
   - **`PING-PONG DELAY` (`0..100%`)**: Vocal-ducked BPM-synced eighth/dotted-eighth stereo echo independent of Plate Reverb!
   - **`DE-ESSER` (`0..100%`) & `NOISE GATE` (`-65..-30 dBFS`)**: Direct control over `UniversalMicConditioner`'s split-band `>4.8 kHz` dynamic sibilance clamp and downward expander threshold, alongside live **Gain-Reduction (`GR dB`)** telemetry!

### 4.3 New Pro DAW Integration: Vocal-to-MIDI Melody Extractor (`ExportFormat.VOCAL_MIDI_MID`)
6. **Sample-Accurate Monophonic Vocal-to-MIDI `.mid` Export (`TakeMidiExtractor`):**
   - Analyzes any recorded take's `.dry.wav` stem offline using Chune's C++17 `pYIN` + `ScaleQuantizer` (honoring the take's `rootKey`, `scale`, `customNoteMask`, `a4ReferenceHz`, and `BPM`), segments confident voiced regions into clean quantized MIDI Note-On / Note-Off events with dynamic velocity, and writes a standard Format-0 **`.mid` Standard MIDI File** (`480 PPQ` with tempo meta-event)!
   - Producers can drop their sung hook straight onto a synth, 808 bass, or piano roll in **FL Studio, Ableton Live, Logic Pro, or BeatMaker** in one tap!

---

## 5. Systematic Architecture & Implementation Roadmap (v4.0)

| Layer | Systematic Engineering Deliverables |
|---|---|
| **1. C++17 Real-Time & Offline DSP (`libchune_audio.so`)** | Upgrade `ScaleQuantizer` (`flexTune01_`, `noteStabilizerMs_`, `transposeSemitones_`), `VocalEffectsChain` (`setSubOctaveMixOverride`, `setDoublerMixOverride`, `setDelayMixOverride`), `UniversalMicConditioner` (`setDeEsserStrength`, `setNoiseGateThresholdDb`), `ChuneDspPipeline` (lock-free atomics + `NonDestructiveRemixParams` parity + offline `extractVocalMidiNotes(...)` helper), and `jni_bridge.cpp`. |
| **2. Pure-Kotlin MIDI & Persistence (`TakeExporter`, `StudioPreferencesStore`)** | Standard MIDI File (`.mid` SMF Format 0, `480 PPQ`, variable-length delta-time encoder, BPM tempo `FF 51 03` meta-event) + `StudioViewMode { NORMAL, PRO }` persistence in Jetpack `DataStore` + JVM unit tests. |
| **3. Dual-View Compose Studio UI (`ChuneStudioScreen.kt`, `TakesBottomSheet.kt`)** | Persistent `NORMAL | PRO` segmented switch in header; ultra-clean `NormalStudioContent` (3 plain-language macros, simplified pitch ring, 1-tap style cards, simplified takes actions) vs. full `ProStudioContent` (12-note custom scale matrix, A–B section loop, `432/440/444 Hz`, Tap-BPM, Hardware `DIRECT` monitor, Chirp Calibrator, Pitch & Expression rack, FX Send rack, Mic Gate/De-Esser rack, and `MIDI .MID` / `24-BIT STEM` / `STEMS .ZIP` Pro exports). |
| **4. End-to-End Verification** | C++17 `ASan + UBSan` + `-O3` real-time CPU benchmark (< 5% single-core budget) + Kotlin JVM unit tests (`.mid` binary header/track/note verification + Normal/Pro macro mapping) + Android Lint + 16 KB ELF Release/Debug APKs in GitHub Actions CI. |
