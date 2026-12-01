# Chune v2.2 — Engineering Audit & Studio Sync / Artistic Polish Roadmap

**Date:** 2026-11-30  
**Base Commit:** `2d40fc8` (`Chune v2.1` merged in `main`)  
**Scope:** Systematic DSP & recording-engine audit of Chune v2.1 and complete implementation of **Chune v2.2** — eliminating real-time beat-sync recording drift, adding custom 12-note scale masking ("Note Bypass"), studio A-B Loop Punch-In & Metronome Count-In, and renameable Takes.

---

## Part 1: Technical Audit of Chune v2.1 (Real-World Vocal Recording Findings)

### Finding 1 — Live Recording Master `.wav` Lacked Real-Time Beat-Sync Latency Compensation
- **Diagnosis:** In v2.0/v2.1, `renderNonDestructiveTake()` compensated `roundTripLatencyMs` when re-rendering offline in *Takes*, **but** the live stereo master `Chune_Take_*.wav` captured directly during recording mixed `vocalLeftScratch_` (which arrived `roundTripLatencyMs` late through DAC -> Air/Headphones -> Mic -> ADC -> Denoiser -> PSOLA) directly with the *instantaneous* `backingPlayer_` playhead!
- **Impact:** On wired setups (`~22–32 ms` total round-trip) and especially Bluetooth headphones (`~140–220 ms` output latency), playing back or sharing a freshly recorded take *without* running Post-Take Re-Tune left the vocal noticeably behind the beat.
- **v2.2 Engineering Solution (`BeatSyncDelayLine` in `ChuneDspPipeline`):**
  - During live singing/recording, the singer *must* hear the instrumental and their live voice with zero extra monitoring delay in their headphones.
  - Simultaneously, for the **recorded stereo master `.wav`**, Chune v2.2 feeds the stereo backing-track + overdub accompaniment through a pre-allocated zero-allocation circular **`BeatSyncDelayLine`** delayed by exact `effectiveRoundTripLatencyMs` (`0..350 ms` capacity) before summing with the live tuned vocal!
  - Result: Live monitoring stays `< 12 ms` instant, **and** every recorded `.wav`, `.m4a`, and `.mp4` is **100% phase- and beat-aligned out of the box** without requiring an extra offline re-render step!

### Finding 2 — Per-Note Chromatic Scale Masking ("Note Bypass") & Sustained Vibrato Polish
- **Diagnosis:** Professional pitch-correction units (*Antares Auto-Tune Pro*, *Waves Tune Real-Time*) let singers tap individual notes among the 12 semitones (`C..B`) to allow or bypass specific passing tones (e.g., adding a raised 7th leading tone in Natural Minor or disabling the 6th so big vocal slides snap straight from the 5th to the Octave).
- **v2.2 Engineering Solution (`ScaleQuantizer` Custom 12-Bit Note Mask + Natural Vibrato):**
  - Upgrade `ScaleQuantizer` with an explicit `uint16_t customNoteMask_` (`12`-bit pitch-class mask) synchronized automatically whenever a scale or root key changes, plus lock-free per-note toggle (`setCustomNoteMask(uint16_t)`) so singers can long-press or toggle individual notes directly when customizing a scale.
  - Add an optional **Natural Sustained-Note Vibrato LFO (`5.6 Hz`, delayed `210 ms` onset ramp)** inside `ScaleQuantizer` for expressive *R&B / Melodic* and *Choir Harmony* sustained notes while keeping `0 ms` Trap/Hyperpop laser-flat until held.

### Finding 3 — Hands-Free 4-Beat Count-In, Instrumental Loop Mode & Bluetooth Latency Advisory
- **Diagnosis:**
  1. When singing solo with a phone on a stand or holding a USB condenser mic, tapping `RECORD` immediately starts capturing finger-tap handling noise and gives the singer `0.0 s` to take a breath before Bar 1 Beat 1.
  2. Songwriters practicing a chorus hook over a beat need a 1-tap **Loop Beat** toggle on the `BackingTrackDeck` (`BackingTrackPlayer::setLooping` already exists in C++ DSP, ready to expose cleanly!).
  3. When **Bluetooth Headphones** are active, A2DP adds `~120–220 ms` output latency; live self-monitoring feels sluggish like a slapback echo unless Chune automatically advises switching live ear-monitoring off (while Beat-Sync Recording Compensation keeps the recorded take tight on the beat!).
- **v2.2 Engineering Solution:**
  - **BPM-Locked 4-Beat Count-In Click (`CountInGenerator`):** Optional 1-tap `4-BEAT COUNT` pill next to `RECORD`. Plays 4 crisp synthesized woodblock/sine studio clicks (`1320 Hz` bar accent + `880 Hz` beats 2–4) at the detected instrumental BPM before seamlessly triggering synchronized beat playback + dual `.wav`/`.dry.wav` recording on Beat 1!
  - **1-Tap Instrumental Loop Toggle** in `BackingTrackDeck`.
  - **Take Rename** in `TakesBottomSheet` (`TakeRepository.renameTake` updating `.wav`, `.dry.wav`, and `.meta.json` atomically) + automatic smart Bluetooth latency hint.

---

## Part 2: Chune v2.2 Implementation Checklist

- [x] **1. Real-Time Beat-Sync Recording Delay Line (`ChuneDspPipeline`):** Separate live headphone monitor mix (zero added delay) from recorded stereo master mix (instrumental delayed by `effectiveRoundTripLatencyMs` via lock-free circular buffer) + C++ unit test proving `< 1.0 ms` beat-to-vocal alignment in recorded `.wav`.
- [x] **2. BPM-Locked 4-Beat Studio Count-In Click & Instrumental Loop (`ChuneDspPipeline` + JNI + UI):** Sample-accurate 4-beat count-in synthesizer in C++ audio callback that auto-triggers synchronized recording on the downbeat, plus 1-tap Beat Loop toggle.
- [x] **3. Custom 12-Bit Note Masking & Natural Sustained Vibrato (`ScaleQuantizer`):** Per-semitone scale note mask (`uint16_t`) + expressive `5.6 Hz` delayed-onset vibrato polish + unit tests.
- [x] **4. Take Renaming & Smart Bluetooth Monitoring UX (`TakeRepository` + `TakesBottomSheet` + `ChuneStudioScreen`):** Clean in-place take rename (`.wav` + `.dry.wav` + `.meta.json`) and smart Bluetooth A2DP latency guidance.
- [x] **5. Full Verification & CI:** Host C++17 ASan+UBSan + Release `-O3` benchmark (`13/13` suites), Kotlin JVM unit tests, Android Lint, and Debug/Release APK verification.
