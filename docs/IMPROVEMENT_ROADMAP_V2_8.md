# Chune v2.8 — Hardware Sample-Rate Override Preservation, Live Macro Post-Retune, Loop-Aware Offline Backing & Persisted Mic Preamp Trim

Building systematically on **Chune v2.7** (`a30b722`), **Chune v2.8** fixes three subtle native C++17 / studio workflow bugs discovered during our hardware stream & post-take re-tuning audit, and adds **Live Studio Macro Re-Rendering** plus **Persisted Mic Preamp Trim**:

---

## Technical Findings & v2.8 Engineering Milestones

### M2.8.1 — Hardware Sample-Rate Re-Prepare Override Preservation (`ChuneDspPipeline::prepare`)
- **Real C++17 Bug Found (`ChuneDspPipeline.cpp` lines 57–59 & `OboeAudioEngine.cpp` lines 106–108):**
  - On app startup, `ChuneStudioViewModel.init` restores persisted studio settings (`setPreset`, `setRetuneSpeedMs`, `setReverbMix`, `setHarmonyMix`, `setFormantSemitones`, `setKeyAndScale`, `setCustomNoteMask`, `setInputTrimDb`, `setA4ReferenceHz`), calling into `ChuneDspPipeline` before the first `openStreamsLocked()` finishes (or before a Bluetooth/USB route switch triggers `restartEngine()`).
  - Inside `OboeAudioEngine::openStreamsLocked()`, `dspPipeline_.prepare(sampleRate, maxFrames)` unconditionally set `presetDirty_ = true` and `micProfileDirty_ = true`, **without** marking `keyScaleDirty_`, `noteMaskDirty_`, `inputTrimDirty_`, `a4Dirty_`, or `bpmDirty_`!
  - Because `prepare()` recreated `scaleQuantizer_`, `autoKeyDetector_`, `micConditioner_`, `pitchCorrector_`, and `vocalFx_` at the newly negotiated hardware `sampleRate` (e.g. `44,100 Hz` or `48,000 Hz`), any manual Key/Scale, 12-note custom scale bypass mask, Mic Preamp Trim, Concert Pitch (`A4 = 432/444 Hz`), or `customHarmony_` override configured prior to `openStreamsLocked()` / `restartEngine()` was silently reset on the newly prepared DSP instances!
- **Solution:**
  - Mark **all** stateful dirty flags (`presetDirty_`, `micProfileDirty_`, `inputTrimDirty_`, `a4Dirty_`, `bpmDirty_`, `noteMaskDirty_`, and `keyScaleDirty_` whenever `!autoKeyEnabled_`) inside `ChuneDspPipeline::prepare()`, and apply `customHarmony_` alongside `customReverb_` inside `applyPendingParameterUpdates()` so every hardware stream open or USB/headphone hot-swap preserves 100% of active studio parameters!

### M2.8.2 — Loop- & A–B Region-Aware Offline Post-Take Re-Tuning (`renderNonDestructiveTake`)
- **Real Offline Mix Bug Found (`ChuneDspPipeline.cpp` lines 715–725):**
  - When a singer records a multi-bar vocal take over a **looped instrumental** (either full-track loop or v2.7's **A–B Hook/Verse Section Loop**), the live master recording wraps seamlessly around the loop boundary while recording continues.
  - However, when re-tuning that take afterward in `renderNonDestructiveTake(..., includeBackingTrack = true)`, `offlineBacking` did **not** copy `backingPlayer_.isLooping()` or `backingPlayer_`'s A–B loop region (`loopStartNorm_ .. loopEndNorm_`)! As soon as `offlineBacking` hit `endFrame`, it stopped playing (`isPlaying_ = false`), causing the instrumental beat to **drop out to dead silence** halfway through the re-tuned vocal take!
- **Solution:**
  - Synchronize `offlineBacking.setLooping(backingPlayer_.isLooping())` and any active A–B section loop (`setLoopRegionNormalized`) into `offlineBacking` inside `ChuneDspPipeline::renderNonDestructiveTake`, ensuring post-take re-renders match live looped & A–B section sessions sample-for-sample!

### M2.8.3 — "Apply Live Studio Sliders" Post-Take Re-Tuning & Pure-Kotlin Metadata Engine
- **Studio Workflow Upgrade (`TakesBottomSheet.kt`, `ChuneStudioViewModel.kt`, `TakeRepository.kt`):**
  - Previously, post-take re-tuning only allowed picking a static built-in preset's default parameters or saving a new named custom preset first — singers couldn't dial in exact **Retune Speed (`ms`)**, **Space FX (`%`)**, **Harmony (`%`)**, and **Throat Formant (`st`)** on the live studio sliders and apply that exact live chain directly to a recorded take in one tap!
  - Add a prominent **`APPLY LIVE STUDIO CHAIN`** pill inside `TakesBottomSheet`'s Post Re-Tune strip (`retuneTakeWithLiveStudioChain(take, useStudioKey)`), plus replace `org.json.JSONObject` in `TakeRepository.kt` with a deterministic pure-Kotlin JSON serializer/parser (`TakeMetadataCodec`) so `.meta.json` round-trips identically on both Android devices and JVM unit tests (`testDebugUnitTest`).

### M2.8.4 — Persisted Mic Preamp Trim & Quick Reset Double-Tap Labels
- **Studio Ergonomics (`StudioPreferencesStore.kt`, `ChuneStudioViewModel.kt`, `ChuneStudioScreen.kt`):**
  - Persist `inputTrimDb` (`-12 dB .. +18 dB`) in `StudioPreferencesStore` so singers using a specific USB condenser or headset mic don't lose their gain staging across app restarts, and make all 4 macro slider labels (`RETUNE`, `SPACE FX`, `HARMONY`, `THROAT`) tap-to-reset to the active preset's default!
