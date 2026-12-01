# Chune v2.7 — Sample-Accurate Delayed Overdub Sync, Pre-Song Overdub Guard, A–B Section Loop & Branded Neon Video Rasterizer

Building systematically on **Chune v2.6** (`b3c4535`), **Chune v2.7** resolves two subtle sample-timing edge cases in multi-take overdubbing, adds **A–B Hook/Verse Section Looping** on the instrumental deck, and upgrades the **720×1280 Neon Visualizer Video (`.mp4`)** exporter with crisp HUD typography (`CHUNE` + Track Title + Preset + Key Badge) across all YUV420 hardware encoders:

---

## Technical Findings & v2.7 Engineering Milestones

### M2.7.1 — Pre-Song Overdub Guard (`relSec < 0` Hold-Off) & Zero-Click Count-In Overdub Reset
- **Real Timing Bug #1 Found (`ChuneDspPipeline.cpp` lines 526–533 & 606–628):**
  - When a singer punches in a chorus vocal take mid-song at e.g. `backingStartFrame = 1,440,000` (`30.0 s` into an instrumental) and later loads that take as an **Overdub Reference** while starting the song from `0:00` (`relSec = -30.0 s`), `syncOverdubPlayheadToBacking()` clamped `relSec < 0.0` to `overdubPlayer_.seekToFrame(0)` and `setInstrumentalPlaying(true)` immediately called `overdubPlayer_.setPlaying(true)` — causing the `30.0 s` chorus vocal to play **30 seconds early at `0:00`** instead of waiting silently until frame `1,440,000`!
  - Furthermore, in `startRecordingTake(..., syncRestartInstrumental = false)` (mid-song punch-in with an active overdub), line 623 called `overdubPlayer_.seekNormalized(0.0f)` instead of `syncOverdubPlayheadToBacking()`, breaking mid-song overdub punch-in alignment when `countInBeats == 0`!
- **Solution:**
  - Support signed `preDelayFrames_` (or `playheadFrames_ < 0.0` silent pre-roll frames!) directly inside `BackingTrackPlayer`: when `seekToSignedFrame(int64_t signedFrame)` receives a negative frame index (e.g. `-1,440,000`), `BackingTrackPlayer::mixIntoStereo` advances `pos += step` silently while `pos < 0.0` and seamlessly starts sample-accurate audio output on the **exact sub-sample frame** `pos >= 0.0`!
  - Replace the hardcoded `overdubPlayer_.seekNormalized(0.0f)` in `startRecordingTake` with `syncOverdubPlayheadToBacking()` across both `countInBeats > 0` and `countInBeats == 0` paths!

### M2.7.2 — A–B Section Loop (`setLoopRegionNormalized(start01, end01)`) for Hook & Verse Practice
- **Studio Workflow Need:** Singers practicing or layering harmonies on an 8-bar chorus (`0:45 – 1:02`) previously had to manually tap-seek back every 17 seconds because `Loop` only wrapped the entire 3-minute song (`0.0 .. 1.0`).
- **Solution:**
  - Add lock-free `setLoopRegionNormalized(float start01, float end01)` & `clearLoopRegion()` to `BackingTrackPlayer`, `ChuneDspPipeline` (keeping `overdubPlayer_` sample-accurately re-synced whenever `backingPlayer_` wraps around an A–B loop boundary!), JNI, and `NativeAudioBridge`.
  - Add clean **`A`** / **`B`** loop-marker pills in `BackingTrackDeck` (highlighted directly on the waveform in Neon Green!) so singers can lock an `A–B` chorus loop in 2 taps and clear it in 1 tap.

### M2.7.3 — Zero-GC 5×7 Pixel-Font HUD Rasterizer & NV21/I420 Chroma Fix in `TakeExporter.kt`
- **Real Video Bug Found (`TakeExporter.kt` lines 257–260 & 504–510):**
  1. `presetBadge` and `keyBadge` passed into `exportNeonVisualizerMp4` were never rendered (`if (presetBadge.isEmpty() && keyBadge.isEmpty()) Unit`), leaving exported TikTok/Reels `.mp4` videos without track title, preset, or musical key!
  2. `fillFallbackNeonNv12` drew only monochrome grey (`U=128, V=128`) without Neon Green / Cyber Yellow chroma.
- **Solution:**
  - Implement a tiny deterministic **5×7 Uppercase Studio Pixel-Font Rasterizer** directly in YUV420 (`renderYuvTextCentered`) — zero Android `Bitmap`/`Canvas` allocations, zero thread/Looper requirements — rendering **`CHUNE STUDIO`**, the **Take Title**, and **`PRESET • KEY BADGE`** in crisp **Neon Green (`#00E676`)** & **Cyber Yellow (`#FFD600`)** on both `Image` (`YUV_420_888`) and fallback `NV12` paths!
