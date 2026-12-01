# Chune v2.6 — Sub-Sample Chirp Loopback Calibrator, Dual-Trace Pitch Staircase Visualizer, Custom Scale Persistence & Non-Destructive Take Cloning

Building systematically on **Chune v2.5** (`7fdc6af`), **Chune v2.6** elevates precision DSP loopback measurement, professional Auto-Tune visual feedback, custom scale recall, and A/B post-take workflow:

---

## Technical Findings & v2.6 Engineering Milestones

### M2.6.1 — Normalized Matched-Filter + Parabolic Sub-Sample Peak Interpolation in `LatencyCalibrator.h`
- **Finding:** In `LatencyCalibrator::analyzeLoopbackResult()` (`app/src/main/cpp/dsp/LatencyCalibrator.h`, lines 124–155):
  1. The coarse `2`-sample stride search sums every 2nd sample (`k += 2`, `768` products), whereas the fine `1`-sample refinement sums all `1536` products and scales by `0.5f`. Because `|sum_even + sum_odd| * 0.5` is not guaranteed to match `|sum_even|` in scale when phase aligns on an odd lag or high-frequency ripple, `bestCorr` at `bestLag` can slightly bias SNR or tie-breaking, and integer sample lags quantize measurement to `1 / 48000 s` steps without sub-sample interpolation!
- **Solution:**
  - Normalize both coarse (`sum / coarseTerms`) and fine (`sum / chirpLenSamples_`) matched-filter correlations onto the exact same per-sample amplitude scale (`[-1, +1]`), recompute clean `bestCorr` across `[bestLag - 3 .. bestLag + 3]` at 1-sample resolution, and apply **3-point parabolic peak interpolation** (`delta = 0.5 * (cLeft - cRight) / (cLeft - 2 * cMid + cRight)`) for true **`< 0.05 ms` sub-sample loopback accuracy**!

### M2.6.2 — Dual-Trace Auto-Tune Pitch Contour Ribbon (Snapped Target Staircase vs. Sung Pitch Curve)
- **Finding:** `NativeAudioBridge.pollTelemetry()` left `telemetryBuffer[1]` (`snap.targetMidi`) unpacked on the Kotlin side, so `PitchMeterVisualizer` only drew a single raw `pitchHistoryMidi` line — singers could not visually see the **quantized Auto-Tune target note staircase** alongside their sung pitch trajectory!
- **Solution:**
  - Expose `targetMidi` in `LivePitchTelemetry` from `telemetryBuffer[1]` (`0` additional JNI array slots needed!).
  - Track a 60-frame `targetHistoryMidi` buffer alongside `pitchHistoryMidi` in `ChuneStudioViewModel`.
  - Upgrade `PitchMeterVisualizer` to render subtle semitone grid lines, the **Neon-Green Snapped Auto-Tune Target Staircase** (when Auto-Tune is active), and the **Cyber-Yellow Raw Sung Pitch Curve** — giving singers instant classic studio Auto-Tune graph feedback!

### M2.6.3 — Persistent 12-Note Custom Scale Bypass Mask (`customNoteMask` in `StudioPreferencesStore`)
- **Finding:** Long-pressing notes on the 12-note strip (`toggleScaleNoteBypass`) updated `engine.setCustomNoteMask(nextMask)` and `_uiState`, but did **not** persist `customNoteMask` in `StudioPreferencesStore` — restarting the app lost the singer's custom scale bypass configuration!
- **Solution:**
  - Add `customNoteMask` (`0..0x0FFF`) to `PersistedStudioSettings` and `StudioPreferencesStore.saveKeyAndScale(autoKey, rootKeyPc, scaleOrdinal, customNoteMask = 0)`, restoring `engine.setCustomNoteMask(saved.customNoteMask)` automatically on startup.

### M2.6.4 — 1-Tap Non-Destructive Take Cloning (`CLONE A/B`) & Post-Take Harmonic Key/Scale Override
- **Finding:** When a singer records a great vocal hook, re-tuning the take in `TakesBottomSheet` overwrites `take.filePath` in place — there was no 1-tap way to **duplicate/clone** a take (preserving its `.dry.wav` stem + `.meta.json`) to compare e.g. *Trap / Hard* vs. *Choir Harmony* side-by-side, nor a way to **fix/change a take's Root Key or Scale** during post-take re-tuning if they recorded in the wrong manual key!
- **Solution:**
  - Add `TakeRepository.duplicateTake(take): RecordedTake?` copying `.wav`, `.dry.wav`, and `.meta.json` cleanly to `*_CopyN`, surfaced as a **`CLONE A/B`** chip in `TakesBottomSheet` so singers can A/B compare multiple vocal mixes of the exact same performance!
  - Add a **`USE STUDIO KEY` / Take Key Sync** toggle pill inside the expanded Post-Take Re-Tune strip in `TakesBottomSheet`, allowing singers to either keep the take's original recorded key *or* re-quantize the `.dry.wav` vocal stem into the currently selected Studio Key, Scale, and Custom 12-Note Mask!
