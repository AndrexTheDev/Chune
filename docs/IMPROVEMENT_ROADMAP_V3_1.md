# Chune v3.1 — Multi-Channel USB & Sub-Chunk Acoustic Chirp Calibration, Verified Loopback Persistence & Instant Dry/Wet Vocal Preview

Building systematically on **Chune v3.0** (`cf239b7`), **Chune v3.1** eliminates two real hardware-level calibration edge cases for multi-channel USB audio interfaces and quiet/failed acoustic loopbacks, while adding **1-tap Dry vs. Tuned A/B Preview** directly inside `TakesBottomSheet`:

---

## Technical Findings & v3.1 Engineering Milestones

### M3.1.1 — Multi-Channel USB Interface (Input 2) & Sub-Chunk Chirp Calibration (`ChuneDspPipeline.cpp`)
- **Two Real Hardware Edge Cases Found (`ChuneDspPipeline.cpp` lines 219–229):**
  1. **USB Interface Channel 2 Blindness:** During normal live singing (lines 256–263), `ChuneDspPipeline::processFullDuplex` smartly auto-selects Channel 1 (`ch0`), Channel 2 (`ch1`), or stereo average (`0.5 * (ch0 + ch1)`) so singers plugging an XLR condenser mic into **Input 2** of a Focusrite Scarlett 2i2, Steinberg UR22C, or Audient EVO 4 are captured cleanly. **However**, inside the `latencyCalibrator_.isActive()` branch (line 222), Chune hardcoded `micInput[i * inputChannels]` (**Channel 1 only**)! A singer plugged into Input 2 got pure silence (`0.0f`) during chirp calibration!
  2. **Large-Buffer Sub-Chunk Truncation:** When `numOutputFrames > maxBlockFrames_` (e.g., USB host burst fallback), `monoCount` clamped at `maxBlockFrames_` while `latencyCalibrator_.processCallback` stepped `numOutputFrames` in a single pass — zeroing out any input samples beyond `maxBlockFrames_`.
- **Solution:**
  - Process `latencyCalibrator_.isActive()` in clean `chunkFrames <= maxBlockFrames_` sub-blocks (matching the main full-duplex loop) AND apply the exact same multi-channel `ch0` vs. `ch1` dominance detector so XLR mics plugged into **either Input 1 or Input 2** of any 2-in/2-out USB audio interface calibrate accurately on the first try!

### M3.1.2 — Verified Chirp Calibration Persistence (`hasValidChirpCalibration` Telemetry Guard)
- **Subtle Persistence Bug Found (`ChuneStudioViewModel.kt` lines 1487–1505 & `jni_bridge.cpp`):**
  - Previously, when the `1.15 s` chirp sweep ended (`wasCalibratingInTelemetry && !snap.isCalibratingLatency`), `ChuneStudioViewModel` unconditionally read `snap.roundTripCompMs` and saved it into `DataStore` (`preferencesStore.saveCalibratedDeviceLatency(sig, measuredMs)`) with a `"Calibrated round-trip sync: X ms saved"` banner — **even if the user forgot to hold their headphones near the microphone and `latencyCalibrator_.hasResult()` / `getConfidence() >= 0.25f` was `false`** (which merely fell back to the uncalibrated AAudio stream estimate)!
- **Solution:**
  - Expose `hasValidCalibrationResult()` (`hasCalibrationResult() && getCalibrationConfidence() >= 0.25f`) in telemetry slot `[31]` (`calibrationSucceeded: Boolean`).
  - Only persist to `DataStore` when `snap.calibrationSucceeded` is `true`; if `false` (headphones held too far / room too noisy), leave `DataStore` untouched and display an actionable studio guidance banner: *"Calibration signal too quiet — hold headphones closer to the mic and retry."*

### M3.1.3 — 1-Tap `PLAY DRY` vs. Tuned Master A/B Vocal Preview (`TakesBottomSheet` & `TakeRepository`)
- **Instant A/B Audition Workflow:**
  - Every recorded take in Chune already stores both the tuned `Master.wav` and the raw conditioned `.dry.wav` stem — yet singers previously had no way to audition their raw `.dry.wav` vocal inside `TakesBottomSheet` to hear *how much* Chune's Auto-Tune + Formant + Harmony chain transformed their voice (or to check whether a take needs `NR CLEAN` before re-rendering)!
  - Add 1-tap **`PLAY DRY` / `STOP DRY`** A/B preview support in `TakeRepository`, `ChuneStudioViewModel`, and `TakesBottomSheet` so singers can toggle seamlessly between the Tuned Master (Play button) and Dry Vocal Stem (`PLAY DRY` chip) at any time!
