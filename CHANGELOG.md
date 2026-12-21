# Changelog

Alle nennenswerten Änderungen an Volla Speech. Format nach [Keep a Changelog](https://keepachangelog.com/de/1.1.0/),
Versionen nach [Semantic Versioning](https://semver.org/lang/de/). Der Abschnitt einer Version wird beim Release
automatisch zu den Release-Notes auf GitHub.

## [Unreleased]

## [0.9.7] – 2026-12-21

- **Kein erfundenes „Danke“ mehr:** Auf Slowenisch, Kroatisch und Bosnisch stand nach dem Stoppen fast immer ein
  „Hvala“ am Ende, manchmal auch blass am Anfang. Auf Indonesisch und Malaiisch war es „Terima kasih“. Die App prüft
  jetzt, ob dort wirklich jemand gesprochen hat.

## [0.9.6] – 2026-12-20

- Für dich ändert sich nichts. Die App lässt sich jetzt von anderen exakt nachbauen. So kann jeder prüfen, dass die
  fertige Datei wirklich aus dem offenen Quellcode stammt.

## [0.9.5] – 2026-12-20

- **Mikrofon wird immer freigegeben:** Liefert das Mikrofon des Telefons keinen Ton, blieb die Aufnahme bisher hängen,
  und jeder neue Versuch öffnete eine weitere. Jetzt versucht die App es auf einem zweiten Weg und sagt sonst klar, dass
  kein Ton ankommt.
- **Kurze Sätze in der richtigen Sprache:** Bei automatischer Sprache prüft die App am Ende noch einmal, was gesprochen
  wurde. Bisher konnte ein kurzer Satz in der falschen Sprache stehen oder ganz fehlen.
- **Weniger ausgelassene Wörter:** Bei undeutlicher Sprache fehlten öfter ganze Satzteile. Die Suche arbeitet jetzt wie
  in der Demo von tinyasr. Wer eigene Wörter im Wörterbuch hat, behält die bisherige, nur sie beachtet das Wörterbuch.
- **Die richtige Sprache zu Beginn:** Die App merkt sich nur noch Sprachen, die sie sicher erkannt hat. Einmal falsch
  geraten, fing sie sonst auch das nächste Mal falsch an.
- **Zurück-Geste:** Seiten folgen dem Finger nun in beide Richtungen, auch von rechts, und „Aufnahme in Text“ macht mit.
- **Automatik auf einen Blick:** Findet die App die Sprache selbst, zieht sich beim Zuhören langsam eine Linie um den
  Sprachknopf, und die Sterne funkeln. Danach bleibt ein stiller Ring.
- **Live-Untertitel beginnen schneller:** Die Erkennung lädt schon beim Einschalten, nicht erst beim ersten Wort.

## [0.9.4] – 2026-12-19

- **Acht weitere Sprachen von Anfang an:** Amharisch, Baschkirisch, Belarussisch, Kurdisch, Mongolisch, Tadschikisch,
  Tatarisch und Turkmenisch stehen gleich nach der Installation bereit, ohne vorherige Update-Suche. Auch die App
  selbst gibt es jetzt in diesen Sprachen. Persisch und Bengalisch bekommen ihre neueren, eigenen Pakete.
- **Das richtige Paket beim ersten Start:** Der Knopf nennt jetzt die Sprache des Telefons, auch wenn ein Paket mehrere
  enthält. Gibt es für sie kein Modell, wird Englisch angeboten.

## [0.9.3] – 2026-12-19

- **Wörterbuch:** Auf der Startseite lassen sich eigene Wörter eintragen, etwa Namen und Fachwörter. Die Erkennung
  bevorzugt sie, wenn etwas ähnlich klingt. Sie bleiben auf dem Gerät.
- **Verbessertes Wort merken:** Wer ein falsch verstandenes Wort mit der normalen Tastatur verbessert und zurückkommt,
  kann es in der Sprach-Tastatur mit einem Tippen ins Wörterbuch übernehmen.
- **Aufnahme in Text:** Sprachnachrichten, andere Aufnahmen und Videos lassen sich in Text umwandeln: aus einer anderen
  App heraus teilen oder auf der Startseite auswählen. Alles bleibt auf dem Gerät.
- **Videos mit Untertiteln:** Ein Video spielt gleich mit seinen Untertiteln ab; ein Tippen auf einen Satz springt an
  die Stelle. Nach oben wischen zeigt es im Vollbild, nach unten wischen schließt es. Die Untertitel lassen sich als
  SRT-Datei speichern.
- **Live-Untertitel:** Eine neue Schnelleinstellungs-Kachel oder der Schalter unter „Aufnahme in Text“ zeigt in einem kleinen, verschiebbaren Fenster mit, was in
  Videos und anderen Apps gesprochen wird. Android fragt bei jedem Einschalten nach; verwendet wird nur der Ton, und er
  bleibt auf dem Gerät. Apps, die das Mitschneiden verbieten, bleiben ohne Untertitel.
- **Einrichtung klarer:** Das Festlegen als Tastatur hat zwei Knöpfe, „Tastatur aktivieren“ und „Tastatur auswählen“.
  Nach dem Aktivieren geht es von selbst zurück in die App. Der Fortschritt steht als ruhige Leiste oben statt als
  bewegte Welle.
- **Schneller und sparsamer:** Die automatische Spracherkennung entscheidet rund dreimal so schnell, welche Sprache
  gesprochen wird, und das Laden eines Sprachmodells braucht gut ein Drittel weniger Arbeitsspeicher.

## [0.9.2] – 2026-12-18

- **Wörter sofort, unsichere blass:** Beim Diktieren steht jedes Wort sofort da. Was die Erkennung noch ändern könnte,
  erscheint blass und wird voll, sobald es feststeht; so ist der Text schnell und trotzdem ruhig zu lesen. In
  Webseiten zeigen manche Browser die blassen Wörter normal an.
- **Hautton wählen:** Langes Drücken auf ein Emoji mit Hauttönen öffnet eine Leiste mit allen Tönen. Finger hinschieben
  und loslassen oder antippen; der gewählte Ton steht danach gleich im Emoji-Raster.
- **Emojis gleiten herein:** Die Emoji-Tastatur springt beim Öffnen nicht mehr hoch, sie gleitet von unten herein.
- **Weiter am Ende nach einer Korrektur:** Wechselt man zum Verbessern eines Wortes kurz zur normalen Tastatur und
  zurück, geht das Diktat am Ende des Textes weiter statt an der verbesserten Stelle.
- **Cursor bleibt, wo man tippt:** Tippt man beim Diktieren in den Text, springt der Cursor nicht mehr ans Ende zurück;
  das Diktat hält an und geht nach dem nächsten Antippen an dieser Stelle weiter.
- **Kein Zusammenkleben:** Diktiert man mitten in einen Text, kommt nach dem letzten Wort ein Leerzeichen.

## [0.9.1] – 2026-12-17

- **Text erscheint schneller:** Beim Diktieren hält die App nur noch das neueste Wort kurz zurück, bis das nächste folgt oder man eine Pause macht. In 0.9.0 wartete sie mit jedem Wort gut eine Sekunde.
- **Verständliche Meldung:** Nimmt GitHub gerade keine Anfragen mehr an, steht beim Suchen nach Updates nicht mehr „HTTP 403“, sondern die Bitte, es später noch einmal zu versuchen.

## [0.9.0] – 2026-12-17

- **Ruhiger Text beim Diktieren:** Wörter erscheinen erst, wenn die Erkennung sich sicher ist. Bisher standen die neuesten Wörter sofort da und änderten sich noch mehrmals. Beim Beenden ist wie bisher sofort der ganze Text da.
- **Nachricht gesendet, Text weg:** Sendet man eine Nachricht, während die Tastatur noch zuhört, schreibt sie den gesendeten Text nicht mehr ins leere Feld. Sie hört weiter zu, für die nächste Nachricht.
- **Automatische Sprache:** Welche Sprache gesprochen wird, erkennt jetzt der Erkennungskern selbst. Das geht deutlich schneller als bisher und braucht eine Datei weniger beim ersten Download.
- **Weniger Akkuverbrauch:** Der Mikrofonknopf bewegt sich nur noch, während die App zuhört oder den Text fertigstellt. Bisher lief seine Animation, solange die Tastatur offen war.
- **Lange Diktate:** Sobald die Sprache feststeht, behält die App die Aufnahme nicht mehr im Arbeitsspeicher.
- **Schneller bereit:** Beim Öffnen der App oder der Tastatur wird das Sprachmodell nur noch einmal geladen statt zwei- bis dreimal.
- **Mikrofon geht sicher aus:** Wer das Diktierfenster oder die Tastatur sofort wieder schließt, lässt das Mikrofon nicht mehr versehentlich an. Das gilt auch, wenn die Erkennung einen Fehler meldet.
- **Text ohne Verzögerung:** Am Ende eines Satzes erschien der Text manchmal erst beim Weitersprechen.
- **Diktieren in anderen Apps:** Apps bekommen keine Zwischenergebnisse aus späteren Aufnahmen mehr.
- **Richtige Meldung:** Ist das Mikrofon belegt, steht dort nicht mehr, die Berechtigung fehle.
- **Weitere Korrekturen:** Ein gerade gelöschtes Sprachpaket taucht nicht wieder auf, Updates mit unpassenden Dateien werden nicht immer wieder geladen, und lange Wörter lassen den Text nicht mehr springen.

## [0.8.0] – 2026-12-15

- Erkennung und Tastatur sind unverändert gegenüber 0.7.0. Die neue Nummer hält beide Schwester-Apps auf demselben Stand.

## [0.7.0] – 2026-12-15

- **Kein Punkt nach einem einzelnen Wort:** Wer nur ein Wort diktiert, etwa einen Namen oder einen Suchbegriff, bekommt es ohne Punkt. Spricht man weiter, erscheint der Punkt wieder, falls der Satz dort zu Ende war. „?“ und „!“ bleiben.

## [0.6.0] – 2026-12-13

- **Mikrofontaste anderer Tastaturen:** Sie öffnet wieder die Sprach-Tastatur. Das ging seit 0.3.0 zum Beispiel mit der Android-Tastatur (AOSP) nicht mehr.

## [0.5.0] – 2026-12-13

- **Tastatur in der App-Sprache:** Wer der App in den Android-Einstellungen eine eigene Sprache gibt, sieht jetzt auch die Sprach-Tastatur in dieser Sprache.
- **Beta-Versionen:** Wer eine Beta installiert hat, bekommt die fertige Version als Update angezeigt.
- **App-Updates:** Gibt es eine neue Version, lädt die App sie auf Tippen selbst herunter, prüft sie und installiert sie nach deiner Bestätigung. Stammt sie aus einem Store, öffnet sie ihn stattdessen.

## [0.4.0] – 2026-12-13

**Wichtig:** Ab dieser Version signiert GitHub Actions die Releases mit einem eigenen Release-Schlüssel.
Wer 0.3.0 oder älter installiert hat, muss die App einmal deinstallieren und neu installieren (Sprachpakete
danach neu herunterladen). Danach lassen sich alle weiteren Versionen direkt drüber installieren.

- Releases werden automatisch gebaut, signiert und mit SHA-256-Prüfsumme veröffentlicht.
- **Voilà Speech:** Schwester-App mit eigenem Repository und eigenen Updates. Sie übernimmt jede Änderung automatisch und lässt sich parallel installieren.
- **Emoji-Auswahl** in der Tastatur, mit Kategorien und zuletzt verwendeten Emojis:
  - Enter lange drücken öffnet sie. In den Einstellungen lässt sich zusätzlich eine eigene Emoji-Taste über der Tastatur-Taste einschalten.
  - Ein Emoji gedrückt halten zeigt es vergrößert. Mit dem Finger weitergleiten vergrößert das jeweils darunterliegende, Loslassen fügt es ein.
  - Mikrofon, Kategorien und Löschen liegen in einer Leiste unten, darüber ist alles Platz für Emojis. Die Kategorien lassen sich seitlich scrollen. Antippen, Gleiten und Kategoriewechsel sind spürbar.
  - Das Diktat pausiert, solange die Auswahl offen ist, und geht danach weiter.
- **Löschen:** Nach links wischen markiert Emojis jetzt einzeln statt alle auf einmal und löst nicht mehr die Zurück-Geste aus.
- **Passende Tastatur:** Die Tastatur-Taste öffnet die vorherige Tastatur in der Sprache, in der du diktiert hast. Hat sie diese Sprache nicht, bleibt es bei der zuletzt verwendeten.
- **Text auswählen beim Diktieren:** Wer im Textfeld etwas markiert, behält die Markierung, das Diktat pausiert. Ein Tipp auf die Form startet es wieder, das Gesprochene ersetzt dann den markierten Text.
- **Flüssigere Animationen** in der Tastatur, vor allem beim Zuhören und beim Öffnen der Emoji-Auswahl.
- **Startseite:** Die Sprachen stehen jetzt hervorgehoben über „Mehr aus Volla Speech“, und der Titel steht auf gleicher Höhe wie das Zahnrad.
- **Einrichtung:** Der Schritt „Tastatur“ erscheint nicht mehr bei jedem Öffnen der App, und während der Einrichtung ist der Sprachen-Eintrag ausgeblendet.
- **14 neue Sprachpakete mit 34 Sprachen**, darunter Niederländisch, Schwedisch, Norwegisch, Dänisch, Finnisch, Ungarisch, Rumänisch, Griechisch, Hebräisch, Japanisch, Kantonesisch, Thailändisch, Tamil und Bengalisch. Verbesserte Pakete für Koreanisch und Vietnamesisch.
- **Künftige Sprachen erscheinen von selbst:** Veröffentlicht tinyasr neue Sprachpakete, zeigt die Sprachenliste sie nach der nächsten Update-Suche an, ohne App-Update.
- **Oberfläche in 65 Sprachen:** auch in allen neu hinzugekommenen.
- **Zurück-Geste mit Vorschau** auf allen Seiten und im Diktierfenster.
- **Mehr Abstand unter der Tastatur**, wenn das Handy Navigationstasten oder gar keine Leiste zeigt.

**Getestet** auf SHIFTphone 8. Noch nicht am Gerät geprüft: die Spracherkennung in den neuen Sprachen, die neuen Übersetzungen der Oberfläche und der Abstand bei Navigationstasten.

## [0.3.0] – 2026-12-07

- **Einstellungen** über das Zahnrad oben rechts:
  - Einrichtung von Tastatur, System-Spracheingabe und Kachel, auch wenn sie ausgeblendet wurden.
  - Automatische Update-Suche: aus, täglich, wöchentlich, alle zwei Wochen oder monatlich (Standard).
  - Download über mobile Daten (standardmäßig aus).
- **Updates:** Sprachpakete werden automatisch aktualisiert. Das alte Paket bleibt aktiv, bis das neue geprüft ist. Eine neue App-Version erscheint als Hinweis auf der Startseite.
- **Tastatur:**
  - Löschen gedrückt halten löscht fortlaufend und immer schneller.
  - Nach links wischen auf Löschen markiert Wort für Wort, beim Loslassen wird die Markierung gelöscht.
  - Enter beendet das Zuhören nicht mehr.
  - Hinweise sind entfallen.
  - Volla Speech erscheint jetzt in der Tastaturauswahl des Systems.
  - Die Einrichtung als Tastatur ist Teil des Onboardings.
- **Absturz behoben** beim Tastaturwechsel über die Weltkugel.
- **Sprachauswahl** auch in der Demo der App und im Diktierfenster für andere Apps.
- **Fehlende Sprache:** Fordert eine App eine Sprache an, die nicht installiert ist, erscheint ein klarer Hinweis mit Download-Knopf, statt still auf eine andere Sprache zu wechseln.
- **Sprachliste** mit Suche und Aktualisieren-Knopf.
- **Oberfläche in 31 Sprachen**, allen Sprachen der Modelle.
- **Leistungsoptionen entfernt:** Es läuft immer mit den besten Einstellungen.

**Getestet** auf SHIFTphone 8 und Volla Phone Quintus (Android 16).

**Hinweis:** Wie die bisherigen Versionen mit Debug-Schlüssel signiert, lässt sich also direkt über 0.2.0 installieren.

## [0.2.0] – 2026-12-06

- **Geführte Einrichtung:** Beim ersten Start führt die App Schritt für Schritt durch Mikrofon, Sprache und Tastatur. Erledigte Schritte verschwinden, optionale Extras (System-Spracheingabe, Kachel) lassen sich ausblenden.
- **Form bedienen:** Tippen startet, nochmal Tippen beendet. Gedrückt halten heißt sprechen, solange man hält. Ein Hinweis darunter erklärt das.
- **Aufnahme-Optik:** Beim Aufnehmen wird die Form kräftig in den Material-You-Farben und leuchtet mit der Stimme mit. Die Statusanzeige ist dadurch entfallen.
- **Kopieren-Knopf** oben rechts, sobald Text da ist.
- **Tastatur:**
  - Der Text geht direkt ins Textfeld, die Tastatur zeigt ihn nicht noch einmal und ist dadurch kompakter.
  - Enter- und Löschtaste sitzen rechts neben der Form, die Leertaste ist entfallen.
  - Über den Sprach-Knopf lässt sich im Pop-up eine Sprache oder „Automatisch erkennen“ wählen.
- **Sprachen-Seite** im Stil einer Liste: Automatisch erkennen, Herunterladen/Auswählen je Sprache, Löschen per langem Druck.
- **Schnelleinstellungen-Kachel** „Diktieren“ lässt sich direkt aus der App hinzufügen (Android 13+).
- **Sprachstart:** Die Erkennung beginnt mit der zuletzt gehörten Sprache, sonst mit der Handysprache.

**Getestet** auf SHIFTphone 8 und Volla Phone Quintus (Android 16).

**Hinweis:** Wie 0.1.0 mit Debug-Schlüssel signiert, lässt sich also direkt über 0.1.0 installieren.

## [0.1.0] – 2026-12-06

Erste Version: Offline-Spracherkennung für Android, Kotlin + Material 3 Expressive, Erkennung in Rust (tinyasr).

**Neu**
- Sprach-Tastatur: Mikrofon-Taste der Tastatur → Volla Speech hört sofort zu, Live-Text im Textfeld, Tastatur-Taste wechselt zurück
- Overlay für `ACTION_RECOGNIZE_SPEECH` und System-`RecognitionService`
- Als Assistent-App wählbar (Android 16 auf dem Volla Phone hat keine eigene Spracheingabe-Auswahl)
- Schnelleinstellungen-Kachel „Diktieren“ (Text in die Zwischenablage)
- Sprachen einzeln herunterladen/auswählen oder automatisch erkennen (15 Sprachpakete, je ~30 MB, per git-Blob-Hash geprüft)
- Nur zwei Berechtigungen: Mikrofon und Internet (nur für den Download der Sprachpakete)

**Getestet** auf Volla Phone Quintus (Android 16): Tastatur, Overlay, Kachel, deutsche Erkennung mit automatischer Spracherkennung.

**Hinweise**
- Die APK ist mit einem Debug-Schlüssel signiert (noch kein eigener Release-Schlüssel). Spätere Versionen mit eigenem Schlüssel lassen sich nicht über diese hinweg installieren.
- Übernimmt das System den Spracherkenner bei der Assistent-Wahl nicht: `adb shell settings put secure voice_recognition_service app.vollaspeech/.recognizer.VollaRecognitionService`

[Unreleased]: https://github.com/AlphaMiro9/volla-speech/compare/v0.9.7...HEAD
[0.9.7]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.7
[0.9.6]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.6
[0.9.5]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.5
[0.9.4]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.4
[0.9.3]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.3
[0.9.2]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.2
[0.9.1]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.1
[0.9.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.9.0
[0.8.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.8.0
[0.7.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.7.0
[0.6.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.6.0
[0.5.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.5.0
[0.4.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.4.0
[0.3.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.3.0
[0.2.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.2.0
[0.1.0]: https://github.com/AlphaMiro9/volla-speech/releases/tag/v0.1.0
