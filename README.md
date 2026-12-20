# Volla Speech

Offline-Spracherkennung für Android: nativ in Kotlin mit **Material 3 Expressive**, Erkennung in **Rust**.
Keine Cloud, kein Konto, kein Tracking. Nach dem einmaligen Download eines Sprachpakets braucht die
Erkennung kein Netz mehr.

- **Sprach-Tastatur (IME):** Volla Speech hört sofort zu und schreibt live ins Textfeld. Löschen (halten wiederholt,
  nach links wischen markiert wortweise) und Enter, ohne dass das Zuhören endet; Enter halten öffnet die Emoji-Auswahl. Die Sprache
  lässt sich direkt in der Tastatur wählen; die Tastatur-Taste bringt dich zurück zur vorherigen Tastatur.
- **„Spracheingabe anfordern“** (`RecognizerIntent.ACTION_RECOGNIZE_SPEECH`): Ein Sheet gleitet über die App,
  hört zu, beendet sich selbst, wenn du fertig bist, und gibt den Text zurück.
- **System-Spracherkennung** (`SpeechRecognizer` / `RecognitionService`) für Apps, die die Plattform-API nutzen.
  Auf Systemen ohne eigene „Spracheingabe“-Auswahl (z. B. Android 16 auf dem Volla Phone) ist Volla Speech als
  **Assistent-App** wählbar; die Assistent-Geste startet dann das Diktieren in die Zwischenablage.
  Übernimmt das System den Erkenner dabei nicht, lässt er sich per ADB setzen:
  `adb shell settings put secure voice_recognition_service app.vollaspeech/.recognizer.VollaRecognitionService`
- **Schnelleinstellungen-Kachel** „Diktieren“: überall sprechen, der Text landet in der Zwischenablage.
- **Sprachen** wie in einer Sprachauswahl: jede Sprache einzeln, „Herunterladen“ / „Auswählen“, oder
  „Automatisch erkennen“ unter allen heruntergeladenen Sprachen. Mit Suche.
- **Wörterbuch:** eigene Wörter (Namen, Fachwörter), die die Erkennung bevorzugt, wenn etwas ähnlich klingt. Wer ein Wort
  mit der normalen Tastatur verbessert, kann es danach in der Sprach-Tastatur direkt übernehmen.
- **Aufnahme in Text:** Sprachnachrichten, Aufnahmen und Videos teilen oder auswählen und lesen; Videos spielen mit
  Untertiteln, die sich als SRT-Datei speichern lassen.
- **Live-Untertitel:** Schnelleinstellungen-Kachel, die in einem kleinen Fenster mitschreibt, was andere Apps abspielen
  (nur Apps, die das Mitschneiden erlauben).
- **Updates:** Die Sprachpakete werden automatisch aktuell gehalten (Standard: monatlich, nur im WLAN; einstellbar).
  Jedes neue Modell wird geprüft und nur übernommen, wenn die App es laden kann.
- **App-Updates** kommen aus der Quelle der Installation: F-Droid und Zapstore öffnen sich mit der App-Seite. Von GitHub
  installiert, lädt die App die neue Version auf Tippen selbst, prüft sie (SHA-256, Schlüssel) und installiert sie.
- Fordert eine App eine Sprache an, die nicht heruntergeladen ist, erscheint ein Hinweis mit Download statt
  eines stillen Wechsels zu einer anderen Sprache.
- Neue Sprachpakete von tinyasr erscheinen nach der nächsten Update-Suche von selbst in der Sprachenliste.
- Oberfläche in allen 73 Sprachen der Modelle (Kurdisch als Kurmandschi und Sorani).

## Architektur

```
app/ (Kotlin, Jetpack Compose, Material 3 Expressive)
├─ ime/VoiceImeService        Sprach-Tastatur, Live-Text als Composing-Text, Zurück zur Tastatur
├─ recognizer/RecognizeActivity   ACTION_RECOGNIZE_SPEECH-Overlay
├─ recognizer/VollaRecognitionService  System-SpeechRecognizer
├─ engine/Recognizer, MicRecorder     AudioRecord-Thread (URGENT_AUDIO) → JNI → Rust
├─ models/ModelRepository     fortsetzbare Downloads, Prüfung, Installation
└─ ui/voice/VoiceOrb          morphende MaterialShapes, reagiert auf die Stimme
rust/volla-core (Rust)
├─ engine.rs   Sessions auf Worker-Thread, warmer Modell-Cache, Sprachwechsel mit Re-Dekodierung
├─ lid.rs      Spracherkennung mit tinylid (Teil von tinyasr), eigener Thread
├─ install.rs  git-blob-SHA-1-Prüfung und gunzip, atomar
└─ jni_api.rs  JNI-Oberfläche (JSON rein/raus, short[] PCM)
```

Erkennung: [tinyasr](https://github.com/dkaraush/tinyasr) (Zipformer2-Transducer, Silero VAD, Satzende-Kopf,
Zeichensetzung, Absätze). Jede Modelldatei wird per git-Blob-Hash geprüft: Sie wird nur akzeptiert, wenn sie Byte für Byte der Datei im
tinyasr-Repository entspricht (zunächst ein festgelegter Commit, danach der neueste, den die Update-Prüfung findet).

## Berechtigungen

`RECORD_AUDIO` (nur während des Diktierens), `INTERNET` (nur für Download und Update der Sprachpakete und der App von
GitHub, nur HTTPS; aus F-Droid installiert, fragt die App dort nach neuen Versionen), `ACCESS_NETWORK_STATE` (damit
automatische Updates auf WLAN warten) und `REQUEST_INSTALL_PACKAGES` (damit die App sich auf Wunsch selbst aktualisiert,
wenn sie nicht aus einem Store stammt). Kein Backup, keine Analytics.
Einziger Hintergrundjob ist die Update-Prüfung, abschaltbar in den Einstellungen.

## Bauen

Voraussetzungen: JDK 21, Android SDK (Platform 37.2), NDK `30.0.16248370`, Rust über https://rustup.rs. Version und Targets stehen in
`rust-toolchain.toml` und installieren sich beim ersten Build selbst.

```
./gradlew :app:assembleDebug
```

Debug-Builds werden auf jedem Rechner und in der CI mit demselben Schlüssel (`keystore/debug.keystore`) signiert,
damit ein neuer Build ohne Deinstallation über den alten passt. Für Release-Builds mit eigenem Schlüssel eine
`keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) im Projektordner anlegen; sie wird nie
committet.

## Mitarbeit und Releases

Änderungen laufen über Pull Requests; `main` nimmt sie erst an, wenn die CI (Rust: Format, Clippy, Tests; Android:
Build, Lint, Unit-Tests) grün ist. Ein Tag `vX.Y.Z` baut, signiert und veröffentlicht das Release automatisch
(`.github/workflows/release.yml`), die Release-Notes kommen aus [`CHANGELOG.md`](CHANGELOG.md).

Gradle baut den Rust-Kern automatisch (`cargoBuild`, ohne cargo-ndk, 16-KB-Seiten-Alignment).
ABIs über `volla.abis` in `gradle.properties`. Nur Kotlin bauen: `-Pvolla.skipRust=true`.

Rust-Tests und Ende-zu-Ende-Test am Desktop:

```
cd rust/volla-core
cargo test --lib
cargo run --release --example stream_wav -- config.json audio.wav --realtime
```

## Lizenz

GPL-3.0-or-later, wie tinyasr und seine Modelle. Modelle trainiert u. a. auf YODAS v3 (CC BY 3.0),
VAD: Silero VAD (MIT).
