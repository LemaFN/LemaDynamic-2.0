# Übergabe zwischen Claude-Instanzen (LemaDynamic-2.0, Fork der Dynamic-Island-App)

Der Nutzer ist kein Programmierer und arbeitet vom Handy. Mehrere Claudes können parallel arbeiten.
**Diese Datei zuerst lesen und nach jedem Schritt aktualisieren** (Abschnitte "Stand", "Log").

## Entscheidung (2026-11-29)
Das ganze Projekt läuft ab jetzt in DIESEM Fork (Original: Akira9021/Dynamic-Island-, ca. 23.000 Zeilen Kotlin, App-ID `com.akira.island`). Das frühere eigene Projekt `LemaFN/LemaDynamic` (Kotlin-Eigenbau) ist eingefroren, nur noch Nachschlagewerk. Nicht von Null bauen, den Fork anpassen.

## Arbeitsregeln
1. Vor dem Arbeiten: `git pull --rebase origin claude/android-dynamic-island-yrzsvq` (Standard-Branch des Forks heißt so). Jede Änderung klein committen und sofort pushen.
2. Kein lokaler Compiler. Build: GitHub Actions, Workflow "Debug-APK (Fork)" (`.github/workflows/debug-apk.yml`, ca. 3,5 min, ohne Schlüssel, ohne Tests). Prüfen: `gh run list -R LemaFN/LemaDynamic-2.0 --limit 2`, bei Fehler `gh run view <id> -R LemaFN/LemaDynamic-2.0 --log-failed`. Netzwerk-Flake (Dependency nicht gefunden) -> `gh run rerun <id>`.
3. APK holt der Nutzer: Releases -> "Lema Island" -> `LemaIsland.apk` (direkt, keine ZIP; Link `https://github.com/LemaFN/LemaDynamic-2.0/releases/latest/download/LemaIsland.apk`). Notfalls Actions -> neuester Lauf -> Artifacts -> LemaIsland-debug-apk (immer ZIP). Die Debug-App hat die ID `com.akira.island.lema` (läuft neben dem Original). Der alte Workflow "Сборка APK" (signiert, Release) läuft mit und ist im Fork ohne Schlüssel wirkungslos: ignorieren.
4. Keine Tests auf dem Gerät möglich: ehrlich sagen, was ungetestet ist.
5. Antworten an den Nutzer auf Deutsch, kurz, ohne Fachjargon.
6. Im Fork gibt es keine LICENSE-Datei: nur privat nutzen, nicht weitergeben ohne Erlaubnis des Autors.

## Wunsch-Look (Nutzer)
Einfach durchsichtig + ein bisschen Blur (so war es in einer frühen Version). NICHT gewünscht: Lichtbrechung per Screenshot/Bildschirmaufnahme (MediaProjection), echte Linsenbrechung. Dauer-an-Island (immer sichtbare Kapsel) war im Eigenbau ausdrücklich nicht gewünscht; im Fork gibt es "Leerlauf"-Extras: nur einschalten, wenn der Nutzer es will.
Gerät: nubia NX809J, Android 16, 144 Hz.

## Experimentelle Features (Untermenü, Nutzerwunsch 2026-11-29)
Alle neuen Ideen kommen in EIN Untermenü: **Funktionen -> "Experimentelle Features"** (`Screen.EXPERIMENTAL`, Datei `ui/screens/ExperimentalScreen.kt`). Jedes Feature hat einen eigenen Schalter, STANDARDMÄSSIG AUS, und nur dort wird die nötige Erlaubnis angefragt. Einstellungen in `data/ExperimentalRepo.kt` (eigene SharedPreferences `island_experimental`, damit die Haupt-Einstellungen unberührt bleiben). Die Beobachter laufen in `service/Experimental.kt` und werden von `IslandService` gestartet/gestoppt; Banner gehen über `IslandBus.post(Notice(...))`.

| # | Feature | Idee | Status |
|---|---|---|---|
| 1 | Kalender | Banner kurz vor einem Termin ("Zahnarzt in 10 Min."), Vorlauf einstellbar, Erlaubnis READ_CALENDAR, Daten bleiben lokal (`CalendarContract.Instances`). Später: Zeile "Heute" in der Brief-Seite. | gebaut, ungetestet |
| 2 | Live-Karte für beliebige Apps | Nutzer wählt Apps, deren laufende (ongoing) Benachrichtigung wie Navi/Taxi als Live-Aktivität erscheint (`LiveApps.kind` kennt die Zusatz-Pakete). Unbekannt: wie gut Titel/Text aus fremden Apps passen. | gebaut, ungetestet |
| 3 | Screenshot-Banner | "Screenshot gespeichert" beim Auslösen eines Screenshots (`MediaStore`-Beobachter, Erlaubnis READ_MEDIA_IMAGES bzw. READ_EXTERNAL_STORAGE bis Android 12). Ideen danach: Vorschaubild, Teilen/Löschen. | gebaut (nur Banner), ungetestet |
| 4 | Erinnerungen | Kurz-Erinnerungen (Text + frei eingebbare Minuten 1–10080, Schnellknöpfe 1/10/30/60) direkt aus den Einstellungen; erscheinen als Banner. Prüfung läuft solange der Dienst läuft (kein Wecker-Receiver). | gebaut, vom Nutzer bestätigt (2026-11-30) |
| 1b | Zeile "Heute" | Nächster Termin des Tages (laufend oder kommend, ohne ganztägig) als Zeile auf der Brief-Seite "Datum und Uhrzeit" (`BriefPanel.kt`, Daten: `ExperimentalFeatures.today` StateFlow, 1-Min-Takt, Schalter `todayLine`, Erlaubnis READ_CALENDAR). | gebaut, ungetestet |
| 3b | Screenshot-Vorschau | Banner zeigt Vorschaubild (`Notice.thumb`, `MediaStore.loadThumbnail`), Antippen öffnet den Screenshot (`Notice.openUri`, `IslandOverlay` Tipp-Handler). Teilen/Löschen-Knöpfe NICHT gebaut (Notice kennt keine Knöpfe). | gebaut, ungetestet |
| 4b | Erinnerungen+ | Feste Uhrzeit (TimePickerDialog, nächstes Vorkommen) und Wiederholung einmal/täglich/wöchentlich (`Reminder.repeatDays`; wiederkehrende rücken nach dem Auslösen vor). | gebaut, ungetestet |
| 6 | Netzwechsel | Banner "Mobilfunk statt WLAN", "Kein Netz" (nach 4 s Aussetzer-Schutz), "Wieder online" (`registerDefaultNetworkCallback`, Schalter `network`). WLAN verbunden/getrennt gibt es schon in `SystemEvents` (Ereignisse). | gebaut, ungetestet |
| 5 | Mikrofon-/Kamera-Anzeige | Banner "Mikrofon in Benutzung" (`AudioManager.registerAudioRecordingCallback`) und "Kamera in Benutzung" (`CameraManager.AvailabilityCallback`). Android nennt für fremde Apps keinen Namen, nur "irgendeine App". Taschenlampe des Forks wird ignoriert. | gebaut, ungetestet |

Weitere Ideen (NICHT gebaut, nur Notiz): Benachrichtigungsverlauf mit Regeln pro App; Aufgaben aus einer Aufgaben-App; Liedtext-Feinschliff; Screenshot-Banner mit Teilen/Löschen-Knöpfen. Schon im Fork vorhanden (vom Nutzer bestätigt): Ausblenden bei Vollbild, Akku-Warnungen, Timer/Stoppuhr, Lautlos/Nicht-stören. Neue Experimente immer in dieses Untermenü, nicht in die normalen Seiten.
Neue Texte: `tr("Russisch", "English")` im Code; Deutsch in `assets/i18n/de.json` ergänzen (die anderen Tabellen fallen ohne Eintrag auf Englisch zurück, de darf Obermenge sein).

## Karte des Codes (`app/src/main/java/com/akira/island/`)
- `island/`: Compose-UI (`IslandOverlay.kt` Überlager + Gesten, `Compact.kt`, `Expanded.kt`, `GlassSurface.kt`/`IslandSurface.kt` Glas, `Banners.kt`).
- `service/`: `IslandService.kt` (Bedienungshilfe), `NotifListener.kt`, `MediaMonitor.kt`, `TimerAlarm.kt`/`ClockScreen.kt`/`LiveParser.kt` (Timer, Wecker), `IslandBackdropBlur.kt`/`BlurStrength.kt` (System-Blur), `SystemEvents.kt`, `HeadsetBatteryTracker.kt`.
- `data/Settings.kt` (alle Einstellungen), `core/Lang.kt` (Sprachen), `ui/screens/` (Einstellungsseiten, z. B. `GesturesScreen.kt`).
- Texte: `tr("Russisch", "English")` im Code, weitere Sprachen als Tabellen `assets/i18n/<code>.json` (Schlüssel = englischer Text). `TranslationAssetsTest` prüft Vollständigkeit und Platzhalter.

## Stand
- Fork gebaut, Debug-Build läuft. Vom Nutzer noch nicht getestet.
- Der Fork kann schon: seitliches Wischen = Lieder wechseln (Einstellung "Horizontaler Swipe", `SideSwipe`), Liedtexte, Antworten auf Nachrichten, Timer/Wecker, Bluetooth-/Kopfhörer-Akku, Zahlung, Navigation, Glas mit System-Blur (Regler), Gesten einstellbar.
- Auf dem Gerät zu prüfen (Dinge, die im Eigenbau Probleme machten): Timer UND Stoppuhr der nubia-Uhr-App (Paket `...alarmclock`, Zeit steckt in eigener RemoteViews, Stoppuhr-Meldung "Stoppuhr | Zeitverhalten" ohne Zeit); Bluetooth-Verbindung (z. B. "JBL Flip 5") als Anzeige; Ruckeln beim Auf-/Zuklappen (im Eigenbau: Overlay-Fenster darf beim Animieren nicht die Größe ändern); Glas-Optik nach Wunsch.
- Deutsch ist eingebaut (ungetestet auf dem Gerät): `assets/i18n/de.json` (871 Texte, Platzhalter per Skript geprüft), `AppLanguage.DE`, `Lang.codes`, `values-de/strings.xml`. Bei "Als im System" und deutschem Handy wählt die App Deutsch von selbst. Neue Texte im Code als `tr("Russisch", "English")` schreiben UND den englischen Text in ALLE Tabellen `assets/i18n/*.json` aufnehmen (`TranslationAssetsTest` verlangt gleiche Schlüssel). `whatsnew.de.md` gibt es nicht (Fallback Englisch).

## Log (neueste oben)
- 2026-12-02 Claude A: Nutzer wollte die APK ohne ZIP. `debug-apk.yml` hat jetzt einen Job `release`: nach jedem Push auf den Standard-Branch wird das Release "latest" (Tag `latest`) gelöscht und mit `LemaIsland.apk` neu angelegt. README-Download-Knopf zeigt direkt auf `releases/latest/download/LemaIsland.apk`. In-App-Update bleibt still (Tag "latest" ist nicht "neuer" als 1.7.2; Dateiname ohne "debug" wegen UpdateChecker-Filter). Nutzer sagt: APK wird nicht öffentlich beworben; Hinweis an ihn: Release im öffentlichen Repo ist für jeden abrufbar, der den Link kennt/findet.
- 2026-12-01 Claude A: Nutzer wollte Repo "unrussisch" machen und README-Download auf das eigene Repo. Gemacht: alle Links in README.md/README-RU.txt/Issue-Template zeigen auf LemaFN/LemaDynamic-2.0 (Download-Knopf -> Actions-Seite "Debug-APK (Fork)", da es keine Releases gibt; Downloads-Badge entfernt); `UpdateChecker.REPO` zeigt auf das eigene Repo (vorher Original: die App hätte dessen APK angeboten), `UpdateDownloadPolicy` erlaubt zusätzlich den eigenen Repo-Pfad. NICHT gemacht: Herkunft verstecken. Das Repo hat keine Lizenz (alle Rechte beim Originalautor), README hat jetzt eine Credits-Zeile "personal fork of ... by Akira9021"; sie bleibt stehen. Umbenennen des Projekts/App-Namens ist ok, wenn der Nutzer einen Namen nennt.
- 2026-12-01 Claude A: Nutzer: Kalender-Banner kommt vermutlich auch nicht. Statuszeile unter dem Kalender-Schalter (`ExperimentalFeatures.calLog`, alle 30 s): Erlaubnis ja/nein, nächster Termin in 24 h oder "keine gefunden". Ursache noch offen; Nutzer soll Status melden.
- 2026-12-01 Claude A: Nutzer: Screenshot-Banner kam nach der Vorschau-Änderung nicht mehr. Ursache unbekannt (kein Gerätezugriff). Maßnahmen: Vorschau-Laden mit 2-s-Timeout (Banner kommt sonst ohne Vorschau), Statuszeile unter dem Screenshot-Schalter (`ExperimentalFeatures.shotLog`: zeigt, was der Beobachter zuletzt gesehen hat). Nutzer soll nach einem Screenshot den Status vorlesen/abfotografieren.
- 2026-11-30 Claude A: 4 Erweiterungen im Untermenü (alle AUS, ungetestet): Zeile "Heute" (Brief-Seite), Screenshot mit Vorschaubild + Tippen öffnet, Erinnerungen mit Uhrzeit/Wiederholung, Netzwechsel-Banner. Neu in `Notice`: `thumb`, `openUri`; `ExperimentalSettings`: `todayLine`, `network`; `Reminder.repeatDays`; 20 Texte in de.json.
- 2026-11-30 Claude A: Nutzer bestätigt: Erinnerungen erscheinen zur eingestellten Zeit. Nutzer will weitere Ideen (Vorschlagsliste im Chat, noch nichts gebaut).
- 2026-11-30 Claude A: Beispiel-Knopf bei Mikrofon/Kamera zeigte immer Mikrofon. Jetzt: nur was eingeschaltet ist (beide an: erst Mikrofon, nach 4,5 s Kamera; keins an: Mikrofon).
- 2026-11-30 Claude A: Nutzertest: Kalender/Live-Karte/Screenshot/Mikrofon laufen auf dem Gerät. Erinnerungen: Minuten jetzt frei eingebbar (Zahlenfeld + Hinzufügen, Schnellknöpfe 1/10/30/60); Hinweistext der Live-Karte erklärt "laufende Benachrichtigung". Erinnerung selbst noch nicht bestätigt (Nutzer wartete auf die 10 Min.).
- 2026-11-29 Claude A: UNTERMENÜ "Experimentelle Features" (Funktionen -> Experimente) mit 5 Features, alle standardmäßig AUS, ungetestet: Kalender-Banner, Live-Karte für frei gewählte Apps, Screenshot-Banner, Kurz-Erinnerungen, Mikrofon-/Kamera-Anzeige. Neu: `data/ExperimentalRepo.kt`, `service/Experimental.kt` (Beobachter, Banner-Bausteine im Companion), `ui/screens/ExperimentalScreen.kt`; Verdrahtung in `IslandApp`, `IslandService`, `LiveApps.kind` (NotifListener), `Screen.EXPERIMENTAL`, Suche; Manifest: READ_CALENDAR, READ_MEDIA_IMAGES, READ_EXTERNAL_STORAGE (bis Android 12); 43 neue Texte in de.json.
- 2026-11-29 Claude A: Ursprungs-Idee `site/index.html` (erste HTML-Version "Hyper Island", vom Nutzer geschickt) + Workflow `pages.yml` -> GitHub Pages (Adresse https://lemafn.github.io/LemaDynamic-2.0/). Einmalig muss der Nutzer unter Settings -> Pages -> Source "GitHub Actions" wählen (per API vom Proxy gesperrt).
- 2026-11-29 Claude A: (1) Nutzer konnte die Debug-App nicht aktualisieren ("Paket steht in Konflikt"): jeder CI-Lauf nahm einen neuen Zufalls-Debug-Schlüssel. Jetzt feste `app/debug.keystore` (Passwort android, nur Debug, per .gitignore-Ausnahme eingecheckt) + `signingConfigs.debug`. EINMALIG muss der Nutzer die alte Debug-App deinstallieren, danach klappen Updates. (2) 86 Texte, die der Autor nie in die Tabellen aufgenommen hatte (Wecker-Editor, Shizuku/Face, Unterstützung, Blur-Seite, Netzwerk), zu de.json ergänzt; `de` hat jetzt mehr Schlüssel als die anderen Tabellen (Test angepasst: de muss Obermenge sein). Hartcodiert englisch geblieben: "Face ID", "HEX · #RRGGBB", "Open-Meteo · CC BY 4.0" (Eigennamen).
- 2026-11-29 Claude A: Deutsche Übersetzung hinzugefügt (de.json + Verdrahtung + values-de + Test erweitert).
- 2026-11-29 Claude A: Fork übernommen, Debug-Workflow + `applicationIdSuffix ".lema"` für Debug, diese Datei angelegt.
