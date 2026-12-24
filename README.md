# Luna

Mondphasen für Android ab 7.0 (API 24), geschrieben in Kotlin mit Jetpack Compose.
Paket `app.luna`, compile/target SDK 37.

**Heute** zeigt die laufende UTC-Stunde in lokaler Zeit. Für andere Tage wählt
Luna das Stundenbild, das dem Ortsmittag am nächsten liegt. Ein Tipp auf den
Mond öffnet die Zoomansicht. Über die Pfeile, den Kalender oder die nächsten
Hauptphasen lässt sich ein anderer Tag auswählen.

## NASA-Daten und Offlinebetrieb

Die Bilder stammen aus [Moon Phase and Libration](https://science.nasa.gov/svs/moon-phase-and-libration-2026/)
von NASA’s Scientific Visualization Studio, Ernie Wright. Sie zeigen den Mond
geozentrisch mit Norden oben. Das [Dial-a-Moon-Verzeichnis](https://science.nasa.gov/specials/apps/dial-a-moon/jsons/manifest.json)
liefert die verfügbaren Jahre und die Pfade zu den stündlichen Messwerten.
Luna prüft monatlich auf neue Serien und behält die letzte gültige Liste.
Für die Hauptphasen vergleicht Luna die Beleuchtung benachbarter Tage.
Die angezeigten Daten sind daher Näherungen.

- Beim ersten Öffnen braucht Luna Internetzugang. Die Jahresdaten belegen
  rund 2,1 MB pro Jahr. Bei einem Jahreswechsel kann die Vorschau der nächsten
  Phasen auch die Daten des Folgejahrs benötigen.
- Ohne Jahresdownload liest Luna per HTTP-Teilabruf das benötigte Bild aus
  der unbeschrifteten 4K-MP4-Datei. Der mittige Ausschnitt hat 2160 × 2160 Pixel.
  Bei fehlender 4K-Unterstützung oder einem Fehler verwendet Luna das
  quadratische NASA-JPEG mit 730 × 730 Pixeln. Der private Bildcache fasst
  128 MiB. Bei Platzbedarf weichen die am längsten ungenutzten Bilder.
  Android kann diesen Cache ebenfalls freigeben.
- Der Downloadpfeil speichert die 4K-Serie des ausgewählten UTC-Jahres im
  privaten App-Speicher außerhalb des Caches. Für 2026 sind das 8.760 Bilder
  in einer Datei mit 315.145.101 Bytes. Bei 30 Bildern pro Sekunde entspricht
  jedes Einzelbild einer Stunde ab dem 1. Januar um 00:00 UTC. Schaltjahre
  enthalten 8.784 Bilder. Die Wiedergabe einzelner Bilder erfordert einen
  4K-Decoder. Vor der Freigabe prüft Luna Dateigröße, Videospur und Laufzeit.
  Bei einem Fehler in der Abschlussprüfung bleibt die Datei für einen
  weiteren Prüfversuch erhalten. „Neu laden“ startet den Download von vorn.
- Ein unterbrochener Download lässt sich über den Pfeil fortsetzen. Das
  Häkchen öffnet die Option zum Löschen des Jahresdownloads. Ein neues
  Jahr wird separat heruntergeladen.

## Entwicklung und Build

Die gemeinsame Android-Devshell stellt JDK 21, das Android SDK und den für
NixOS benötigten AAPT2-Override bereit:

```sh
nix develop ~/devshells/android
./tools/verify
```

`./tools/verify` führt JVM-Tests, Android-Lint und den Debug-Build aus. Das
APK liegt anschließend unter `app/build/outputs/apk/debug/app-debug.apk`.
Gradle 9.9.1 wird über den enthaltenen Wrapper verwendet. Außerhalb der
Devshell benötigt das Projekt JDK 21, Android SDK Platform 37 und
Build Tools 36.0.0; `tools/install-android-sdk.sh` installiert die SDK-Pakete.

## CI und Releases

GitHub Actions prüft Pushes auf `main` und erstellt bei manueller Ausführung
ein signiertes Vorschau-APK. Ein Tag `v<versionName>` veröffentlicht ein
signiertes APK und dessen SHA-256-Prüfsumme als GitHub Release. Die Version
steht in `app/build.gradle.kts`.

Der Release-Schlüssel liegt außerhalb des Projekts unter
`~/.android/keys/luna/`. GitHub Actions verwendet die Secrets
`LUNA_KEYSTORE_B64`, `LUNA_STORE_PASSWORD`, `LUNA_KEY_ALIAS` und
`LUNA_KEY_PASSWORD`. Den Schlüssel und seine Zugangsdaten sicher separat
sichern: Ohne sie lassen sich veröffentlichte Installationen nicht mehr mit
derselben Signatur aktualisieren. Schlüssel und Zugangsdaten gehören nicht ins
Repository.
