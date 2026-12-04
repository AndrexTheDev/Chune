# Chune Motion & Visual FX — Prism Pulse

## Product concept

**Prism Pulse** is Chune's motion language: a quiet, tactile editor where the audio signal appears to refract through the midnight-navy / magenta / silver-lilac brand palette. The signature gesture is the playhead: a crisp silver timing needle inside a soft magenta-to-lilac halo. Track clips remain calm; the currently audible position gains a restrained bloom. Editing actions feel like touching a fader, not triggering a game effect.

This is a visual interaction system, not a promise of new audible DSP. UI glow, crossfades, and transitions must not modify audio or imply that an audio effect is being applied. Audio FX controls remain explicitly labelled and should only animate their visual state in sync with the real DSP parameters.

## Design rules

1. **Signal first.** Motion clarifies play, seek, mode change, selection, and feedback. Never decorate every surface at once.
2. **One signature, one accent.** Use the three-layer playhead (soft lilac bloom, magenta body, fine silver core), but keep inactive clips static and low contrast.
3. **Spring for spatial response; short fade for content replacement.** Use a critically damped, interruptible spring for playhead/press feedback. Use a short fade-through for changing icon/content, avoiding large parallax or long screen travel.
4. **No constant shimmer.** Do not run decorative infinite animations while idle. Playback motion is driven by transport position; interaction motion is driven by state changes.
5. **Performance budget.** Keep audio-driven drawing in Canvas/draw phase; animate only a few scalar properties; avoid per-frame composition/layout work and allocations in draw callbacks.
6. **Accessible and honest.** Keep contrast and labels independent of color/motion. Respect Android's animator duration scale so motion can effectively reduce to a snap, preserve semantic descriptions, and don't use flashing or motion as the only state indicator.
7. **Brand palette only.** Midnight navy / magenta / silver-lilac; no generic rainbow spectrum. Keep warning/clip states distinct and legible.

## Motion tokens (initial)

| Use | Treatment |
| --- | --- |
| Transport playhead | High-damping spring, short tracking lag; position remains sample/timeline truth |
| Play/stop icon | 120–160 ms fade + subtle scale-in |
| Press feedback | Small scale to 0.97, spring back; no bounce |
| Level/macro feedback | Value-driven static glow; no pulsing while idle |
| Editor entry / panel changes | Fade-through or restrained vertical 8–12 dp reveal, 160–220 ms |
| Error / clipping | One brief high-contrast cue and text; never repeated flashing |

These are starting targets, not a mandate to animate every element. Existing Compose animation APIs follow the system animator duration scale; test with animations slowed and disabled.

## Staged implementation

- **Stage 1 (this slice):** document the motion contract; animate the synchronized editor playhead with a damped spring and a layered Prism halo; fade/scale the transport icon between play and stop; give edit buttons restrained press feedback. No new audio DSP and no continuously running glow.
- **Stage 2:** apply fade-through on NORMAL/PRO control-group changes; animate selected clip/fade envelopes and macro value feedback while preserving static readable labels. The mode content now uses a restrained 8–12 dp vertical fade-through; macro value tint follows normalized value over a short 140 ms effect transition.
- **Stage 3:** add audio-reactive meter/FX visuals only where driven by actual telemetry or DSP state; profile on low-end devices and validate reduced-motion/accessibility behavior. The editor now draws static, truthful fade-envelope guides for clips with persisted fade values; they are not audio-reactive and do not suggest unrendered effects. Other reactive FX remain gated on effect-specific telemetry.

## Research notes

- Android's Compose animation guide recommends choosing animation APIs by job and notes that draw-phase / `graphicsLayer`-based animation can avoid extra composition/layout work; it also warns that alpha-only hiding leaves content in composition and potentially accessible. We keep labels and use semantic-preserving content transitions.
- Compose provides `AnimatedContent` for switching content, `AnimatedVisibility` for real visibility changes, springs for interruptible motion, and animation test support. Chune uses these primitives rather than adding a heavyweight animation dependency.
- Material 3 Expressive describes spring tokens with separate spatial and effects behavior. Chune borrows the distinction—spring for movement, quick fade for replacement—while retaining a restrained studio-focused brand rather than adopting bounce-heavy expressive motion wholesale.

References:
- [Android Developers: Quick guide to animations in Compose](https://developer.android.com/develop/ui/compose/animation/quick-guide)
- [Android Developers: Animations in Compose](https://developer.android.com/develop/ui/compose/animation/introduction)
- [Material Design 3: Motion overview](https://m3.material.io/styles/motion/overview/how-it-works)
- [Material Design 3: Motion specifications](https://m3.material.io/styles/motion/overview/specs)
