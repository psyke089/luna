# Luna

Leeres Android-Projekt mit Kotlin und Jetpack Compose, orientiert an Trazo.
Paket: `app.luna`; mindestens Android 7.0 (API 24), compile/target SDK 37.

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
