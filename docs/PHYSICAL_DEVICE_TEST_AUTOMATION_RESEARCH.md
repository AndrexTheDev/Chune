# Freie Android-Testwerkzeuge für physische Geräte — Recherche

**Stand:** 2026-11-30  
**Repository/Branch:** Chune, `arena/dcea2b06-chune`  
**Fragestellung:** Welche frei verfügbaren Bibliotheken und Werkzeuge können echte Android-Gerätetests automatisieren, und was können sie für Chune tatsächlich abdecken?

## Ergebnis in Kürze

Es gibt keine Bibliothek, die physische Geräte, Audio-Peripherie und menschliche Hör-/Accessibility-Urteile vollständig ersetzt. Open-Source-Testframeworks können jedoch UI-Abläufe, Android-Accessibility-Prüfungen, Laufzeit-/Jank-Messungen und Gerätematrix-Orchestrierung stark automatisieren. Für Chune ist der günstigste Einstieg **AndroidX Test + vorhandene Compose-UI-Test-Abhängigkeit**, lokal auf einem per ADB verbundenen Gerät. Für Low-End-Performance empfiehlt sich zusätzlich **AndroidX Macrobenchmark**. Für mehrere Geräte/USB-/Bluetooth-Zubehör ist **Mobly** ein geeignetes Host-Framework. **Maestro** ist eine schnelle, ergänzende Black-Box-Option für wiederholbare Abläufe.

„Frei“ bedeutet hier: quelloffenes Projekt und permissive Apache-2.0-Lizenz laut jeweiligen GitHub-Repositories. Es bedeutet **nicht**, dass physische Telefone, Testzubehör, Laborzeit oder ein externer Geräte-Cloud-Dienst kostenlos sind.

## Ausgangslage im Chune-Repository

- `app/build.gradle.kts` hat bereits AndroidX Test Runner, AndroidX JUnit, Espresso und Compose UI Test als Instrumentation-Test-Abhängigkeiten; `testInstrumentationRunner` ist konfiguriert.
- Folgearbeit nach dieser Recherche ergänzt jetzt `app/src/androidTest` mit drei Compose-UI-Instrumentationstests für Mixdown-Aktivierung, sichtbare FX-Einschränkung und Render-Status. Die CI startet dazu einen API-35 x86_64-Emulator über `android-emulator-runner`; der Lauf des neuen Commits muss noch bestätigen, dass Tests und Emulatorworkflow stabil sind.
- Der Emulator ist **keine physische Audiohardware**. Die CI führt weiterhin keine USB-/Bluetooth-Audio-, Mikrofon-, Loopback-, thermischen oder TalkBack-Feldtests aus.
- Das minSdk ist 29. Die aktuelle CI läuft auf GitHub-hosted Linux; sie hat keinen Zugriff auf echte USB-/Bluetooth-Audiogeräte.
- Die Export-/Playback-Qualität, Audio-Routenwechsel, XRun-/Dropout-Verhalten, thermische Drosselung und TalkBack-Bedienbarkeit lassen sich nicht allein aus einem erfolgreichen APK-Build ableiten.

## Kandidatenvergleich

| Projekt | Lizenz / Typ | Echte Geräte? | Für Chune geeignet für | Grenzen / Aufwand |
|---|---|---:|---|---|
| [AndroidX Test](https://github.com/android/android-test) — Espresso, JUnit, UI Automator, Orchestrator | Apache-2.0; Android-Testbibliotheken | Ja, mit `adb` und `connectedAndroidTest` | In-App-Instrumentation, Berechtigungen, Lebenszyklus, Compose-Semantiktests; UI-Aktionen mit UI Automator | Tests müssen geschrieben und auf Geräten ausgeführt werden. Ersetzt keine Audioanalyse. Espresso/Compose-Tests sind bereits als Dependencies vorhanden, aber noch nicht als Gerätetest-Suite eingerichtet. |
| [AndroidX Compose UI Test](https://github.com/android/android-test) (Compose-Modul/Artefakt) | AndroidX; Bestandteil des AndroidX-Test-Ökosystems | Ja | Semantische Assertions und deterministische Compose-Interaktionen; besonders sinnvoll, weil Chune in Compose gebaut ist | Semantiktests validieren Compose-Zustand/Bedienpfade, nicht automatisch die Verständlichkeit oder tatsächliche TalkBack-Erfahrung. Benötigt Instrumentation-Ausführung. |
| [android-emulator-runner](https://github.com/ReactiveCircus/android-emulator-runner) | Apache-2.0; GitHub Actions Workflow-Action, kein Android-Testframework | Emulator in GitHub Actions; kein physisches Gerät | Erstellt/bootet einen Android-Emulator und führt `connectedAndroidTest` auf Ubuntu-Runnern aus; jetzt für den ersten Chune Instrumentation-Job ausgewählt | Emulator automatisiert UI-/Android-Runtime-Regressionen, aber kein echtes Audio-Peripherie-, OEM-, Thermik- oder Hörtesting. Zusätzliche CI-Zeit und System-Image-Download. |
| [Accessibility Test Framework for Android](https://github.com/google/Accessibility-Test-Framework-for-Android) | Apache-2.0; Accessibility-Checks für Android-Views und `AccessibilityNodeInfo` | Ja, üblicherweise integriert in Espresso-Instrumentation | Automatisierte Prüfung gängiger Accessibility-Verstöße als zusätzliche statische/laufzeitnahe Schranke | Kein TalkBack-Ersatz und kein vollständiger Accessibility-Audit. Zusammenspiel mit Compose-Accessibility-Hierarchie muss in einem kleinen Chune-Prototyp verifiziert werden. |
| [Maestro](https://github.com/mobile-dev-inc/Maestro) | Apache-2.0; externe CLI und deklarative YAML-UI-Flows, keine Android-App-Bibliothek | Ja, laut Projekt auf physischen Android-Geräten über ADB | Schnelle Black-Box-Smoke-Flows: Start, Berechtigung, NORMAL/PRO-Wechsel, Editor-Aufruf, Export-Sheet-Aufruf | Beobachtet Oberfläche/Accessibility-Layer; tiefe ViewModel-/Audiozustands-Assertions und Signalmessung erfordern separate Hooks. Für Chune optional, nicht Ersatz für Compose-Tests. |
| [Mobly](https://github.com/google/mobly) | Apache-2.0; Python-Testframework für komplexe Geräteaufbauten | Ja; Android-ADB-Steuerung und erweiterbare Geräte-/Zubehöradapter | Mehrgeräte- und Peripherie-Matrix, wiederholte USB-/Bluetooth-/Unterbrechungsszenarien, Host-seitige Testprotokolle | Mobly liefert Orchestrierung, nicht Chunes Audio-Abnahmekriterien oder ein Audio-Labor. Python-Tests/Adapter und konkrete Fixtures müssen gebaut werden. |
| [Android Performance Samples](https://github.com/android/performance-samples), insbesondere Macrobenchmark-Sample | Apache-2.0-Samples für Android-Performance-APIs | Macrobenchmark soll auf realen Geräten laufen; Sample zeigt Runtime-/Startup-/Jank-Messungen | Startzeit, Scroll-/Compose-Jank und ausgewählte Nutzerpfade unter reproduzierbarer Last | Separates Benchmark-Modul und Geräteausführung nötig. UI-Metriken allein messen keine Audio-Callback-Deadline, Latenz oder thermische Audioqualität. |
| [LeakCanary](https://github.com/square/leakcanary) | Apache-2.0; Debug-Bibliothek zur Leak-Erkennung | Ja, in Debug-Builds auf Gerät | Erkennen bestimmter Activity-/View-/Objekt-Leaks nach Editor-/Audio-Workflows | Kein OOM-Stresstest, kein verlässlicher RAM-/Thermal-Benchmark und kein Ersatz für kontrollierte lange Laufzeiten. Nur in Debug/Test-Varianten integrieren. |
| [Kaspresso](https://github.com/KasperskyLab/Kaspresso) | Apache-2.0; Espresso-/UI-Automation-Wrapper | Ja, über Android-Instrumentation | Größere UI-Suiten mit DSL, synchronisierten Aktionen und zusätzlichen Artefakten | Überlappt stark mit den bereits vorhandenen AndroidX-/Compose-Testbibliotheken. Zusätzliche Abstraktions- und Dependency-Kosten; derzeit kein klarer Vorteil für kleine Chune-Smoke-Suite. |

## Empfehlung für Chune

### 1. Zunächst keine neue UI-Test-Dependency hinzufügen

Die nötigen Bausteine für einen ersten Gerätetest sind schon in `app/build.gradle.kts` deklariert. Zuerst `app/src/androidTest` ergänzen und eine **kleine Compose-UI-Instrumentation-Suite** bauen. Damit bleibt der Einstieg kosten- und dependency-arm und testet die tatsächlich verwendete Compose-Semantik.

Vorgeschlagene erste Flows:

1. App startet, Normalansicht wird angezeigt; fehlende Mic-Berechtigung führt zu verständlichem, sicherem Zustand.
2. Berechtigung gewähren/verweigern und App-Fokuswechsel; keine Aufnahme ohne explizite Freigabe.
3. Editor öffnen, Clip-Controls erreichen, Preview-/Export-Status und Fehlerzustände über Semantik prüfen.
4. Export startet nur bei gültiger Instrumentalquelle; erfolgreicher Share-Sheet-Aufruf wird beobachtet, nicht als externe Datei- oder DAW-Abnahme fehlinterpretiert.
5. App in Hintergrund/Vordergrund, Sperre/Resume und wiederholte Editor-Navigation auf Crash/ANR prüfen.

Instrumentierte Gerätetests können lokal beispielsweise über `ANDROID_SERIAL=<device-serial> ./gradlew connectedDebugAndroidTest` laufen. Ein erfolgreicher Lauf auf einem einzelnen Telefon belegt nur dieses Gerätemodell/OS-/Audio-Routen-Setup.

### 2. Accessibility-Schranke gezielt ergänzen

Ein begrenzter Proof-of-Concept mit Accessibility Test Framework ist sinnvoll, um bekannte Accessibility-Probleme automatisiert zu melden. Zusätzlich Compose-Semantik-Assertions für wichtige Controls (Beschriftung, Zustand, Aktion, Fokusreihenfolge) schreiben. ATF-Ergebnisse nicht als „TalkBack bestanden“ deklarieren: TalkBack, große Schrift, Switch Access und Systemanimationen müssen weiter auf mindestens einem realen Gerät manuell abgenommen werden.

### 3. Performance und Langzeittest trennen

- AndroidX Macrobenchmark für App-Start, Editor-Einstieg, Scroll-/Timeline-Interaktionen und Frame-Jank auf Low-End- und Referenzgerät evaluieren.
- Zusätzlich kontrollierte 10-Minuten-Audio-Sessions mit Chunes eigener Telemetrie sowie ADB-/Systemmesswerten (Prozess-RSS/PSS, Temperatur/Thermalstatus, Playback-/Capture-Fehler) protokollieren. Ein Macrobenchmark darf nicht als Audio-Latenz- oder XRun-Test ausgegeben werden.
- LeakCanary optional nur im Debug/Test-Build für wiederholtes Öffnen/Schließen von Studio und Editor einsetzen; gesonderte Speicherdruck- und Langzeittests bleiben erforderlich.

### 4. Hardwarematrix mit Mobly erst bei vorhandenem Zubehör

Mobly lohnt sich, wenn ein reproduzierbarer Aufbau mit mehreren Android-Geräten sowie USB-Audiointerface, kabelgebundenem Headset und Bluetooth-Gerät bereitsteht. Hostseitige Tests könnten Routenwechsel, Disconnect/Reconnect, App-Unterbrechungen und Wiederherstellung wiederholen. Für Audioqualität und tatsächliche Latenz braucht es zusätzlich definierte Testsignale sowie ein physisches Loopback-/Messsetup; Mobly misst diese nicht automatisch.

Maestro ist eine gute Alternative/Ergänzung, wenn schnelle Black-Box-Regressionen ohne Testcode im App-Prozess gewünscht sind. Es sollte nicht parallel zu Espresso/Kaspresso als zweites großes UI-Framework eingeführt werden, bevor ein konkreter Flake-/Wartbarkeitsbedarf vorliegt.

## Was weiterhin physische Tests oder menschliche Beurteilung erfordert

- Akustische Round-Trip-Latenz, Monitoringqualität, Feedback, Dropouts/XRuns und tatsächliche Ton-/Mixqualität.
- USB-/Bluetooth-Route-Wechsel und OEM-spezifische Audio-Fokus-/Mikrofonverarbeitung.
- Thermisches Verhalten, realer Low-End-CPU-/Speicherdruck und Langzeitstabilität.
- TalkBack-Nutzbarkeit, Verständlichkeit von NORMAL-Hinweisen, Bewegungsreduktion und praktische Bedienbarkeit mit großen Schriftgrößen.
- Share-Sheet-/Dateiöffnung in externen Apps und Preview-vs.-Export-Abhörvergleich.

Diese Frameworks können die Durchläufe standardisieren, Logs/Screenshots/Metriken sichern und wiederholbare Regressionen finden. Sie können keine Testgeräte, Peripherie, menschliche Hörtests oder reale Accessibility-Abnahme herbeizaubern.

## Quellen (Repository-/Lizenz-/Projektbeschreibung)

- [AndroidX Test](https://github.com/android/android-test)
- [Accessibility Test Framework for Android](https://github.com/google/Accessibility-Test-Framework-for-Android)
- [Maestro](https://github.com/mobile-dev-inc/Maestro)
- [Mobly](https://github.com/google/mobly)
- [Android Performance Samples](https://github.com/android/performance-samples)
- [LeakCanary](https://github.com/square/leakcanary)
- [Kaspresso](https://github.com/KasperskyLab/Kaspresso)
