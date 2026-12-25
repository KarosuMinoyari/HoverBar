# HoverBar

Eine Leiste am rechten Bildschirmrand für Windows: Maus an den Rand halten (oder die Ende-Taste drücken), und es fährt eine Leiste mit deinen Apps, Musik, Kalender, Claude-Chat und Speicherübersicht heraus. Im Ruhezustand braucht sie fast keinen Arbeitsspeicher und läuft im Windows-Effizienzmodus. Eine einzelne `HoverBar.exe`, ohne Installation und ohne Systemeingriffe.

## Funktionen

### HoverBar (Windows)

**Apps**
- Leiste am rechten Rand, per Maus oder Taste (auf Wunsch per Taste auch über Spielen im randlosen oder Fenster-Modus); Apps in Ordnern, Suche durch Lostippen, Startseite mit Favoriten und Links
- Spieleordner mit Größe, Spielzeit und „zuletzt gespielt“ (Steam, Epic, Riot, eigene Messung)
- Alle Apps mit Größe und Arbeitsspeicher, laufende beenden

**Musik**
- Eigener Player mit Playlists, Favoriten, „Zuletzt gespielt“, Sortieren nach Titel, Wiedergaben oder Importdatum und Songtexten
- Songs auf YouTube suchen (mit Cover und Hörprobe) oder per Link/Taste laden, mit Fortschrittsbalken
- Spotify-Playlist übernehmen (CSV-Export)
- Songs bearbeiten (Titel, Künstler, Cover) und im eigenen Schnittfenster verlustfrei schneiden (das Original bleibt als Kopie daneben); M4A-Songs werden dafür automatisch in MP3 umgewandelt
- Discord (Erweiterung, eigene Discord-App nötig): wer im Call ist (mit Mikro-Knöpfen, auch als Mini-Leiste über der Musikleiste), neue Nachrichten und Pings oder wahlweise Discord-Web
- Tastensteuerung (anpassbar), leiser bei Videos, wahlweise Spotify steuern
- Musik-Sync über einen Cloud-Ordner aufs Handy (jeder Song mit Cover und Songtext in einem eigenen Ordner)

**Erweiterungen**
- Kalender (auch Google-Kalender per iCal-Link, nur lesen), To-do-Liste, Timer
- Equalizer mit acht Reglern und Voreinstellungen, LRC-Editor (angedockt an die Leiste)
- Songvorschläge mit Hörprobe (auf der Musikseite, auch passend zu einer Playlist), Claude-Chat, Speicherübersicht (WizTree)

**Anpassen**
- Farbe, Glas-Stärke, Hintergrundbild, Schrift, Schriftgröße, Zeilenabstand, Breite
- Killzone zum Schließen, Home und Kalender abschaltbar (auch als reiner Musik-Player), Symbole sortierbar
- Pfeiltasten-Bedienung, Tutorial, Update mit Anzeige der Neuerungen
- Startseite wählbar, getrennt für Desktop und für andere Apps

### HoverMusic (Android)
- Spielt die Musik aus HoverBar, Einrichtung per QR-Code, Wiedergabe im Hintergrund
- Songs, die schon auf dem Handy liegen, abspielen und in die Bibliothek übernehmen
- Läuft-gerade-Ansicht mit wischbarem Cover und Songtext (auch von lrclib.net), Equalizer und LRC-Editor wie am PC
- YouTube-Suche mit Cover und Hörprobe, Laden (auch per Link, über „Teilen“ oder eine Schnelleinstellungs-Kachel), Songvorschläge (auch passend zu einer Playlist), Spotify-Playlist übernehmen
- Bearbeiten, Schneiden, Löschen, neue Playlists und Songs zu Playlists; Änderungen gehen an den PC
- Anpassbares Widget, Schallplatte über dem Sperrbildschirm, Farben, Hintergrund, Schrift, Farbe des App-Symbols
- Update direkt in der App

## Herunterladen

Unter [Releases](https://github.com/KarosuMinoyari/HoverBar/releases/latest) gibt es zwei Dateien:

- **`setupHoverBar.exe`** (empfohlen): richtet alles ein. Kopiert HoverBar nach `%LOCALAPPDATA%\Programs\HoverBar`, legt eine Startmenü-Verknüpfung und einen Eintrag unter „Apps & Features“ an, richtet auf Wunsch den Autostart ein und startet HoverBar. Keine Administratorrechte nötig. Nochmal ausführen aktualisiert, `Deinstallieren.exe` im Programmordner (oder „Apps & Features“) entfernt alles wieder. Windows warnt eventuell („Unbekannter Herausgeber“), weil die Datei nicht signiert ist: *Weitere Informationen → Trotzdem ausführen*.
- **`HoverBar.exe`**: nur das Programm, in einen beliebigen Ordner legen und starten.

Danach aktualisiert sich HoverBar selbst: Beim Öffnen wird nach neuen Versionen gesucht und gefragt, ob installiert werden soll; von Hand unter Zahnrad → Funktionen → *Nach Update suchen*.

Für den Installer ohne Oberfläche: `setupHoverBar.exe --still` (weitere Schalter: `--kein-autostart`, `--nicht-starten`, `--deinstallieren`).

Voraussetzungen: Windows 10/11. Für die Claude-Seite braucht es die WebView2-Laufzeit (bei Windows 11 und mit Edge schon vorhanden).

## Seiten (Leiste links)

Die Symbole sind unten angeheftet. Mit dem Mausrad über der Leiste blätterst du Seite für Seite (eine Raste = eine Seite).

| Seite | Inhalt |
| --- | --- |
| Apps | Ordner mit Apps, Favoriten, Favoriten-Links, „Zuletzt genutzt“ (stark nach oben überscrollen). Klick auf „Apps“ zeigt alle Apps mit Größe, laufende mit Arbeitsspeicher und Beenden-Knopf. |
| Bibliothek | Alle Songs, darüber fest: Favoriten, Playlists, Zuletzt gespielt. |
| Claude | Optionale Erweiterung (Zahnrad → Erweiterungen → *Hinzufügen*). claude.ai eingebettet (WebView2), Anmeldung bleibt gespeichert, der Speicher wird beim Schließen freigegeben. *Entfernen* löscht auch die gespeicherte Anmeldung. |
| Timer | Optionale Erweiterung (Zahnrad → Erweiterungen). Stunden, Minuten, Sekunden über Ziffernräder (ziehen oder Mausrad), eigener Klingelton (MP3/WAV/M4A). Läuft bei geschlossener Leiste weiter, weckt den PC aber nicht aus dem Ruhezustand. |
| Vorschläge | Optionale Erweiterung, erreichbar oben auf der Musikseite. Songs ähnlicher Künstler zu deinen meistgehörten (Deezer, ohne Konto; übertragen werden nur Künstlernamen). Klick = Hörprobe, Pfeil = laden. |
| Kalender | Erweiterung (wer ihn schon hatte, behält ihn). **Google Kalender:** unten „verbinden“, vorher die private iCal-Adresse kopieren (Kalender-Einstellungen → Kalender integrieren). Nur lesen; die Adresse bleibt auf diesem PC. |
| To-do | Optionale Erweiterung: Aufgaben eintippen, abhaken, löschen. Liegt lokal in `todo.txt`. |
| Speicher | Nur mit der optionalen Erweiterung WizTree (Zahnrad → Erweiterungen). Laufwerke und größte Apps. |

Unter Funktionen → *HoverBar* lassen sich **Home (Apps)** und **Kalender** einzeln ausschalten. Ohne Home startet HoverBar in der Musik-Bibliothek (Speicher ist dann auch ausgeblendet); sind beide aus, ist es nur noch Musik-Player. Erweiterungen entfernst du im Reiter *Erweiterungen*.

Die Symbole der linken Leiste lassen sich in den Einstellungen mit der Maus ziehen und so umsortieren.

**Tutorial:** Beim ersten Öffnen führt HoverBar in sechs Schritten durch die wichtigsten Funktionen. Danach über das Fragezeichen neben dem Zahnrad; es lässt sich (Rechtsklick oder letzte Seite) in einen eigenen Reiter links neben Design verschieben.

**Info:** Der Reiter ⓘ in den Einstellungen verlinkt das GitHub-Projekt.

## Apps

- **Öffnen:** Maus kurz an den rechten Rand halten. Nicht über Vollbild-Spielen oder -Videos. Die Ende-Taste öffnet und schließt ebenfalls.
- **Suchen:** einfach lostippen, Enter startet den ersten Treffer.
- **Ordner:** Großes Symbol = App starten, kleine Symbole oder Ordnername = Ordner öffnen. Sortieren, verschieben und ausblenden unter Zahnrad → Ordner oder per Rechtsklick.
- **Startseite (4 Apps)** und **Favoriten-Links** (kleine Reihe mit Website-Symbol und Name).
- **Schließen:** Maus in die Killzone links (Standard 15 %, einstellbar, wahlweise per Klick), Esc, Alt+Tab oder eine App starten.

## Musik

Eigener Player für die Songs im Musikordner (Standard `Musik\HoverBar`, änderbar unter Funktionen). Songs findest du über das Feld oben in der Bibliothek (Titel eintippen, Enter: YouTube-Treffer, Klick lädt) oder aus YouTube-Links: Link ins Feld der Bibliothek einfügen und Enter, oder Alt+Ende (Taste unter Funktionen → *Link laden* änderbar; markierter Link oder die Adresse der offenen YouTube-Seite). Dafür lädt HoverBar auf Wunsch `yt-dlp` herunter (Funktionen → *yt-dlp*, mit Prüfsumme).

- **Spotify-Playlist übernehmen:** Playlist als CSV exportieren (z. B. mit Exportify), dann Funktionen → *Spotify-Playlist*. HoverBar sucht jeden Titel auf YouTube und lädt ihn in eine gleichnamige Playlist. Genommen wird nur ein Video, dessen Länge höchstens 5 s abweicht (unter den ersten 10 Treffern); sonst wird der Titel nicht geladen. Gleiches gilt für Vorschläge. Die Tonspur kommt nicht von Spotify. Nur für die private Nutzung; Nutzungsbedingungen und Urheberrecht beachten.
- **Musikleiste unten:** Cover (Klick öffnet „Läuft gerade“), Titel, Fortschritt, Steuerung, Lautstärke (klappt beim Darüberfahren aus), Herz für Favoriten, Zufall/Wiederholen (jeder Klick wechselt den Modus: aus, Zufall, Playlist wiederholen, Song wiederholen).
- **Läuft gerade:** Großes Cover, Steuerung, Songtext (aus einer `.lrc`-Datei neben dem Song oder von lrclib.net, dabei werden Titel und Künstler übertragen). Mit dem Mausrad im Text suchen, Klick springt dorthin; nach 2 s geht es zurück zur aktuellen Zeile. Nach unten scrollen klappt die Ansicht in die Bibliothek ein. Rechtsklick aufs Cover: Song bearbeiten.
- **Song schneiden:** Rechtsklick → *Bearbeiten / Schneiden* → *Schneiden …*. Eigenes Fenster mit zoombarer Wellenform, Zeiträdern für Minute, Sekunde und Millisekunde, Probehören mit Pause und „Hier = Anfang/Ende“. Wegschneiden spielt erst vor, wie es klingt. „Ganzer Song“ zeigt das Original mit allen Schnitten in Rot: Linien verschieben, einzelne Schnitte löschen oder alle entfernen. Solange das Fenster offen ist, schließt die Killzone nicht. Verlustfrei in MP3-Blöcken (ca. 26 ms).
- **Tasten:** Öffnen-Taste halten (Standard Ende) + Pos1 = Play/Pause, Bild ab = weiter, Bild auf = zurück, „+“/„−“ = Lautstärke. Jede dieser Tasten lässt sich unter Funktionen → Tasten ändern. Steuern nur den eigenen Player.
- **Meistgespielt:** Der Knopf neben „Alle abspielen“ sortiert „Alle Songs“ nach Titel oder nach Anzahl der Wiedergaben.
- **Leiser bei Videos:** Spielt ein Browser oder Video-Player Ton, wird die Musik auf 10 % abgesenkt.
- **Tastatur:** Pfeiltasten wandern durch die Leiste, Enter aktiviert, die Menü-Taste ist der Rechtsklick. Während du tippst, gehören links/rechts dem Textfeld.
- **Breite und Killzone:** Unter Design → Allgemein: Breite der Leiste (70–150 %) und die Killzone, der linke Teil des Bildschirms (Standard 15 %), in dem die Maus die Leiste schließt. Wahlweise schließt erst ein Klick dort; auf Wunsch zählt ein Klick auch außerhalb, bis zur Klick-Killzone (Standard 50 %). Der Klick geht dabei auch an das Fenster darunter.
- **Aussehen:** Glas-Stärke (0 matt, 50 wie früher, 100 wie bei Apple), Schriftgröße und Zeilenabstand (neben der Schriftauswahl), eigene Auswahlkästen und Meldungen statt der Windows-Menüs.
- **Grafik:** Cover in den drei Musik-Kacheln und feine Trennlinien, beides unter Design abschaltbar.
- Alles lässt sich unter Funktionen abschalten (Hauptschalter „Musik-Player“), auch zu Spotify wechseln.

## Musik-Sync (Erweiterung: Musik aufs Handy)

Optional unter Zahnrad → Erweiterungen → *Musik-Sync*. Legt deine Songs, Cover und Playlists in einen Ordner deines Cloud-Programms, damit andere Geräte (z. B. eine Handy-App) sie spielen können.

- **Beliebiger Anbieter:** HoverBar erkennt installierte Cloud-Programme (Google Drive, OneDrive, Koofr, MEGA, pCloud, Dropbox) und zeigt bei Google Drive und pCloud den freien Platz. Fehlt ein Dienst, installiert ihn ein Klick (Eintrag „… installieren“) über den Windows-Paketmanager winget (Hersteller-Paket mit Prüfsumme, Windows fragt eventuell nach Administratorrechten; danach im Cloud-Programm anmelden und wieder auf „Einrichten“ klicken). Gibt es kein winget (oder kein Paket, z. B. bei Koofr), lädt HoverBar den Installer direkt vom Hersteller (HTTPS) und startet ihn erst, wenn die digitale Signatur gültig ist und zum Hersteller passt (Koofr, MEGA, Google Drive, OneDrive, Dropbox); eine veränderte Datei wird abgelehnt. Nur wenn es gar keinen Weg gibt (pCloud ohne winget), öffnet der Eintrag die Download-Seite. Nach der Installation startet HoverBar das Programm, wartet auf die Anmeldung und richtet den Musik-Sync dann automatisch ein. Ein Dienst gilt nur als installiert, wenn das Programm wirklich da ist (übrig gebliebene Startmenü-Verknüpfungen zählen nicht). Alternativ ein eigener Ordner. Reicht der Platz nicht, bricht HoverBar vor dem Verschieben ab (bei Anbietern, die ihren Speicher nicht als Laufwerk zeigen, steht ein Hinweis).
- **Einrichten:** Die Songs werden im Hintergrund in `<Cloud>\HoverBar-Musik` verschoben, danach spielt HoverBar von dort. Neue Downloads landen ebenfalls dort. Das Cloud-Programm lädt hoch, HoverBar selbst überträgt nichts ins Internet. Nur für die eigene Musik gedacht, nicht zum Teilen.
- **Bibliotheksdatei:** `HoverBar-Bibliothek.json` im Ordner wird bei jeder Änderung (Songs, Playlists, Favoriten) aktualisiert, nur wenn sich der Inhalt geändert hat. Dazu liegt derselbe Inhalt als `HoverBar-Bibliothek.<Zeit>.json` daneben, bei jeder Änderung unter neuem Namen: die MEGA-App auf dem Handy lädt eine Datei gleichen Namens sonst nie neu. HoverMusic liest die neueste. Cover liegen in `Cover/`. Aufbau:

```json
{
  "format": "HoverBar-Bibliothek", "version": 1, "updated": "2026-11-25T12:30:00",
  "songs": [ {"id":"…","file":"Name/Name.mp3","title":"…","artist":"…","duration":156,"plays":3,"phonePlays":2,"changed":1798147298000,"cover":"Name/….jpg","lyrics":"Name/Name.lrc","url":"https://…"} ],
  "playlists": [ {"name":"…","songs":["id", …]} ],
  "favorites": ["id", …]
}
```

`file` und `cover` sind relativ zum Ordner. Aufgeführt werden nur Songs, die wirklich im Ordner liegen.
- **Handy verbinden (QR-Code):** Nach dem Einrichten (und jederzeit über den Knopf „Handy verbinden“) zeigt HoverBar einen QR-Code. Er enthält einen Link auf die HoverMusic-Downloadseite (die normale Handy-Kamera führt also zur App) und dahinter, nach `#hm=`, die Einrichtung als Base64-JSON: `{"v":1,"cloud":"MEGA","folder":"HoverBar-Musik","pkg":"<Android-Paket der Cloud-App>","parent":"<Ordner davor>"}`. Keine Zugangsdaten und keine Pfade vom PC. HoverMusic liest den Code und führt durch die Cloud-App und die Ordnerwahl.
- **Ordner:** Jeder Song hat einen eigenen Ordner mit Datei, Cover und Songtext. Änderungen vom Handy (`HoverMusic-Aenderungen.<Zeit>.txt`, `HoverMusic-Playlists.<Zeit>.txt`) übernimmt HoverBar beim nächsten Öffnen und löscht die Dateien. Neue Songs vom Handy (lose im Hauptordner) bekommen dabei von selbst ihren Ordner.
- **Song-Daten im Song-Ordner:** Dazu liegt im Ordner eine kleine Datei `HoverBar.json` mit Titel, Künstler, Wiedergaben (PC und Handy getrennt) und dem Zeitpunkt der letzten Namensänderung. Nur HoverBar schreibt sie; das Handy schickt seinen Stand für alle Songs in einer Datei (`HoverMusic-Stand.<Zeit>.json`). Eine `HoverMusic.json` aus älteren Versionen übernimmt HoverBar und löscht sie danach. Beim Umbenennen legt HoverMusic zusätzlich gleich eine neue Bibliotheksdatei mit dem Namen ab; HoverBar bestätigt ihn beim nächsten Öffnen. HoverBar zählt die Wiedergaben vom Handy zu „Meistgespielt“ dazu und übernimmt einen Namen vom Handy, wenn er neuer ist.
- **Wiedergaben:** Ein Song zählt erst als gespielt, wenn er mehr als 10 s lief (PC und Handy).
- **Ausschalten:** Die Songs bleiben im Cloud-Ordner, nur die Bibliotheksdatei wird nicht mehr gepflegt.
- **Tests:** `HoverBar.exe --musiksync <Ordner>` richtet den Sync ohne Rückfragen in einem beliebigen Ordner ein, `--musiksync-aus` schaltet ihn ab (bei laufender HoverBar). `--qrtest <Datei>` schreibt QR-Beispiele (HoverMusic dekodiert sie in den Unit-Tests mit ZXing), `--qrfenster` zeigt das QR-Fenster mit Beispieldaten.

## HoverMusic (Android-App)

Eigene App im Ordner `HoverMusic/` (Kotlin, Jetpack Compose, Media3), mit eigenen Releases: Tags `hovermusic-v…`, Datei `HoverMusic-<Version>.apk` (siehe [Releases](https://github.com/KarosuMinoyari/HoverBar/releases)). Sie spielt die Musik aus dem Musik-Sync von HoverBar auf dem Handy:

- **Einrichten:** In HoverBar am PC *Musik-Sync* einrichten, am Ende erscheint der QR-Code. In HoverMusic „QR-Code scannen“ (nutzt den Code-Scanner der Google Play-Dienste, ohne Kamera-Berechtigung; alternativ „Link aus der Zwischenablage“): Die App führt durch die Installation der Cloud-App auf dem Handy und die Wahl des Ordners `HoverBar-Musik` (Android-Ordnerauswahl: Google Drive, OneDrive, MEGA, Koofr … erscheinen dort). Es werden keine Zugangsdaten und keine Cloud-Schnittstellen gebraucht, die App liest nur diesen Ordner.
- **Funktionen:** Alle Songs, Favoriten, Playlists, Zuletzt gespielt; „Läuft gerade“ mit großem Cover, Fortschritt, Zurück/Play/Weiter, Zufall/Wiederholen (jeder Klick wechselt: aus → Zufall → Playlist wiederholen → Song wiederholen), Herz; Songtext mit Mitscrollen (Tippen auf eine Zeile springt dorthin, nach 2 s geht es zur aktuellen Zeile zurück); Wiedergabe im Hintergrund mit Steuerung in der Benachrichtigung und auf dem Sperrbildschirm.
- **Zu Playlists hinzufügen:** In der Playlist auf das runde + tippen und Songs wählen, oder einen Song lange drücken → *Zu Playlist hinzufügen …*. Unter Playlists legt *+ Neue Playlist* eine neue an (mit ihren ersten Songs). HoverBar übernimmt das beim nächsten Öffnen.
- **Spotify-Playlist übernehmen:** Playlists → *Spotify-Playlist (CSV)*, CSV-Export z. B. von Exportify wählen. Vorhandene Songs kommen gleich in die gleichnamige Playlist, die übrigen sucht die App auf YouTube (nur ein Video mit höchstens 5 s Längenabweichung) und lädt sie dorthin, wie am PC.
- **Vorschläge:** oben auf der Musikseite: Songs ähnlicher Künstler mit 30-s-Hörprobe, Laden mit passender Länge; Album-Cover abschaltbar.
- **Equalizer:** Knopf „EQ“ bei „Läuft gerade“: acht Regler (±12 dB) und dieselben Voreinstellungen und Filter wie am PC; „EQ“ leuchtet, solange er etwas verändert.
- **Songtext:** die `.lrc` aus dem Cloud-Ordner; fehlt sie, sucht die App wie der PC auf lrclib.net (übertragen werden Titel, Künstler und Länge) und merkt sich den Text.
- **LRC-Editor:** Knopf „LRC“ bei „Läuft gerade“: Text eingeben, dann beim Mithören „Jetzt“ tippen, sobald die markierte Zeile beginnt (am PC F8). Gespeichert wird die `.lrc` neben dem Song im Cloud-Ordner, HoverBar zeigt sie mit.
- **Auf dem Handy:** Kachel neben „Zuletzt“: die MP3- und M4A-Songs, die schon auf dem Handy liegen (Downloads, andere Apps), über die Android-Mediathek (nach Erlaubnis „Zugriff auf Musik“). Antippen spielt sie, lange drücken → *In die Bibliothek übernehmen* kopiert den Song als „Künstler - Titel.mp3“ in den Cloud-Ordner; HoverBar am PC liest ihn beim nächsten Öffnen ein.
- **Suchen:** Das Feld oben in der Bibliothek sucht nur in deinen Songs (Titel oder Künstler, jedes Wort muss passen), die Treffer erscheinen beim Tippen. Die Lupe daneben schaltet das Feld auf YouTube: Enter sucht dort, ein Treffer lädt den Song; ein eingefügter YouTube-Link lädt ihn direkt.
- **Stand:** Oben neben der Songzahl steht, wann HoverBar die Bibliotheksdatei geschrieben hat. Ist das alt, hat die Cloud-App die neue Fassung noch nicht geliefert (dort den Ordner neu laden, dann ⟳).
- **Von YouTube laden:** In YouTube auf *Teilen* → HoverMusic. yt-dlp wird beim ersten Start in der neuesten Version geholt (Aktualisieren über das Download-Symbol). Beim nächsten Öffnen der App wandert eine Kopie in den Cloud-Ordner; am PC liest sie der Knopf ⟳ neben „Meistgespielt“ ein (ein Balken darunter läuft, solange noch Dateien ankommen) (braucht Schreibrecht: bei älterer Einrichtung den Ordner neu wählen).
- **Meistgespielt:** „Alle Songs“ lässt sich nach Wiedergaben sortieren (Zahl vom PC plus die auf dem Handy).
- **Löschen:** im Bearbeiten-Fenster; PC-Songs löscht HoverBar beim nächsten Öffnen auch am PC.
- **Bearbeiten:** Song lange drücken → *Bearbeiten …* oder Stift in „Läuft gerade“ (Titel, Künstler, Cover vom Handy oder aus dem Web). *Schneiden …* im selben Menü öffnet das Schnittfenster mit denselben Funktionen wie am PC: Wellenform mit Zwei-Finger-Zoom, Lupe und Feinschritte bis 1 ms, Hören ab jeder Stelle mit „Anfang hier/Ende hier“, Schnitte erst zur Probe, nachträglich änderbar oder löschbar, Rückgängig; das Handy legt für MP3 eine geschnittene Kopie an und spielt diese (bis sie fertig ist, überspringt es die Stellen), die Datei im Cloud-Ordner schneidet HoverBar. Braucht Schreibrecht: bei älterer Einrichtung den Ordner neu wählen.
- **Einstellungen:** Farbe, Hintergrundbild, Glas-Effekt, Schrift, Ausfahren und die Grafik-Extras.
- **Einhändig laden:** Direktziel „Song laden“ im Teilen-Menü oder die gleichnamige Kachel in den Schnelleinstellungen (kopierter Link).
- **Favoriten und „Zuletzt“** liegen lokal auf dem Handy (die Favoriten vom PC werden einmal übernommen). Die Bibliothek wird beim Start und über den Aktualisieren-Knopf neu gelesen und für den Start ohne Netz zwischengespeichert. Die Songs selbst streamt oder lädt der Cloud-Anbieter beim Abspielen; wer sie offline braucht, markiert den Ordner im Cloud-App als „offline verfügbar“.
- **App-Symbol:** Farbe unter Einstellungen → Aussehen.
- **Widgets:** drei zur Auswahl in der Widget-Liste des Startbildschirms.
  - **HoverMusic Schallplatte:** drehende Platte mit dem Cover, dahinter zwei Notensysteme mit Schlussstrich, großer Start/Stopp-Kreis, links und rechts davon Zurück und Vor als Farbverläufe zwischen den beiden Systemen, darunter Songname und Artist. Wandernde Noten lassen sich ausschalten.
  - **HoverMusic Boxen:** Cover und große Knöpfe in abgerundeten Boxen, darunter Songname und Artist.
  - Bei beiden sind alle Farben per Hexcode einstellbar, der Hintergrund lässt sich ausschalten. Bewegt wird nur, solange Musik läuft.
  - **HoverMusic (schlicht):** Cover (öffnet die App), Titel und Zurück/Play/Weiter. Beim Ablegen wählbar: Farbe, Größe von Schrift und Knöpfen, gefüllt oder schwebend, Fortschrittsleiste (aus, weil sie jede Sekunde aktualisiert). Läuft nichts, spielen die Knöpfe die letzte Warteschlange weiter; ohne eine öffnen sie die App. Schallplatte und Boxen gibt es in der Widget-Auswahl in drei Anfangsgrößen (klein, normal, groß), falls der Startbildschirm kein Skalieren anbietet.
- **Sperrbildschirm:** Einstellungen → *Sperrbildschirm*: Läuft Musik, liegt nach dem Einschalten des Bildschirms die Schallplatte mit Uhr, Start/Stopp, Vor und Zurück über dem Sperrbildschirm; nach oben wischen oder „Entsperren“ führt zum normalen Entsperren. Von Haus aus aus. Braucht „Über anderen Apps einblenden“, bei Xiaomi zusätzlich „Auf Sperrbildschirm anzeigen“ und Pop-up-Fenster im Hintergrund.
- **Update:** Einstellungen → *App* → *Nach Updates suchen* lädt die neueste Version (ohne Vorabversionen), prüft die SHA-256 und öffnet den Android-Installer.
- **Installieren:** APK aus dem Release auf dem Handy öffnen und „Installation aus dieser Quelle“ erlauben (die App ist nicht im Play Store). Voraussetzung: Android 8 oder neuer.
- **Bauen:** JDK 17 und Android SDK (Plattform 34), dann in `HoverMusic/`: `gradlew assembleDebug` bzw. `gradlew test`. Für signierte Releases liegt eine `keystore.properties` (nicht im Repo) neben dem Projekt; `tools\release-hovermusic.ps1` baut und veröffentlicht.

## Spiele

Ordner im Spielmodus (Standard: „Spiele“) zeigen Größe, Spielzeit und „zuletzt gespielt“ als Liste. Quellen: Steam, Epic Games, Riot Games, andere Spiele (selbst gemessen); je einzeln abschaltbar. Bisherige Spielzeit lässt sich per Rechtsklick nachtragen.

## Kopfzeile

Logo, Titel, Zahnrad; rechts Bluetooth, WLAN, Akku und das Menü `···` (Neu laden, Mit Windows starten, Nur auf dem Desktop öffnen, Beenden).

## Daten und Datenschutz

- Einstellungen: `%APPDATA%\HoverBar\HoverBar.ini`; Termine: `termine.txt` im selben Ordner.
- Beim Öffnen fragt HoverBar höchstens einmal pro Stunde bei GitHub nach einer neueren Version und bietet sie mit den Neuerungen an; HoverMusic tut das bei jedem Öffnen. Installiert wird nur nach deiner Zustimmung.
- Netzwerk sonst nur auf Anforderung: YouTube-Downloads, Cover-Suche (Deezer/iTunes), Songtexte (lrclib.net), Website-Symbole der Favoriten-Links (und das Claude-Symbol von claude.ai, sobald du den Reiter „Erweiterungen“ öffnest oder Claude hinzugefügt hast), `yt-dlp`/WizTree/HoverBar-Updates (GitHub bzw. diskanalyzer.com), die Claude-Seite. Es gibt keine Konten und keine Telemetrie.
- Stürzt HoverBar ab, startet die geplante Aufgabe „HoverBar Neustart“ es neu (wird beim ersten Start automatisch angelegt).

## Bauen

Voraussetzung: Visual Studio 2022 Build Tools mit C++.

```
build.bat
```

Ergebnis: `build\HoverBar.exe`. Das WebView2-SDK liegt unter `third_party\WebView2` (eigene Lizenz, siehe dort).

## Neue Version veröffentlichen

1. `HB_VERSION` in `src\update.h` erhöhen.
2. `tools\release.ps1` ausführen: baut HoverBar und den Installer (`tools\build_setup.bat`), berechnet die SHA-256-Prüfsumme und erstellt das GitHub-Release `vX.Y.Z` mit `setupHoverBar.exe`, `HoverBar.exe` und `HoverBar.exe.sha256`. Der Update-Knopf in HoverBar prüft diese Summe vor dem Einsetzen.

## Aufbau

```
src/           Quelltext (main.cpp = Oberfläche, music/media/games/plugins/chat/update, qrcode = QR-Encoder)
res/           Icon, Ressourcen, Skript zum Erzeugen des Icons
setup/         Installer (setupHoverBar.exe)
HoverMusic/    Android-App (eigenes Gradle-Projekt)
third_party/   WebView2-SDK
tools/         Release-Skript, Installer-Build
build.bat      Build
```

Mit Hilfe von Claude entstanden.
