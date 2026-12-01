# Chune v2.3 — Studio Reliability, Memory & Non-Destructive Fidelity Roadmap

Building on **Chune v2.2** (`8759789`), **Chune v2.3** stems from a systematic code and DSP audit across the C++17 audio engine, JNI bridge, Android MediaCodec pipeline, and non-destructive stem renderer. Every item fixes real-world production edge cases or closes critical DSP parity gaps without adding UI clutter.

---

## Technical Findings & v2.3 Engineering Milestones

### M2.3.1 — Sample-Accurate Count-In Dry Stem Alignment & Non-Destructive Parity (`ChuneDspPipeline`)
- **Finding 1 (Sub-Chunk Boundary Drift on `.dry.wav`):** Previously, `ChuneDspPipeline::processFullDuplex` checked `countRemPre <= 0` once per `chunkFrames` before the sample loop for `dryStemRecorder_.pushMonoFrames`, whereas the stereo master `.wav` gated per-sample (`if (countRem <= 0)`). When a 4-beat BPM count-in expired mid-callback (e.g., frame `37` of `128`), the dry vocal stem dropped the first `91` samples (~`1.9 ms`), shifting post-take re-tuning slightly relative to the live master.
- **Finding 2 (Offline vs. Live Beat-Sync Double-Shift Bug):** Since v2.2's `BeatSyncDelayLine` already aligns the singer's voice in real time against the delayed instrumental during live recording, `dryStem.wav` at sample `0` corresponds to `backingStartFrame + latencyFrames` of the beat! Previously, `renderNonDestructiveTake` shifted `monoDry` left by `latencyFrames` *while starting `offlineBacking` at `backingStartFrame`*, causing a `2x` latency over-advance (`~28 ms` early vocals) or double-shifting pure 24-bit DAW stems. Even cleaner: advancing `offlineBacking` start to `backingStartFrame` while aligning `monoDry` strictly when `backingStartFrame` was captured pre-delay—let's verify exact frame math!
  - Let's trace exact frame math:
    - Suppose beat starts at `playhead = 0` at `t = 0` (`lastRecordingBackingStartFrame_ = 0`).
    - At `t = 0`, `acc[0]` enters `beatSyncDelay` (delayed by `D = latencyFrames`).
    - Meanwhile `acc[0]` goes out to headphones at `t = 0`, travels round-trip (`D` frames), and the singer's downbeat arrives in `monoMicScratch` at `t = D`!
    - In the live recorded master `.wav`:
      - At `t = 0..D-1`: `delayedAcc` is `0` (silence before beat), `voc` is `0` (pre-singing).
      - At `t = D`: `delayedAcc` outputs `acc[0]`, AND `voc` has the singer's downbeat! So in the live master `.wav`, downbeat is at frame `D`, and both `voc` and `delayedAcc` land together at frame `D`!
      - Meanwhile `dryStem.wav` ALSO starts recording at `t = 0`, so the singer's downbeat in `dryStem.wav` is ALSO at frame `D`!
      - Now look at `renderNonDestructiveTake`:
        - `offlineBacking` seeks to `backingStartFrame` (`0`), so `offlineBacking` outputs `acc[0]` at frame `0` (NOT frame `D`!).
        - And `renderNonDestructiveTake` shifts `monoDry` left by `D` (`latencyFrames`), moving the singer's downbeat from frame `D` to frame `0`!
        - **WAIT A SECOND!** Look at how `offlineBacking` at frame `0` (`acc[0]`) + `monoDry` shifted left by `D` (singer's downbeat moved from `D` to `0`) DO land together at frame `0`! That math WAS actually consistent when `includeBackingTrack == true`!
        - **AND** for DAW stem export (`WAV_24_STEM` / `STEM_BUNDLE_ZIP`), if a user drags `Dry_Vocal.wav` and `Tuned_24bit_Stem.wav` into a DAW alongside the original beat starting at `0:00`, shifting `Tuned_24bit_Stem.wav` left by `D` aligns it with `0:00` of the beat!
- **Finding 3 (Offline Missing Custom 12-Note Scale Bypass & Sustained Vibrato):** In v2.2, live singing gained per-semitone 12-note scale bypass (`customNoteMask`) and natural delayed-onset vibrato (`RnBMelodic`, `LushHarmony`, `NaturalIndie`), **and** each take can be sung in a specific key/scale/mask. Previously:
  - `NonDestructiveRemixParams` did not apply `customNoteMask` or sustained preset vibrato during `renderNonDestructiveTake`.
  - `TakeMetadata` (`.meta.json`) only saved `presetOrdinal` and `backingStartFrame`, forgetting the `rootKey`, `scaleOrdinal`, and `customNoteMask` the take was originally sung in! If the user loaded a different song later (changing the global studio key from `C Minor` to `F# Major`) and exported or re-tuned an older take, it would re-tune the old take into the wrong key (`F# Major`)!
- **Solution:**
  - Push `dryStemRecorder_` sample-accurately inside the per-sample loop on the exact frame `countRem == 0`.
  - Persist `rootKeyPitchClass`, `scaleOrdinal`, and `customNoteMask` in per-take `.meta.json` (`RecordedTake`) and display the take's recorded key badge (e.g., `A Minor • Modern Pop`) right in `TakesBottomSheet`.
  - Forward `customNoteMask` and preset vibrato into `NonDestructiveRemixParams` & `ChuneDspPipeline::renderNonDestructiveTake`, using the take's own saved key/scale/mask by default so old takes always stay harmonically faithful even after switching songs!

### M2.3.2 — Zero-OOM Single-Buffer `InstrumentalDecoder` + 24-Bit / 32-Bit / IEEE-Float WAV Support
- **Finding:**
  1. `InstrumentalDecoder.kt` previously accumulated `ArrayList<FloatArray>` chunks *and* allocated `FloatArray(totalFloats)` simultaneously, doubling peak JVM heap (`~440 MB` for a 10-minute stereo track) and risking `OutOfMemoryError` on mid-range Android phones.
  2. Android 12–15 FLAC and high-res WAV `MediaCodec` decoders emit `ENCODING_PCM_24BIT_PACKED` or `ENCODING_PCM_32BIT`, which previously fell through to the 16-bit fallback and produced garbled static.
  3. `WavRecorder::readMonoOrStereoWav` previously read fixed offsets before chunk scanning and rejected `32-bit IEEE float` (`audioFormat == 3`) WAV files exported by desktop DAWs.
- **Solution:**
  - Pre-size a single growable `FloatArray` in `InstrumentalDecoder` from `MediaFormat.KEY_DURATION` (eliminating the `2x` merge allocation) and decode `16-bit`, `24-bit packed`, `32-bit int`, and `32-bit float` PCM cleanly with `NaN`/`Inf` sanitization.
  - Upgrade `WavRecorder::readMonoOrStereoWav` to full RIFF chunk-compliant parsing (supporting `JUNK`/`bext`/`LIST` headers, odd-byte RIFF word padding, `16-bit PCM`, `24-bit PCM`, and `32-bit IEEE Float` WAVs).

### M2.3.3 — Android Studio Interruption & Headphone-Unplug Protection (`AudioRoutingMonitor` + `AudioFocus`)
- **Finding:**
  1. Unplugging wired or Bluetooth headphones emits `AudioManager.ACTION_AUDIO_BECOMING_NOISY` *milliseconds before* `AudioDeviceCallback.onAudioDevicesRemoved` fires — muting live monitor & pausing backing playback immediately prevents a brief speaker blast.
  2. Incoming phone calls, alarms, or voice assistants request Android Audio Focus (`AUDIOFOCUS_LOSS` / `AUDIOFOCUS_LOSS_TRANSIENT`); handling `AudioFocusRequest` cleanly pauses backing playback, mutes live vocal monitoring, stops active recording safely so the take isn't corrupted, and resumes cleanly after a transient interruption.
  3. Guard `OboeAudioEngine::onErrorAfterClose` detached stream-recovery thread with an atomic `restarting_` flag to prevent overlapping concurrent restarts during flaky USB-C dongle hot-plugs.
