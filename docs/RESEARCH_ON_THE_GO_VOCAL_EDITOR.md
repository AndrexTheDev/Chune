# Research: Ein einfacher On-the-Go-Vocal-Editor für Chune

**Stand:** 2026-12-03  
**Ziel:** Ein leicht verständlicher Editor mit genau zwei sichtbaren Spuren — **VOCAL** und **INSTRUMENTAL** — zum schnellen Schneiden, Bearbeiten und Mastern kompletter Vocal-Takes auf Android. Im NORMAL-Modus soll jede relevante Situation eine passende Hilfestellung bieten; im PRO-Modus gibt es keine Hilfetexte oder Onboarding-Overlays.

## Kurzentscheidung

Am einfachsten und nutzerfreundlichsten ist **kein klassischer Mehrspur-DAW-Nachbau**, sondern ein projektbasierter, nicht-destruktiver Zwei-Spur-Editor:

1. Ein geteilter, horizontal zoombarer Zeitstrahl mit stets übereinanderliegenden Vocal- und Instrumental-Wellenformen.
2. Schnelle Vocal-Edits durch Start-/End-Trim, Clip teilen, Bereich löschen/stummschalten, Clip verschieben und Undo/Redo.
3. Eine reduzierte NORMAL-Ansicht mit vier bis sechs verständlichen Effekt-Makros und einem optionalen „VOCALS AUFBEREITEN“-Startpunkt.
4. Ein eigener PRO-Modus für direkte Parameter und volle Studio-Kontrolle — ohne Kontext-Hilfe.
5. Originalaudio bleibt unangetastet. Änderungen werden als Edit-Liste gespeichert und erst beim Export in hoher Qualität gerendert.

Das passt besser zum vorhandenen Chune als ein neues Audio-Framework: Chune hat schon den Echtzeit-DSP, importierte Instrumentals, Takes, trockene Vocal-Stems, Take-Metadaten, Offline-Re-Tuning und WAV/Stem-Export. Der wesentliche neue Bereich ist ein synchroner Projekt-/Timeline-Editor, nicht der Ersatz der bestehenden DSP-Kette.

## Repository-Audit: vorhandene Bausteine

| Vorhandener Baustein | Fundstelle | Bedeutung für den Editor |
|---|---|---|
| Instrumental laden, dekodieren, abspielen und seeken; Waveform-Peaks | `InstrumentalDecoder.kt`, `BackingTrackPlayer.h/.cpp`, `BackingTrackDeck.kt` | Import und Seek-UI existieren. Die Peaks sind eine gute Vorlage für die neue Timeline. |
| Take mit Master-WAV und optionalem synchronem `.dry.wav`-Vocal-Stem | `TakeRepository.kt`, `RecordedTake` in `StudioModels.kt`, `WavRecorder` | Der Dry-Stem ist die richtige editierbare Vocal-Quelle; Master-WAV allein ist bereits gemischt und daher nicht sinnvoll als Vocal-Spur schneidbar. |
| Take-Key, Preset, FX, Beat-Start-Frame und andere Session-Parameter | `TakeRepository.kt`, `.meta.json` / `TakeMetadataSnapshot` | Bereits vorhandene Metadaten können ein erstes Projektformat ergänzen. |
| Offline-Re-Tuning und Offline-DSP-Kette | `ChuneDspPipeline.cpp` (Offline-Render ab ca. Zeile 960), `TakesBottomSheet.kt` | Grundlage für hochwertigen finalen Render; Änderungen nicht bei jeder UI-Bewegung neu in eine WAV-Datei schreiben. |
| Zwei-Mix-Teile im DSP: Vocal/Master und Backing | `ChuneDspPipeline.cpp` | Die Trennung ist im Live-/Recorder-Pfad konzeptionell bereits vorhanden; persistente, editierbare Projektspuren fehlen. |
| Aktuelle Takes-UI ist Bottom Sheet, kein Timeline-Editor | `TakesBottomSheet.kt`, `ChuneStudioScreen.kt` | Editor als eigener Studio-Bereich/Route öffnen; nicht in das bestehende Takes-Sheet hineinquetschen. |

### Wichtige Lücken vor dem UI-Bau

- `RecordedTake.filePath` und `dryStemPath` zeigen auf WAV-Dateien. Für portable, zuverlässige Editor-Projekte fehlt ein dauerhaft gespeicherter Verweis auf die Original-Instrumentaldatei.
- Instrumental-Decoding und Take-Preview sind getrennte Wege. Zwei unabhängige `MediaPlayer`-Instanzen sind für eine präzise synchronisierte Timeline ungeeignet; sie können auseinanderlaufen und bieten keine samplegenaue, gemeinsame Transportposition.
- Die bestehende Take-Metadaten-Datei bildet Einstellungen ab, aber keine editierbare Timeline, Clip-Positionen, Split-Punkte, Automation oder Undo-Historie.
- Ein vorhandener Master-Mix kann das Playback erleichtern, ersetzt aber nicht das Dry-Vocal-Stem plus separates Instrumental als zwei unabhängige Editierquellen.

## Empfohlene Interaktion

### Bildschirmaufbau (NORMAL)

1. **Oben:** Zurück, Projektname, „Rückgängig“, „Wiederholen“ und klarer Export-Button.
2. **Timeline:** zwei gleich breite, horizontal synchronisierte Zeilen; oben **VOCAL**, unten **INSTRUMENTAL**. Beide teilen dieselbe Sekunden-/Takt-Skala, Playhead, Zoomstufe und Scrollposition.
3. **Direktmanipulation:** Tippen setzt den Playhead; Drag auf Clip-Innenfläche verschiebt den Clip; Drag auf Rand trimmt; „Teilen“ schneidet am Playhead. Gesten nie allein verwenden: kontextuelle Buttons bieten dieselben Aktionen.
4. **Transportleiste:** Play/Pause, Stop/Zurück zum Anfang, Loop-Auswahl, Aufnahme/Overdub. Bei aktivem Schnitt immer große, gut erreichbare Touch-Ziele.
5. **Werkzeugleiste:** **Schneiden**, **Stimme**, **Beat**, **Effekte**, **Export**. Der Nutzer sieht jeweils wenige Aktionen und nicht alle Pro-Regler zugleich.
6. **Kontext-Hilfe:** eine kurze, schließbare Hilfekarte am unteren Rand; verschwindet, sobald der konkrete Schritt erledigt oder bewusst geschlossen wird.

Im PRO-Modus bleiben Timeline, Edit-Aktionen und Transport identisch, aber Hilfekarte, Coach-Marker und Erklärdialoge sind vollständig aus. Die technische Bedienung der Editierfunktionen bleibt verfügbar.

### Kernaktionen

- **Gesamte Aufnahme trimmen:** Griffe am Anfang und Ende.
- **Mitte entfernen:** Bereich markieren → „Teilen“ an beiden Grenzen → Mittelclip löschen. Optional „Lücke schließen“ (Ripple Delete) oder „Stille lassen“ auswählen; Standard in NORMAL: Lücke schließen, mit klarer Undo-Möglichkeit.
- **Versprecher/Atmer:** kurzer Bereich → leiser machen oder stummschalten; keine automatische aggressive Atemlöschung.
- **Timing:** Clip als Ganzes oder einen geteilten Clip verschieben; optional magnetisches Einrasten an Takt/Beat, standardmäßig aus bis Tempo/Beat zuverlässig bekannt ist.
- **Instrumental schützen:** Instrumentalspur standardmäßig gesperrt; Lock-Symbol entsperrt sie explizit. So wird die Begleitung nicht versehentlich mit dem Vocal-Edit verschoben.
- **Vergleich:** Solo/Mute pro Spur, Vocal Dry/Wet A/B, Gesamtmix-Meter und nicht-destruktives „Original wiederherstellen“.

## Effekte: wichtig und schnell, ohne Effektfriedhof

NORMAL zeigt maximal sechs große, klar benannte Controls. Startempfehlung:

1. **TUNE** — „Natürlich ↔ Modern“; nutzt vorhandenen Pitch-/Key-Workflow.
2. **STÖRGERÄUSCH** — Denoise-Makro mit sicherem Profil-Default.
3. **STIMMKLARHEIT** — De-Esser und sanfte Presence in einem Makro; optional mit klarer A/B.
4. **DYNAMIK** — Vocal-Level/Kompression als ein Control.
5. **RAUM** — Reverb/Delay-Makro.
6. **MASTER** — sichere Ausgangslautheit mit Limiter; keine automatische Übersteuerung.

„VOCALS AUFBEREITEN“ startet eine kurze, reversible Schrittfolge: (a) Instrumental und Vocal getrennt abhören, (b) Vocal-Trim/Timing, (c) Tune/Noise/Dynamics/Space als wenige Entscheidungen, (d) Mixlautstärke prüfen, (e) Preview, (f) Export. Vorschläge dürfen keine Einstellungen ohne Zustimmung überschreiben. Alle Änderungen lassen sich per Undo zurücknehmen.

PRO kann die existierenden Pitch-, Mic-&-Dynamics- sowie Spatial/FX-Regler wiederverwenden. Kein doppelter DSP-Stack: NORMAL-Makros müssen dieselben Parameter/Renderwege ansteuern wie die bestehenden Studio-Regler, nicht eine neue, abweichende Audiokette.

## Hilfestellung im NORMAL-Modus — situationsabhängig

Hilfe ist kontextbezogen, konkret und handlungsorientiert: **Was ist los? Was kann ich jetzt tun?** Sie soll nicht bloß ein statisches Manual sein.

| Situation | Beispielhilfe |
|---|---|
| Noch kein Projekt | „Instrumental laden oder einen Vocal-Take aufnehmen. Deine Originale bleiben erhalten.“ |
| Instrumental fehlt | „Für zwei Spuren zuerst einen Beat laden. Du kannst auch nur Vocals schneiden und den Beat später ergänzen.“ |
| Dry-Stem fehlt (älterer Take) | „Dieser Take hat keine getrennte Vocal-Spur. Du kannst ihn anhören/exportieren; für unabhängiges Schneiden bitte Dry-Stem neu aufnehmen.“ |
| Es ist nichts markiert | „Ziehe über die Vocal-Spur, um einen Bereich auszuwählen. Tippe dann auf Teilen oder Lautstärke.“ |
| Zu kleiner Zoom / kurzer Clip | „Zum präzisen Schneiden heranzoomen; zwei Finger spreizen oder + drücken.“ |
| Instrumental verschoben | „Die Beat-Spur ist gesperrt. Entsperren, wenn du sie bewegen möchtest.“ |
| Audio nicht hörbar | Prüfe Vocal-/Beat-Mute, Kopfhörer, App-Lautstärke und ob der Playhead in einem Clip steht. Biete „Zurück zum Anfang“ an. |
| Clipping | Zeige einen roten Peak-Indikator und genau eine Aktion: „Vocal leiser“ oder „Master absenken“; Limiter ist Sicherheitsnetz, kein Lautheits-Wettbewerb. |
| Export läuft/fehlgeschlagen | Fortschritt, erwarteter Speicherplatz, Ursache und sichere Wiederholung zeigen; Projekt/Quellen nie löschen. |
| Erfolg | „Export gespeichert“ plus Öffnen/Teilen; keine weitere technische Erklärung. |

Hilfetexte bei Bedarf über einfache Sprache lokalisieren; in Pro immer weglassen (auch „Coach“-Popups und First-run-Touren). Bestehende Hardware-/Feedback-Sicherheitshinweise sind davon getrennt und dürfen nicht unterdrückt werden.

## Architekturvorschlag

### 1. Projektmodell und nicht-destruktive Edits

Neue `EditorProject`-Entität als JSON/Room-Metadaten neben app-privaten Quelldateien:

- Projekt-ID, Name, Sample-Rate/Tempo (optional), Änderungszeit, Version des Schemas.
- `vocalSource`: Dry-Stem oder neu importierte/aufgenommene Vocal-PCM-Quelle.
- `instrumentalSource`: in Projektdateien kopierte Audiodatei oder ein dauerhaftes, validiertes SAF-URI-Permission-Grant plus fehlender-Quelle-Recovery.
- Je Spur `Clip`-Liste mit `sourceStartFrame`, `sourceEndFrame`, `timelineStartFrame`, Gain, Mute, Lock und optionaler Fade-in/out-Länge.
- `EditCommand`-Historie oder undo/redo-Stacks; Speicherung als kompakte Clip-Zustände, nicht als neu gerenderte Zwischen-WAVs.
- `EffectSettings` getrennt von Clip-Edits; Versionierung und sane defaults für alte Projekte.

Zeit intern als **Integer-Frames** in einer Projekt-Sample-Rate repräsentieren (nicht Float-Sekunden), damit Schnittgrenzen, Render und Loop-Längen deterministisch sind. Timeline-UI mappt Pixel ↔ Frame. Für Mono-Vocals + Stereo-Instrumental bleibt das Modell explizit mono/stereo.

### 2. Datei- und Audiofluss

- Originalinstrumental in app-private Projektablage übernehmen (oder robuste SAF-Persistenz-URI-Strategie); Quellen beim Projektlöschen nicht überraschend mit anderen Projekten teilen/löschen.
- Dry Vocal bleibt mono, sofern Quelle mono ist; keine unnötige Stereo-Duplizierung. Render-Master in Stereo.
- Preview nutzt **einen synchronen Transport/Audio-Callback** für beide Quellen, gemeinsame Frame-Position, Gain, Mute/Solo und Loop. Reuse des bestehenden Oboe/Native-Pfads ist vorzuziehen; kein driftanfälliges zwei-MediaPlayer-Setup.
- UI-Thread bekommt nur low-resolution waveform overview und Telemetrie. Peaks offline/background berechnen, in Cache speichern und für Zoomstufen aggregieren; keine vollständige PCM-Wellenform im Compose-Canvas.
- Finaler Export läuft off the audio callback auf `Dispatchers.IO`/Worker. PCM in begrenzten Blöcken streamen; kein gesamter Mehrminuten-Track als mehrere Float-Arrays im RAM halten.
- Audio intern mit Float-PCM verarbeiten; bei Datei-Export 24-bit WAV als Master-Qualität plus AAC/M4A als optionales Sharing-Format. Dither einmalig beim Quantisieren auf Integer-PCM, nicht in Zwischenstufen.
- Crossfade/Fade bei Trim/Split-Kanten, um Klicks zu vermeiden. Beat-/Vocal-Alignment und bestehender Sample-Offset (`backingStartFrame`) in den Projektstart übernehmen.

### 3. Waveform und Performance

- Peaks als Min/Max-Paare pro Segment speichern, nicht als „nur Max“, damit negative und positive Signalspitzen sichtbar bleiben.
- Vorberechnung in Hintergrund-Worker; UI zeigt sofort Clip-Platzhalter, dann Wellenform. Niedrige Auflösung für Übersicht, mehr Detail nur beim Zoom.
- Compose `Canvas` eignet sich für Timeline, Wellenformen, Playhead und Trim-Griffe; Gesten separat in einem State-/Reducer-Modell testen. Visuelle Ebene darf kein Audio-File-I/O machen.
- Horizontaler Scroll und Pinch-Zoom synchron auf beide Zeilen; Playhead bleibt während Wiedergabe nahe Zentrum, manuelles Scrubben pausiert optional (einstellbar).
- Fokus auf 60-fps-UI ohne pro Frame neue Listen/PCM-Kopien; nur sichtbare Timeline-Region zeichnen.

## Qualitäts-, Safety- und UX-Akzeptanzkriterien

- Immer genau zwei sichtbare Spurtypen, synchron geteilt; Vocal/Instrumental unabhängig mute/solo/gain/lock.
- Trim, Split, Delete, Move, Undo/Redo ohne Änderung der Quelldateien; Projektrestore nach App-Neustart reproduzierbar.
- Keine hörbaren Klicks an Edit-Kanten; Tests auf samplegenauen Frame-Grenzen und kurzen Crossfades.
- Gemeinsame Preview bleibt synchron über lange Laufzeit, Seek, Loop, Kopfhörerwechsel und Audio-Unterbrechungen.
- Export entspricht Preview-Einstellungen, bleibt begrenzt im Speicherverbrauch, hält 24-bit WAV-Master und bietet sichere Wiederaufnahme/Fehlerhinweise.
- Tests: Projekt-Codec/Migration, Edit-Operationen, Randbedingungen (0/1-frame, Schnitt an Anfang/Ende), Undo/Redo, Waveform-Caching, Render-Referenz/Parity, Stereo/Mono, lange Dateien, niedriger Speicher, SAF-Quelle nicht verfügbar, unregelmäßige Audio-Callbacks.
- NORMAL-Hilfe ist für jeden Fehler-/Leerlauf-/Erfolgszustand erreichbar und nicht modal-blockierend; PRO zeigt keine Hilfetexte. Hardware-Safety bleibt sichtbar.

## Systematischer Umsetzungsplan

1. **Discovery/Contracts:** Source-Pfade, WAV-Formate, Sample-Rate, Timeline-Frame-Einheit und synchroner Preview-Transport festlegen; Mini-RFC mit Tests und Speicherbudget.
2. **Project core:** versioniertes Projektmodell, Import/Kopie der Begleitung, Clip-Edit-Reducer, Undo/Redo, ProjectRepository und JVM-Tests.
3. **Waveform/timeline:** Hintergrund-Peak-Analyse, zweispuriges Compose-Canvas, synchrones Scroll/Zoom, Playhead und Edit-Griffe; noch ohne destruktives Rendern.
4. **Synchronous preview:** gemeinsamer native/Oboe transport beider Spuren, seek/loop/mute/solo; erst Audio-Sync- und Interruptionstests, dann UI.
5. **Basic editing:** Trim/Split/Delete/Move/Fades/Lock mit unmittelbarem Undo und Tipps in NORMAL; Pro ohne Tipps.
6. **Effects & quick mastering:** bestehende DSP-Makros wiederverwenden, A/B, sichere Meter/Limiter und Projekt-Effektzustand.
7. **Export:** samplegenauer blockweiser 24-bit WAV-Render, optional M4A, Fortschritt/Abbruch/Retry, Preview-vs-export parity tests.
8. **Beta/quality gates:** Nutzeraufgaben auf echten Telefonen, VoiceOver/TalkBack, Touch-Zielgrößen, Low-memory, lange Takes, Audio-Routing-Unterbrechungen und Exportabbruch.

## Empfehlung für den ersten lieferbaren Umfang

Start mit **einem Take plus genau einem Instrumental**, kein freies Layering mehrerer Vocal-Takes. Nutzer kann eigene Quelle importieren oder aufgenommenen Dry-Take verwenden, zwei Tracks trimmen/splitten/verschieben/stummschalten, über Undo absichern, wenige verständliche Vocal-Makros einstellen, gemeinsam abhören und als 24-bit WAV exportieren. Overdub/mehrere Vocal-Clips, Clip-Automation, Crossfade-Übergänge und fortgeschrittene Effekt-Racks erst nach stabiler synchroner Preview- und Render-Parität ergänzen.

**Fazit:** Die beste „einfachste“ Lösung ist eine kleine, fokussierte Two-Track-Editor-Erfahrung auf Chunes bereits vorhandenen Audio- und Offline-DSP-Bausteinen. Der riskanteste Teil ist nicht das Zeichnen der Wellenform, sondern die dauerhafte Projektquelle plus synchroner, samplebasierter Preview-/Exportpfad. Diese zwei Verträge zuerst sauber lösen; danach wird die UI überschaubar.
