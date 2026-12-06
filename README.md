# Volla Speech

Offline-Spracherkennung für Android: nativ in Kotlin mit **Material 3 Expressive**, Erkennung in **Rust**.
Keine Cloud, kein Konto, kein Tracking. Nach dem einmaligen Download eines Sprachpakets braucht die
Erkennung kein Netz mehr.

- **Sprach-Tastatur (IME):** Die Mikrofontaste deiner Tastatur wechselt zu Volla Speech. Die App hört sofort zu,
  schreibt live ins Textfeld, und die Tastatur-Taste bringt dich zurück zur vorherigen Tastatur.
- **„Spracheingabe anfordern“** (`RecognizerIntent.ACTION_RECOGNIZE_SPEECH`): Ein Sheet gleitet über die App,
  hört zu, beendet sich selbst, wenn du fertig bist, und gibt den Text zurück.
- **System-Spracherkennung** (`SpeechRecognizer` / `RecognitionService`) für Apps, die die Plattform-API nutzen.
  Auf Systemen ohne eigene „Spracheingabe“-Auswahl (z. B. Android 16 auf dem Volla Phone) ist Volla Speech als
  **Assistent-App** wählbar; die Assistent-Geste startet dann das Diktieren in die Zwischenablage.
  Übernimmt das System den Erkenner dabei nicht, lässt er sich per ADB setzen:
  `adb shell settings put secure voice_recognition_service app.vollaspeech/.recognizer.VollaRecognitionService`
- **Schnelleinstellungen-Kachel** „Diktieren“: überall sprechen, der Text landet in der Zwischenablage.
- **Sprachen** wie in einer Sprachauswahl: jede Sprache einzeln, „Herunterladen“ / „Auswählen“, oder
  „Automatisch erkennen“ unter allen heruntergeladenen Sprachen.

## Warum es schnell ist

| | übliche Spracherkennung | Volla Speech |
|---|---|---|
| Start | Mikrofon erst, wenn das Modell geladen ist | Aufnahme startet im selben Frame, das Modell lädt parallel (oder ist schon warm) |
| Netz | Upload und Server-Antwort | 0 ms, alles lokal |
| Zwischentext | alle paar hundert ms | Streaming-Pass mit Wörtern beim Sprechen, Neu-Dekodierung mit vollem Kontext an Pausen |
| Endergebnis | Warten auf Server | **≈ 70–140 ms** nach dem Stopp (gemessen, siehe unten) |
| Rechenkerne | – | int4-Gewichte, ARM i8mm/dotprod per Laufzeit-Erkennung, bis zu 4 Threads |

Gemessen am Desktop (Windows ARM64) mit `examples/stream_wav.rs` in Echtzeit, 40-ms-Chunks wie in der App:

```
Deutsch  (Start auf Englisch, automatischer Wechsel nach ~3 s): erstes Wort nach 330 ms, Endergebnis 72 ms nach Stopp
Englisch: erstes Wort nach 325 ms, Endergebnis 120 ms nach Stopp
Italienisch: Endergebnis 140 ms nach Stopp, Transkripte jeweils fehlerfrei
```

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
├─ lid.rs      tinylid (60 Sprachen) über wasmi, eigener Thread
├─ install.rs  git-blob-SHA-1-Prüfung und gunzip, atomar
└─ jni_api.rs  JNI-Oberfläche (JSON rein/raus, short[] PCM)
```

Erkennung: [tinyasr](https://github.com/dkaraush/tinyasr) (Zipformer2-Transducer, Silero VAD, Satzende-Kopf,
Zeichensetzung, Absätze). Alle Modelldateien sind auf einen tinyasr-Commit festgelegt und werden per
git-Blob-Hash geprüft. Eine Datei wird nur akzeptiert, wenn sie Byte für Byte der Datei in diesem Commit entspricht.

## Berechtigungen

Nur zwei: `RECORD_AUDIO` (nur während des Diktierens) und `INTERNET` (nur für den Download der Sprachpakete von
`raw.githubusercontent.com`, nur HTTPS). Kein Backup, keine Analytics, keine Hintergrunddienste.

## Bauen

Voraussetzungen: JDK 21, Android SDK (Platform 37.2), NDK `30.0.16248370`, Rust (stable) mit den Targets:

```
rustup target add aarch64-linux-android x86_64-linux-android
./gradlew :app:assembleDebug
```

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
