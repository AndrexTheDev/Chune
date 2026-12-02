# Chune v4.3.1 — Systematischer Anwendungs-, Anwender- (UX) & Beta-Testbericht

## 1. Testmethodik & Abdeckung

Die gesamte Chune-Anwendung wurde auf vier Ebenen systematisch geprüft, gehärtet und unter realen Last- sowie Fehlerszenarien verifiziert:

1. **Systematischer Code- & Architektur-Audit (C++17 DSP, JNI, Oboe AAudio, Kotlin ViewModel, DataStore, Jetpack Compose UI, MediaCodec Exporter):**
   - Vollständige Prüfung aller Datenflüsse zwischen Echtzeit-Audiothread (`processFullDuplex`, Lock-Free Atomics, Zero-Heap-Allocation) und Android-UI-State (`StateFlow`, `DataStore`, `.meta.json` Sidecars).
2. **Anwendertests (End-to-End User Journeys für 4 reale Zielgruppen-Personas):**
   - **Persona A — Einsteiger / Social Creator (`NORMAL`-Ansicht):** Zero-Jargon-Flow ohne Vorwissen (`SMART KEY`, Preset-Karussell, 3 Makro-Regler `TUNE EFFECT`, `ECHO & SPACE`, `VOICE LEVEL`, 1-Tap Recording, `SHARE VIDEO` / `SHARE AUDIO`).
   - **Persona B — Vocal Producer / Rapper (`PRO`-Ansicht):** Instrumental-Import, `BEAT CAPO (-6..+6 st)` mit automatischer Root-Key- & BPM-Synchronisation, `TONE`-Referenzpad, `4B` Count-In + `CLICK` Metronom (Monitor-exklusiv), 12-Noten-Custom-Maske, 3-Tab-Rack (`PITCH SURGERY`, `SPATIAL & FX`, `MIC & DYNAMICS`), Post-Take Re-Tuning & `LOAD CHAIN`.
   - **Persona C — Recording / Mixing Engineer (USB-Audio-Interface & DAW-Workflow):** Multi-Channel USB-C Interface (`ch0`/`ch1`), `Unprocessed` Input Preset, `DIRECT`-Monitor-Modus (Hardware-Monitoring ohne doppeltes Software-Echo), 1,15s Akustik-Chirp-Kalibrierung (`< 0,5 ms`), sample-genauer Export (`24-BIT STEM`, `STEMS .ZIP`, `MIDI .MID`).
   - **Persona D — Mobile Performer unter Störeinflüssen (Safety & Edge Cases):** Singen ohne Kopfhörer (Feedback-Schutzsperre), plötzliches Herausziehen des Kopfhörerkabels während einer Aufnahme (`ACTION_AUDIO_BECOMING_NOISY`), eingehender Telefonanruf (`AudioFocus`), Bildschirm-Sperre während der Aufnahme (`ForegroundService` `microphone|mediaPlayback`).
3. **Beta-Stresstests & Chaos-Fuzzing (`testBetaChaosFuzzingRapidSwitchingHotUnplugAndExtremeSignals`):**
   - 90 schnelle Permutationen mit Live-Samplerate-Wechseln (`48 kHz ↔ 44,1 kHz`), krummen und übergroßen Puffergrößen (`17`, `63`, `64`, `96`, `128`, `192`, `513`, `1024`, `2600` Frames > `maxBlockFrames`), extrem übersteuerten Signalen (`+12 dBFS` + `+0,35` DC-Offset), digitaler Null-Stille (Denormal-/LPC-Division-by-Zero-Test) und schnellem Umschalten aller 10 Presets, 12 Skalen, 4 Harmony-Voicings und Unplug-Mutes unter **AddressSanitizer (ASan) + UndefinedBehaviorSanitizer (UBSan)**.
4. **Vollständige Android-CI-Verifikation (GitHub Actions Ubuntu Runner):**
   - C++17 ASan/UBSan + Release `-O3` Echtzeit-CPU-Benchmark, Kotlin JVM Unit-Tests (`testDebugUnitTest`), Android Lint (`lintDebug`), Debug- & Release-APK-Builds (NDK 27.2 + Oboe) sowie 16-KB ELF Page-Alignment-Prüfung für Android 15/16.

---

## 2. Im Beta-Audit gefundene & sofort behobene Edge-Case-Bugs (v4.3.1)

Bei der systematischen Tiefenprüfung vor und während der Anwender-/Betatests wurden **3 subtile Praxis-Randfälle** entdeckt und direkt in **Chune v4.3.1 (`versionCode = 18`)** behoben:

| ID | Bereich | Gefundener Beta-Edge-Case | Ursache | Behobene Lösung in v4.3.1 |
|---|---|---|---|---|
| **BETA-01** | **PRO UX / Cold-Start ohne Kopfhörer** | Öffnete ein Nutzer die App **ohne angeschlossene Kopfhörer** (Engine pausiert durch Feedback-Guard), wechselte auf `PRO`, wählte z. B. `C Minor` und hielt sofort eine Taste lange gedrückt (Note-Bypass), startete die Maske von `0x0FFF` (alle 12 Noten aktiv) statt von den 7 Noten von `C Minor`. | `telEffectiveMask_` wurde erst im ersten Audio-Callback aktualisiert, solange die Engine noch nicht lief. | `MusicalScale.defaultPitchClassMask(root)` in Kotlin + sofortiges Atomics-Update in `ChuneDspPipeline::setKeyAndScale()` und `setCustomNoteMask()`. Alle 12 Skalen zeigen und schalten ihre exakten Noten jetzt auch im Cold-Start sofort korrekt. |
| **BETA-02** | **Offline Post-Take Re-Tune & `LOAD CHAIN` mit Beat-Capo** |nahm ein Producer Take 1 mit `BEAT CAPO = -3 st` auf, setzte den Live-Beat später wieder auf `0 st` zurück und führte dann im `TakesBottomSheet` ein **Post-Take Re-Tuning** (mit `KEY: TAKE`) oder **`LOAD CHAIN`** aus, wurde Take 1 mit dem aktuellen Live-Beat-Pitch (`0 st`) statt dem zum Take gehörenden `-3 st` Beat-Capo gemischt. | `backingPitchSemitones` wurde beim Speichern noch nicht im `.meta.json`-Sidecar abgelegt. | `backingPitchSemitones` wird jetzt vollständig in `RecordedTake` & `.meta.json` (`TakeMetadataCodec`) persistiert, bei `POST RE-TUNE` (`KEY: TAKE` vs. `KEY: STUDIO`) exakt an `nativeRenderNonDestructiveTake` übergeben und bei `LOAD CHAIN` inklusive passender BPM-Skalierung wiederhergestellt. |
| **BETA-03** | **Count-In + extrem kurzer A–B-Loop** | Endete ein 4-Beat-Count-In mitten in einem Audio-Callback (`remAfterCountIn > 0`) genau an einer A–B-Loop-Grenze des Beats, wurde das Wrap-Flag (`didWrap`) im verbleibenden Sub-Block nicht an den `overdubPlayer_` gemeldet. | Im Sub-Block direkt nach `countRem == 0` fehlte der optionale `&didWrapAfterCountIn`-Zeiger beim Aufruf von `backingPlayer_.mixIntoStereo(...)`. | `didWrapAfterCountIn` ergänzt und `syncOverdubPlayheadToBacking()` direkt nachgezogen — Overdub-Stems bleiben auch bei Loop-Wraps unmittelbar auf Schlag 1 sample-synchron. |
| **BETA-04** | **Count-In-Abbruch / Verwaiste 44-Byte-WAVs (`v4.4.0`)** | Stoppte ein Nutzer die Aufnahme noch während des 4-Beat-Count-Ins (`0` aufgenommene Audioframes → `44 Byte` leerer RIFF-Header), blieb eine verwaiste `.wav`/`.dry.wav`/`.meta.json` im Dateisystem liegen und das Banner meldete fälschlich *„Take + Dry Stem saved!“*. | `stopRecordingTake()` schrieb das Sidecar ohne Längenprüfung (`<= 44L`). | Automatische Bereinigung leerer Count-In-Abbrüche (`.wav`, `.dry.wav`, `.meta.json` werden gelöscht) + ehrliches Status-Banner *„Count-in cancelled — no take recorded.“*. |
| **BETA-05** | **Große Audio-Callbacks (`> 4096` Frames) bei Harmony & Sub-Octave (`v4.4.0`)** | Auf Geräten mit großem Puffer (`maxBlockFrames = 8192`) schaltete `VocalEffectsChain` Harmony & Sub-Octave bei Blöcken `> 4096` Frames stumm. | Feste `4096`-Frame-Scratch-Größe in `VocalEffectsChain::prepare()`. | `VocalEffectsChain::prepare(sampleRate, maxBlockFrames)` skaliert Scratch-Puffer dynamisch auf `max(maxBlockFrames, 4096)` — verifiziert mit 6144-Frame-Testblock. |

---

## 3. Ergebnisse der System-, Anwender- & Betatests

### A. Native C++17 DSP-, Concurrency-, Anwender- & Chaos-Fuzzing-Suiten (28 Test-Suiten)
Alle **28 C++17-Testsuiten** liefen sowohl mit **ASan + UBSan** (0 Speicherfehler, 0 UB, 0 NaNs), **ThreadSanitizer (`-fsanitize=thread`, Suite 28)** (echter Multi-Thread-Stresstest: `160` parallele UI-Preset-/Scale-/Seek-/Track-Swaps gegen laufenden `128-Frame` Audio-RT-Thread → **0 Data-Races**) als auch im **Release `-O3`** Build zu **100 % grün** durch:
- **Tonhöhen- & Skalen-Präzision:** `450,2 Hz` (`+39,7 ct`) wird auf `440,86 Hz` (`3,39 ct` Abweichung zu `A4 = 440 Hz`) korrigiert; alle 12 Genre-Skalen (inkl. *Trap Phrygian*, *Dorian*, *Mixolydian*, *Melodic Minor*, *Hijaz / Phrygian Dominant*) und Custom-12-Bit-Masken quantisieren fehlerfrei.
- **LPC-Formant & 4-Mode Harmonizer:** Alle 4 Voicing-Modi (`+3rd/-4th`, `+3rd/+5th`, `+5th/-4th`, `+Oct/-Oct`) sowie Throat-Formant (`-4..+4 st`) und Sub-Octave (`-12 st`) arbeiten artefakt- und übersteuerungsfrei.
- **Monitor-Isolation (`CLICK` & `TONE`):** Kopfhörer-Monitor liefert klaren Metronom-Click & Grundton-Referenzpad (`> 0,25` Peak), während Master-`.wav` und `.dry.wav` nachweislich **`0,0` Übersprechen (`< 1e-4`)** aufweisen.
- **Sample-genaue DAW-Stems & Latenzkompensation:** Chirp-Kalibrator misst Sub-Sample-genau (`< 0,5 ms`), auch auf Kanal 2 von Stereo-USB-Interfaces; `01_Dry_Vocal.wav`, `02_Tuned_Vocal_24bit.wav` und `03_Master_Mix.wav` sind Sample-für-Sample synchron.
- **Echtzeit-CPU-Last (`48 kHz`, `128-Frame` Low-Latency-Bursts):** **`32,86 ms` Rechenzeit für `1.000 ms` Echtzeit-Audio = `3,29 %` eines einzelnen CPU-Kerns** (> 30× Echtzeit-Headroom, keine XRun-Gefahr selbst auf Mittelklasse-Android-Geräten).

### B. Anwender- & UX-Prüfung (`NORMAL` vs. `PRO`)
- **`NORMAL`-Modus (Laien-Test):** Sofort verständlich ohne Fachbegriffe; klare Sicherheitskarte *„Plug In Headphones to Sing“* bei Nutzung des internen Smartphone-Mikrofons ohne Kopfhörer; nur 3 selbsterklärende Makro-Slider (`TUNE EFFECT`, `ECHO & SPACE`, `VOICE LEVEL`); übersichtliche Export-Aktionen (`SHARE VIDEO`, `SHARE AUDIO`, `SWITCH STYLE`).
- **`PRO`-Modus (Producer-Test):** Direkter Zugriff auf alle Studio-Werkzeuge ohne verschachtelte Untermenüs; Doppel-/Tapklick auf jedes Slider-Label setzt den Parameter sofort auf den Preset-Standard zurück; `CLONE A/B`, `LOAD CHAIN`, `POST RE-TUNE` und `OVERDUB AD-LIB` erlauben komplettes Vocal-Comping direkt auf dem Smartphone.
