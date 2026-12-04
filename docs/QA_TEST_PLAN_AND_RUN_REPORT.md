# Chune — systematischer Test-, Beta- und Endnutzertestbericht

**Stand:** 2026-11-30 (UTC)  
**Geprüfter Branch/Commit:** `arena/dcea2b06-chune` / `feef357` (`test(editor): cover stereo backing mix and muted clips`)
**PR:** #41  
**Zweck:** Nachvollziehbar trennen, was automatisiert ausgeführt und bestanden wurde, was nur simuliert ist und was echte Geräte bzw. externe Testpersonen erfordert.

> **Wichtige Evidenzgrenze:** In dieser Sandbox stehen weder Android/JDK/SDK/ADB noch ein angeschlossenes Telefon oder echte Testpersonen zur Verfügung. Daher sind die unten als „nicht ausgeführt“ markierten Geräte-, Beta- und Endnutzertests nicht bestanden, sondern offen. Frühere Projekttexte, die Persona- oder Beta-Szenarien als reale Feldtests darstellen, sind nicht durch Ausführungsnachweise in diesem Lauf belegt. Die automatisierte C++-User-Journey ist eine deterministische Simulation, kein Nutzertest.

## 1. Ausgeführte Tests und Ergebnisse

| ID | Ebene | Ausführung / Evidenz | Ergebnis |
|---|---|---|---|
| AUTO-01 | Native DSP, ASan + UBSan | Lokaler `./scripts/run_dsp_tests.sh`-Lauf auf Vorgänger `42e6273`; C++ CI Run `47303575891` auf Feature-Commit `f7b6656` | **PASS**; lokaler Lauf 33 registrierte C++-Testfunktionen; C++ CI auf `f7b6656` erfolgreich |
| AUTO-02 | Native Concurrency, TSan | Lokaler Runner auf `42e6273`, eigener `-fsanitize=thread` Build | **PASS**; keine gemeldete Race im getesteten Host-Lauf. Aktueller Commit wurde zusätzlich durch C++ CI getestet |
| AUTO-03 | Native Optimized / Benchmark | Lokaler Runner auf `42e6273`, `-O3 -DNDEBUG` | **PASS**; `33.3635 ms` je simuliertem Audiostrom von 1 s (Host-only; keine Android-Gerätemessung) |
| AUTO-04 | Editor JVM-Regressionen | GitHub Actions Run `47310573271` für `feef357`: Kotlin JVM-Testschritt erfolgreich; Gesamtjob läuft bei letzter Abfrage noch | **JVM PASS**; 33 JVM-Testmethoden einschließlich PCM24 Vocal-/Backing-Mixdown und Stereo-/Muted-Clip-Test. Lint und APK-Build/Packaging noch ausstehend |
| AUTO-05 | Android Lint | GitHub Actions Run `47303575891` | **PASS** |
| AUTO-06 | Android Debug/Release Build | GitHub Actions Run `47303575891` | **PASS**; beide APK-Varianten assembliert |
| AUTO-07 | JNI / 16-KB ELF Alignment | GitHub Actions Run `47303575891`, Schritt „Verify APK Native JNI Libraries & 16KB ELF Alignment“ | **PASS** |
| AUTO-08 | Native CI | GitHub Actions Run `47303575891` | **PASS** |
| AUTO-09 | Shell-/Python-Statikchecks | `bash -n scripts/run_dsp_tests.sh scripts/setup_android_toolchain.sh`; `python3 -m py_compile scripts/verify_apk_alignment.py`; `git diff --check` | **PASS** |
| AUTO-10 | Lokaler Android-Toolchain-Check | `java`, `cmake`, `ninja`, `adb` nicht im PATH; nur `g++` vorhanden | **Eingeschränkt**; lokales JVM/Android-/Geräte-Testing nicht möglich |

Die lokale native Suite meldete außerdem als einzelne DSP-Messpunkte: korrigierter Testton `450.2 Hz → 440.862 Hz` (3.39017 cents Abstand zu A4), ASan-Lauf für den End-to-End-Block `342.509 ms` pro 1 s simuliertem Audio und TSan-Lauf `1549.34 ms`. Sanitizer-Zeiten sind nicht als Echtzeit-Latenzwerte zu interpretieren.

## 2. Abgedeckte automatische Szenarien

### Native C++ (33 registrierte Testfunktionen)
- Pitch/YIN, FFT-/Subharmonic-Pitch-Tracking, Skalenquantisierung, Retune und Auto-Key.
- Mikrofonprofile/Sampleraten, De-Esser, Bark-Denoiser, Gate, LPC/Formant, PSOLA und Harmonien.
- E2E-Auto-Tune, Presets, BPM, nicht-destruktive Takes, Chirp-/Subsample-Latenzkalibrierung.
- Count-In, Delay-Line, Custom Note Mask, Vibrato, WAV-Parsing, Dry-Stem-Samplesynchronität, Overdub, A–B-Loop, Hardware-Reprepare und Direct-Monitoring.
- MIDI, Beat-Capo, Metronom-/Referenzton-Isolation, neuere Dynamics/FX und Stereo-Width.
- Simulierte NORMAL-/PRO-Journey, Chaos-Fuzzing mit extremen Signalen/Blockgrößen und parallele Steuerung gegen den Audio-Callback.

### Kotlin/JVM (33 `@Test`-Methoden in `StudioModelsTest.kt`)
Die Datei deckt u. a. Editor-Split/Trim-/Frame-Mapping, synchronisierte Preview-Offsets, unveränderte Source-Dateien, lineare Fade-Grenzen, PCM24-WAV-Header/Samples einschließlich negativem Full-Scale-Sample, PCM16-Sättigung, Vocal-plus-Instrumental-PCM24-Mixdown, Stereo-Kanaltrennung und stummgeschaltete Clip-Behandlung, Undo/Redo, Beat-Lock, WAV-Peaks, Metadaten, Presets, MIDI und Safety-Regeln ab. Die ursprünglichen 32 JVM-Tests bestanden im CI-Lauf `47303575891` für `f7b6656`; der neue 33. Regressionstest wurde im Kotlin-Testschritt des laufenden Runs `47310573271` für `feef357` ebenfalls als erfolgreich gemeldet. Der Gesamtjob (Lint/APK-Checks) war bei letzter Abfrage noch in Arbeit.

### Android-Build-/Package-QA
CI baut Debug und Release, führt Lint aus und prüft native JNI-Bibliotheken und 16-KB-ELF-Alignment. Das bestätigt Build-/Packaging-Integrität, nicht Audioqualität, UX, thermisches Verhalten oder Latenz auf einem bestimmten Telefon.

## 3. Beta- und Endnutzertestplan — auf echten Geräten noch offen

Die Szenarien sind ausführbare Abnahmepunkte für einen nächsten Hardware-Beta-Durchgang. „Offen“ bedeutet: keine reale Ausführung in dieser Umgebung.

| ID | Persona / Aufgabe | Vorbedingungen und Schritte | Abnahmekriterien | Status |
|---|---|---|---|---|
| BETA-01 | NORMAL: erster Start und Aufnahme | Frische Installation, interne Mic-Route, Kopfhörer zunächst ab; App starten, Hilfe/Sicherheitszustand verstehen, Headphones verbinden, Take aufnehmen/stoppen | Nutzer versteht ohne Erklärung den nächsten Schritt; kein Software-Feedback ohne Safety-Gate; Aufnahme wird korrekt gespeichert | **Offen – Gerät + Teilnehmende** |
| BETA-02 | NORMAL: Preset und Makros | Preset wählen, Tune/Space/Level ändern, Werte resetten, Aufnahme vergleichen | Begriffe verständlich; Änderung hörbar/konsistent mit DSP; Reset-Ziel eindeutig; keine falsche Effektvisualisierung | **Offen – Nutzertest** |
| BETA-03 | PRO: vollständiger Mix-Workflow | Beat importieren, Key/Tempo prüfen, Rack bedienen, aufnehmen, Post-Take prüfen/exportieren | Produzent findet Controls ohne Fehlbedienung; Dry/Wet und Export konsistent | **Offen – Gerät + Nutzertest** |
| BETA-04 | Zwei-Spur Editor | Projekt aus Vocal-Take öffnen, Instrumental laden, clippen/splitten/trimmen/moven, fades setzen, undo/redo, Preview seek/play/stop | Quellen bleiben byte-identisch; beide Spuren zeitlich plausibel; Undo/Redo exakt; Fade hörbar und sichtbar; kein hörbarer Klick | **Offen – Gerät** |
| BETA-05 | Export-Parität | Projektpreview und 24-bit-Ausgabe rendern; Datei in DAW importieren und A/B vergleichen | Richtige Dauer/Channels/Bit-Tiefe; keine kaputten WAV-Header; Preview/Export-Pegel und Edits stimmen gemäß zugesichertem Umfang überein | **Teilweise automatisiert: Vocal + Instrumental-Clip-Mixdown implementiert; DSP-Effekte nicht gedruckt; Geräte-A/B offen** |
| BETA-06 | USB-/Bluetooth-/Kopfhörer-Routing | USB-Interface mit 1/2 Eingängen, kabelgebundene Headphones und Bluetooth testen; Route während Aufnahme wechseln | Kein Crash/Hänger; klare Warnung bei ungeeignetem Monitoring; erwartete Aufnahme-/Monitoringquelle; Synchronität nach Reopen | **Offen – Hardware** |
| BETA-07 | Unterbrechungen | Aufnahme/Preview, dann Telefonanruf, App-Wechsel, Sperrbildschirm, Kopfhörer-Hot-Unplug, Audiofokusverlust | Sichere Pause/Stop-Policy; keine verwaisten/leeren Takes; Status und Wiederaufnahme korrekt | **Offen – Hardware/OS-Versionen** |
| BETA-08 | Langzeit/Stabilität | 10+ Minuten Aufnahme/Preview, wiederholtes Seek, viele Clip-Edits, Speicherdruck, Prozess-Kill/Neustart | Keine OOM/ANR; Projekt wiederherstellbar; Speicherverbrauch begrenzt; UI bleibt bedienbar | **Offen – Geräteprofiling** |
| UX-01 | Anfänger-Aufgabentest (mindestens 5 Personen) | Unmoderiert: „Nimm einen Take auf, lade Beat, entferne Versprecher, höre Preview, exportiere WAV“; Zeit/Fehler/Abbrüche aufzeichnen | Mind. 4/5 schließen Kernaufgabe ohne Moderatorhilfe ab; kritische Fehlinterpretationen werden dokumentiert | **Nicht durchgeführt – echte Teilnehmende nötig** |
| UX-02 | PRO-Aufgabentest (mindestens 3 Personen) | Beat laden, Aufnahme mit gewähltem Setup, Re-Tune, A/B, Export; Screen-/Audio-Feedback erheben | 3/3 können Kernsteuerungen finden; keine falsche Export-/DSP-Paritätsannahme | **Nicht durchgeführt – echte Teilnehmende nötig** |
| A11Y-01 | TalkBack/Touch/Bewegung | TalkBack-Navigation, Fokusreihenfolge, 48dp-Ziele, Systemanimationen auf 0x/1x/10x, große Schrift | Zustände nicht nur über Farbe/Animation vermittelt; Animation folgt System-Skalierung; keine abgeschnittenen Ziele/Texte | **Offen – Android-Gerät** |
| PERF-01 | Low-end/thermisch | Mindestens ein Low-End-Android-Gerät, 48kHz, kleine/große Callback-Blöcke, 10-min Lauf, Profiling | Kein UI-Jank/Audio-XRun im vereinbarten Ziel; CPU-/RAM-/Temperaturmesswerte protokolliert | **Nicht durch Host-Benchmark ersetzt; offen** |

**Teilnehmerprotokoll für den Feldtest:** anonymisierte Gerätekennung/Android-Version, Audio-Interface/Route, Sample-Rate, Aufgabe, Erfolgsquote, Zeit, Fehler, beobachtete Hilfebedürfnisse, subjektive Audioqualität (1–5), Latenz-/XRun-Messung, Datenschutz-/Einwilligungsstatus. Keine Sprachaufnahmen ohne ausdrückliche Einwilligung; vorzugsweise Testtöne und lokal gelöschte Takes.

## 4. Regressionen und bekannte Grenzen

- Die simulierte C++-User-Journey und Chaos-Tests sind automatisiert; sie sind keine echten Endnutzer- oder OEM-Kompatibilitätstests.
- Lokaler ASan-/TSan-/Release-Lauf lief auf einer Sandbox-Host-CPU. Zahlen sind nicht repräsentativ für Android-ARM oder Audio-Hardware.
- Compose-Animationsverhalten wurde über JVM-/Android-Build-CI kompiliert, aber nicht visuell auf Geräten, bei 60/90/120 Hz oder mit TalkBack/Reduce Motion validiert.
- Editor exportiert einen stereo PCM24 WAV Clip-Mixdown aus den nicht-destruktiven Vocal- und Instrumental-Clips, inklusive Clip-Gain/Fades. Effekt-Rendering/Realtime-Parität ist nicht implementiert; die UI weist darauf hin, dass Studio-FX preview-only sind. Tatsächliche Share-Sheet-/DAW-/Hardware-Abnahme bleibt offen.
- Echte Preview-/Export-/Mikrofon-/Routing-Latenz, Lautsprecherfeedback, Bluetooth-Wechsel, App-Lifecycle und thermische Grenzen benötigen physische Geräte.
- Dokument `docs/SYSTEM_AND_BETA_TEST_REPORT_V4_3.md` enthält ältere starke Feldtest-Formulierungen. Diese sind nicht als in diesem Bericht erneut ausgeführte Tests anzusehen; vor Veröffentlichung sollte es entsprechend als automatisierte Simulation/CI oder als belegte historische Feldstudie spezifiziert werden.

## 5. Gesamturteil

**Automatisierte Software-Gates:** vollständig bestanden für Feature-Commit `f7b6656` (Kotlin/JVM, Lint, Debug/Release-Build, Native-Alignment und C++ CI; Run `47303575891`). Auf Regressionstest-Commit `feef357` ist der JVM-Testschritt mit 33 Tests bestanden; der vollständige Android-Job lief bei letzter Abfrage noch. Für Dokumentations-HEAD `2a0a760` lag noch kein eigener Run vor. Lokale ASan/TSan/Release-Host-Messwerte beziehen sich ausdrücklich auf Vorgänger `42e6273`.
**Beta-/Endnutzertests: nicht abgeschlossen.** Ohne reale Android-Geräte und tatsächliche Teilnehmende kann die Anwendung nicht als gerätevalidiert oder endnutzertest-bestanden bezeichnet werden. Die Matrix oben ist der konkrete nächste Feldtestplan.
