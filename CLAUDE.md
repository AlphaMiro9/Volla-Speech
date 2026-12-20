# Volla Speech – Notizen für Claude

Offline-Spracherkennung für Android (Volla Phone). Kotlin/Jetpack Compose (Material 3 Expressive) als App,
Erkennung in Rust (`rust/volla-core`, baut auf [tinyasr](https://github.com/dkaraush/tinyasr) auf), verbunden über JNI.
Überblick über Funktionen und Architektur: `README.md`.

## Arbeitsweise

- Mit dem Nutzer auf **Deutsch** sprechen. Code, Kommentare, Commit-Messages und Gradle-/Rust-Bezeichner auf **Englisch**.
- Commit-Messages kurz, im Stil `Bereich: was sich ändert` (z. B. `Keyboard: more space below the keys`).
- **Nie direkt auf `main`.** Jede Änderung: Branch `claude/<thema>` → Pull Request (Vorlage
  `.github/pull_request_template.md`) → Pflicht-Checks `rust` und `android` grün → Squash-Merge.
  `main` ist geschützt. Gemergt wird, wenn der Nutzer es sagt.
- Sichtbare Änderungen unter „Unreleased“ in `CHANGELOG.md` eintragen (Deutsch, nutzerverständlich).
- Getestet wird auf einem echten Volla Phone (Android 16). Dinge, die nur am Gerät prüfbar sind (Mikrofon, IME,
  Assistent-Geste), klar als „ungetestet“ benennen, statt Erfolg zu behaupten.
- Neue UI-Texte in allen Sprachen ergänzen: `values/strings.xml` (Englisch) und die 73 `values-*/strings.xml`,
  sonst schlägt Lint fehl bzw. fehlen Übersetzungen.

<!-- keep-names -->
## Zwei Apps, zwei Repositories

- **Volla Speech:** `AlphaMiro9/Volla-Speech`, Paket `app.vollaspeech`. **Voilà Speech:** `AlphaMiro9/Voila-Speech`,
  Paket `app.voilaspeech`. Beide sind parallel installierbar und suchen App-Updates in ihrem eigenen Repository.
- Jeder Push auf `main` von Volla Speech wird sofort nach `main` von Voilà Speech übernommen, jeder Versions-Tag
  (`v*`) ebenso; das löst dort CI und Release aus. Es läuft nur in diese Richtung.
- Zuständig sind im Volla-Repository `.github/workflows/voila.yml`, `scripts/voila/rename.sh` („Volla Speech“ →
  „Voilà Speech“, Bezeichner → „Voila“) und `scripts/voila/sync.sh` (Merge). PRs bauen den Fork dort zur Probe mit.
- **Das „Volla Phone“ behält immer seinen Namen:** „Volla“ allein ist die Marke des Telefons, nicht die App.
- **Volla Speech ist der gemeinsame Kern**, er soll in beiden Apps gleich bleiben. Was beide Apps betrifft, nur dort
  ändern. Voilà Speech bekommt darüber hinaus eigene Zusätze; die kommen per PR nur in dessen Repository, bleiben beim
  Übernehmen erhalten und fließen nie zurück.
- **Zusätze von Voilà Speech möglichst in eigene Dateien legen** und im Kern nur mit wenigen Zeilen einhängen. Claude
  ist als Entwickler dafür verantwortlich, dass die Übernahme konfliktfrei bleibt, und löst Konflikte selbst.
- Ändern beide Seiten dieselben Zeilen, schlägt der Workflow „Voila“ fehl und Voilà Speech bleibt stehen. Dann die
  Zeilen dort per PR an die neue Fassung angleichen und den Workflow neu starten.
- Der Workflow pusht mit einem Deploy-Key (Secret `VOILA_DEPLOY_KEY` im Volla-Repository). Er darf direkt auf `main`
  von Voilà Speech pushen; ein Branch-Schutz dort muss ihn ausnehmen.
- Voilà Speech braucht für Releases eigene Secrets: `VOILA_KEYSTORE_BASE64`, `VOILA_KEYSTORE_PASSWORD`,
  `VOILA_KEY_ALIAS`, `VOILA_KEY_PASSWORD`.
- Text, der in beiden Apps gleich bleiben soll, zwischen `keep-names`-Kommentare setzen (wie dieser Abschnitt).
<!-- /keep-names -->

## Release

1. PR „Version X.Y.Z“: `versionCode` +1 und `versionName` in `app/build.gradle.kts`; in `CHANGELOG.md` „Unreleased“
   zu `## [X.Y.Z] – <Datum>` machen, neues leeres „Unreleased“ darüber, Links unten ergänzen.
2. Nach dem Merge: `git tag vX.Y.Z <merge-commit> && git push origin vX.Y.Z`.
3. `.github/workflows/release.yml` prüft Tag == `versionName`, baut, signiert mit dem Release-Schlüssel, prüft die
   Signatur und veröffentlicht das GitHub-Release mit `VollaSpeech-X.Y.Z.apk`, `.sha256` und dem CHANGELOG-Abschnitt
   als Notes. Tags mit Suffix (`vX.Y.Z-rc1`) werden Pre-Releases.
4. Signatur einer APK von Hand prüfen: `apksigner verify --print-certs <apk>`, nicht `keytool`. Die APK hat nur eine
   v2-Signatur (minSdk 29), die `keytool` nicht lesen kann.

## Bauen & Testen

```bash
# Rust-Kern (schnell, braucht kein Android SDK) – genau das prüft auch die CI
cd rust/volla-core && cargo fmt --check && cargo clippy --locked --all-targets -- -D warnings && cargo test --locked --lib

# App (braucht JDK 21, Android SDK Platform 37.2, NDK 30.0.16248370)
./gradlew :app:assembleDebug :app:lintDebug :app:testDebugUnitTest
./gradlew :app:installDebug          # auf angeschlossenes Gerät (adb)
```

- Zum Testen am Handy: Jeder PR baut das Artefakt `volla-speech-preview` (wie das Release optimiert, Paket
  `app.vollaspeech.preview`, Name „Volla Speech Test“). Es installiert sich neben der echten App, ohne sie anzufassen.
- `-Pvolla.skipRust=true` baut die App ohne Rust-Kern (nur für UI-Arbeit, Erkennung geht dann nicht).
- `volla.abis` in `gradle.properties` steuert die ABIs (`arm64-v8a` fürs Telefon, `x86_64` für den Emulator).
- Der Rust-Kern wird über `buildSrc/src/main/kotlin/CargoNdkBuild.kt` direkt mit dem NDK-clang gebaut
  (kein cargo-ndk), immer optimiert, mit 16-KB-Seitenausrichtung. Funktioniert auf Linux, macOS und Windows.
- GitHub Actions: `gradle/actions` bleibt auf v5. Ab v6 ist der Cache proprietär und verlangt die Zustimmung zu
  Gradles Nutzungsbedingungen; nur mit Freigabe des Nutzers anheben.
- **Nachbaubar:** Gleicher Quellcode ergibt überall dieselbe APK, F-Droid prüft das für Voilà Speech. Darum steht die
  Rust-Version fest in `rust-toolchain.toml` (bewusst anheben), und `CargoNdkBuild.kt` hält Ordnernamen des Rechners
  aus der Bibliothek.
- `rustfmt.toml` setzt 120 Zeichen Breite (wie der Kotlin-Code, siehe `.editorconfig`).
- **Claude-Cloud:** Die Umgebung `volla-speech` erlaubt `dl.google.com`; ihr Setup-Skript installiert SDK/NDK nach
  `/opt/android-sdk` und schreibt `local.properties`. Der Proxy antwortet bei vielen parallelen Maven-Downloads
  manchmal mit 429: dann Gradle mit `--max-workers=2` einfach erneut starten, der Cache wächst mit jedem Lauf.
  Das Release-Keystore gibt es dort nicht (nur als GitHub-Secret).

## Signierung (wichtig beim Rechnerwechsel)

- `keystore/debug.keystore` ist **absichtlich im Repo** (Alias `androiddebugkey`, Passwort `android`). Alle Rechner und
  die CI signieren Debug-Builds damit gleich, also lässt sich jeder Build über den vorherigen installieren, ohne
  Deinstallation und ohne dass die heruntergeladenen Sprachpakete verloren gehen.
  SHA-256: `12:53:02:A3:DE:72:43:89:DB:E9:C2:71:B9:95:CF:9C:25:65:2A:19:4D:A1:9D:21:6D:C6:57:57:EE:37:7C:F2`
- **Release-Schlüssel** (Alias `volla-speech`, `CN=Volla Speech, O=AlphaMiro9`), SHA-256:
  `31:24:F1:18:7A:E5:AF:9D:5F:01:81:9F:35:66:A5:D5:E8:41:20:0C:09:1B:FF:8C:CB:BF:C6:D5:09:8D:84:25`.
  Liegt als GitHub-Secrets `VOLLA_KEYSTORE_BASE64`, `VOLLA_KEYSTORE_PASSWORD`, `VOLLA_KEY_ALIAS`, `VOLLA_KEY_PASSWORD`;
  die einzige Sicherungskopie (Datei + Passwort) hat der Nutzer. Ohne ihn keine Updates mehr – nie neu erzeugen,
  ohne dass der Nutzer es ausdrücklich will.
- Lokal signiert Gradle Releases mit `keystore.properties` im Projektordner (`storeFile`, `storePassword`, `keyAlias`,
  `keyPassword`) oder den Umgebungsvariablen `VOLLA_KEYSTORE_FILE` + die drei obigen. Fehlt beides, nimmt es den
  Debug-Schlüssel. Release-Schlüssel und `keystore.properties` **nie committen** (stehen in `.gitignore`).

## Neuer Rechner einrichten

1. Git installieren (unter Windows „Git for Windows“, enthält den Credential Manager), dann
   `git clone https://github.com/AlphaMiro9/volla-speech`. Beim ersten Push meldet sich der Browser bei GitHub an.
2. Android Studio installieren; im SDK Manager „Android SDK Platform 37.2“ und „NDK (Side by side) 30.0.16248370“.
   Android Studio legt `local.properties` mit `sdk.dir` an (nicht committen).
3. JDK 21 (das von Android Studio reicht) und Rust über https://rustup.rs, Version und Targets kommen aus
   `rust-toolchain.toml`.
4. `./gradlew :app:assembleDebug` (Windows: `gradlew.bat`). Zeilenenden regelt `.gitattributes`.
5. Nur einmalig: War die App noch mit dem alten, rechnereigenen Debug-Schlüssel installiert, einmal deinstallieren
   und neu installieren. Danach passen alle Builds zusammen.

## Wo was liegt

- `app/src/main/kotlin/app/vollaspeech/`
  - `ime/` Sprach-Tastatur (`VoiceImeService`, `VoiceKeyboard`)
  - `recognizer/` `ACTION_RECOGNIZE_SPEECH`-Overlay, System-`RecognitionService`, Hinweis bei fehlender Sprache
  - `assist/` Assistent-Eintrag (Diktieren in die Zwischenablage), `tile/` Schnelleinstellungen-Kachel
  - `engine/` Mikrofon-Thread und JNI-Brücke zum Rust-Kern
  - `models/` Sprachpaket-Katalog, Downloads/Installation, automatische Updates
  - `settings/` DataStore-Einstellungen, `ui/` Compose-Oberfläche (`voice/VoiceOrb`, `main/`, `theme/`)
- `rust/volla-core/src/` `engine.rs` (Sessions, Modell-Cache), `lid.rs` (welche Sprache gesprochen wird: tinylid aus tinyasr),
  `install.rs` (Hash-Prüfung, entpacken), `jni_api.rs` (JNI, JSON rein/raus), `audio.rs`, `text.rs`
- tinyasr ist in `rust/volla-core/Cargo.toml` auf einen Commit festgelegt; Modelldateien werden per git-Blob-SHA-1
  gegen das tinyasr-Repo geprüft.
