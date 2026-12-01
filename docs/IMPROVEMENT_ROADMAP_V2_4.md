# Chune v2.4 — Studio Overdub Sync, Custom Note-Mask Harmonies & Custom Preset Post-Remix Roadmap

Building systematically on **Chune v2.3** (`df2c249`), **Chune v2.4** closes three real vocal-studio DSP and workflow gaps uncovered during our deep multi-track & harmonizer audit:

---

## Technical Findings & v2.4 Engineering Milestones

### M2.4.1 — Beat-Synced Overdub Layering & Pure Vocal-Stem Overdubs (`ChuneDspPipeline`, `ChuneStudioViewModel`)
- **Finding 1 (Doubled Beat Accumulation During Multi-Track Overdubs):** Previously, `ChuneStudioViewModel.toggleOverdubLayer(take)` loaded `take.filePath` (the stereo master `.wav`, which *already* contains the instrumental beat) into `overdubPlayer_` while `backingPlayer_` *also* played the instrumental beat! Layering lead vocals + ad-libs + doubles therefore stacked the instrumental beat 2×–3× louder and muddied the mix.
- **Finding 2 (Mid-Song Punch-In Overdub Drift):** Previously, `ChuneDspPipeline::startRecordingTake` unconditionally reset `overdubPlayer_.seekNormalized(0.0f)` whenever `syncRestartInstrumental == false`. If a singer scrubbed an instrumental beat to the chorus (e.g., `0:45`) to punch in ad-libs over a full-song lead take, the overdub vocal restarted at `0:00` instead of locking to the beat playhead offset (`backingPlayer_.getPlayheadFrames() - take.backingStartFrame`)!
- **Finding 3 (Latency Double-Shift on Conditioned Dry Overdubs):** When a take has a `.dry.wav` stem, rendering a clean **vocal-only** reference stem (`includeBackingTrack = false`, aligned with the beat via `latencyCompensationMs`) lets the singer hear their *tuned* lead vocal in crystal-clear stereo without doubling the instrumental beat — AND seeking the beat or punching in mid-song automatically seeks `overdubPlayer_` to the exact synchronized song frame!
- **Solution:**
  - Add `overdubBackingOffsetFrames_` in `ChuneDspPipeline` + `seekToFrame` sync whenever `backingPlayer_` seeks or starts recording mid-song.
  - When `toggleOverdubLayer(take)` is tapped on a take with a `.dry.wav` stem (while an instrumental beat is loaded), render a lightweight cached tuned vocal-only `.overdub.wav` stem (`includeBackingTrack = false`) in `cacheDir/overdubs/` so multi-layer vocal stacking (Lead + Doubles + Ad-Libs) **never** doubles the instrumental beat!

### M2.4.2 — Custom 12-Note Scale Bypass Parity in Diatonic Vocal Harmonies (`VocalEffectsChain`)
- **Finding:** In v2.2–v2.3, `ScaleQuantizer` gained per-semitone 12-note scale bypass (`customNoteMask`, allowing singers to disable specific scale degrees via long-press). However, `VocalEffectsChain::computeDiatonicIntervalRatio` still called `ScaleQuantizer::isNoteInScale(cur, rootKey, scale)` *without* checking `effectivePitchClassMask`! If a singer disabled a scale note (e.g., `F` in `C Major` for a Lydian/pentatonic hook) and turned up **Choir Harmony** or the **HARMONY** slider, the `+3rd` or `-4th` harmony voice could still land right on the bypassed note `F` and clash dissonantly!
- **Solution:**
  - Upgrade `VocalEffectsChain::computeDiatonicIntervalRatio` and `VocalEffectsChain::processMonoToStereo` to accept `uint16_t customNoteMask = 0U` (checking the 12-bit mask whenever non-zero) in **both** real-time `processFullDuplex` and offline `renderNonDestructiveTake`!

### M2.4.3 — Custom User Presets in Post-Take Re-Tuning + Interactive Drag-Scrubbing Waveform + De-Clipper Guard
- **Finding 1 (Custom Presets Missing from Post-Take Re-Tuning):** Users can save up to 12 personalized **Custom Presets** (custom retune speed, space reverb, and harmony mix), yet `TakesBottomSheet`'s `POST RE-TUNE` strip only listed `BuiltInPresets.all` and `ChuneStudioViewModel.retuneTakeWithPreset` only accepted `VocalPresetUi`. Singers couldn't apply their own saved signature sound to recorded takes!
- **Finding 2 (Tap-Only Waveform Scrubbing & Loop Persistence):** `BackingTrackDeck` used `detectTapGestures` only (dragging a finger across the waveform didn't scrub smoothly), and `removeInstrumental` didn't reset loop state cleanly or clean up temporary overdub cache files.
- **Finding 3 (Hot USB Interface Pre-Clip Protection):** On hot external USB audio interfaces (`+12..+18 dB` trim), `UniversalMicConditioner` multiplied `x *= manualGainLinear_` before the dynamic de-esser without fast peak-limiting headroom protection before the end-of-chain `softClip`. Adding a transparent peak-ceiling guard prevents hard consonant inter-sample overs while keeping THD `< 0.05%`.
- **Solution:**
  - Expose `customPresets: List<CustomUserPreset>` inside `TakesBottomSheet`'s `POST RE-TUNE` strip alongside the 10 built-in presets, plus `retuneTakeWithCustomPreset(take, customPreset)` in `ChuneStudioViewModel` (persisting custom macro overrides in `.meta.json` too so subsequent `24-BIT STEM` / `STEMS .ZIP` exports preserve the custom preset's exact `retuneSpeedMs`, `reverbMix`, and `harmonyMix`!).
  - Add smooth horizontal drag scrubbing (`detectHorizontalDragGestures` + tap) on `BackingTrackDeck`'s 72-bar neon waveform.
