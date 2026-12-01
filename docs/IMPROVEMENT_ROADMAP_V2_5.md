# Chune v2.5 — Formant Throat Control, A4 Concert Reference, Tap-Tempo BPM & Offline Denoiser Parity Roadmap

Building systematically on **Chune v2.4** (`5921088`), **Chune v2.5** unlocks deep vocal-character shaping already powered by our C++17 14-Pole LPC engine while fixing four real-world DSP/state persistence gaps discovered during our v2.4 audit:

---

## Technical Findings & v2.5 Engineering Milestones

### M2.5.1 — Offline Denoiser Parity (`BarkSpectralDenoiser` in `renderNonDestructiveTake`)
- **Finding:** During live recording (`ChuneDspPipeline::processFullDuplex`), `monoMicScratch_` passes through `UniversalMicConditioner` *and* `BarkSpectralDenoiser` (when `denoiserEnabled_ == true`) before being written to `.dry.wav`. However, when `BarkSpectralDenoiser` is toggled **OFF** during tracking (or when an external `.dry.wav` is re-rendered), `NonDestructiveRemixParams` had an `enableDenoiser` gap—moreover, `BarkSpectralDenoiser` introduces a `256`-sample (`5.33 ms` @ `48 kHz`) STFT lookahead delay that `OboeAudioEngine` *already* includes in `dspLookbackMs = denoiserEnabled ? 15.3 : 10.0`! Verifying exact latency lookback alignment across both denoiser states ensures sub-millisecond transient lock.

### M2.5.2 — Live Vocal Formant / Throat Control (`-4.0 .. +4.0 st`) + Persistence in Custom Presets & Takes
- **Finding:** `PitchCorrectorPsola` already runs a full 14-pole Levinson-Durbin LPC vocal-tract envelope synthesis filter (`setFormantShiftSemitones(-6..+6)`) and `NativeAudioBridge.setFormantSemitones` is already wired across JNI, yet the UI never exposed a **THROAT / FORMANT** control! Singers love shifting vocal throat character (`-3 st` deep dark Travis/Drill chest tone up to `+3 st` bright Hyperpop/anime shimmer) independently of pitch—on *any* preset—and saving it inside their **Custom User Presets** and recorded **Take Metadata**.
- **Solution:**
  - Add a sleek compact **FORMANT (`-4.0 st .. +4.0 st`, double-tap/tap label to reset to preset default)** slider right inside the Preset & Macro card (preserving Chune's clean Black/Green/Yellow aesthetic).
  - Persist `formantSemitones` in `StudioPreferencesStore`, `CustomUserPreset` (backward-compatible 7th tab-delimited field!), and `TakeRepository` `.meta.json` (`RecordedTake.formantSemitones`) so live singing, saved Custom Presets, Post-Take Re-Tuning, and 24-bit DAW stem exports all preserve exact throat/formant sculpting!

### M2.5.3 — Concert Pitch Reference (`A4 = 432 / 440 / 444 Hz`) + Interactive Tap-Tempo / Manual BPM Override
- **Finding 1 (`A4 = 432 Hz` / Non-Standard Tuned Beats):** `ScaleQuantizer::setA4ReferenceHz(float)` (`415..466 Hz`) already exists in C++17, but `ChuneDspPipeline`, `AutoKeyDetector`, `VocalEffectsChain::processMonoToStereo`, and JNI hardcoded `440.0f`! Many modern R&B, Lo-Fi, and Afrobeats instrumentals are pitched to **`432 Hz`** or **`444 Hz`** — singing with a rigid `440 Hz` grid over a `432 Hz` beat makes vocals sound `-31.8 cents` sharp across the entire song!
- **Finding 2 (Manual / Tap BPM for A-Cappella Count-In & Echo):** Without a loaded instrumental beat (or on ambient/half-time beats), `detectedBpm_` was stuck at `120 BPM` with no way for the singer to tap or set the tempo for the **4-Beat Studio Count-In (`4B`)** and **BPM-Synced Ping-Pong Delay**!
- **Solution:**
  - Wire `setA4ReferenceHz(float)` end-to-end through `ChuneDspPipeline`, `AutoKeyDetector`, `VocalEffectsChain`, `NonDestructiveRemixParams`, `jni_bridge.cpp`, `NativeAudioBridge`, `StudioPreferencesStore`, and the **Studio Sync & Calibration** dialog (`432 Hz` / `440 Hz` / `444 Hz` quick-select pills + fine slider).
  - Add `setManualBpm(float)` end-to-end + an interactive **TAP BPM** button & BPM stepper inside the Studio Sync dialog (and display active `BPM` pill on the Key/Scale or Sync bar) so singers can tap any tempo (`65..190 BPM`) for count-in clicks and tempo-synced echo!

### M2.5.4 — Rename-Safe Overdub Cache + Banner Race Cancellation + Stale Cache Cleanup
- **Finding:**
  1. `clearBannerAfterDelay()` previously launched a new coroutine without cancelling the previous `bannerClearJob`, causing rapid status messages (e.g., tapping notes or presets within `3.8 s`) to disappear after `< 0.3 s`!
  2. Renaming an active overdub take left `activeOverdubTakeId` pointing to the old filename, and stale `.overdub.wav` / `exports/` temp files in `cacheDir` were never pruned on startup.
- **Solution:**
  - Track `private var bannerClearJob: Job? = null` and cancel prior timers cleanly before scheduling the `3.8 s` banner fade-out.
  - Update `activeOverdubTakeId` & `activeOverdubTitle` seamlessly when renaming the currently active overdub take, and prune stale temp files in `cacheDir/exports` and `cacheDir/overdubs` asynchronously during `init`.
