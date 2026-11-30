# HoverBar + HoverMusic – Arbeitsnotizen

Antworten auf Deutsch, kurz. Zwei Apps in einem Repo (GitHub `KarosuMinoyari/HoverBar`, öffentlich):
- **HoverBar**: Windows-Leiste, C++17/Win32, ohne Framework. Fast alles in `src/main.cpp` (Ansichten, Zeichnen, Eingaben), Musik in `src/music.cpp`.
- **HoverMusic**: Android-App in `HoverMusic/` (Kotlin, Compose, Media3, youtubedl-android).

## Bauen und testen
- PC, während HoverBar läuft (die laufende `build\HoverBar.exe` ist gesperrt): `cmd /c build.bat HoverBar_test.exe`
- PC-Tests: `cmd /c tools\test.bat` (Parser, Equalizer; je Test "ok")
- Android: `cd HoverMusic` und mit `JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"` und `ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk`: `./gradlew test assembleRelease --no-daemon -q`
- Probelauf für den Sync-Ordner: `tests/folders_test.cpp` (nur an einer Kopie, Anleitung im Kopf der Datei)

## Neu starten (nur nach Zustimmung, die Musik stoppt)
```
Stop-Process -Name HoverBar; Copy-Item build\HoverBar_test.exe build\HoverBar.exe -Force; schtasks /run /tn "HoverBar Neustart"
```
Nie direkt aus Claude starten (MSIX-Virtualisierung, siehe Memory). Die Shell von Claude kann einen anderen `%APPDATA%` sehen als die App.

## Release (nur wenn der Nutzer es sagt)
1. Versionen: `HB_VERSION` in `src/update.h`; `versionCode`/`versionName` in `HoverMusic/app/build.gradle.kts`.
   Schema: 1. Ziffer neues Konzept, 2. neue Erweiterung, 3. Fehler/Design. Passt nichts, fragen.
2. Bauen + Tests, committen, pushen.
3. `powershell -File tools/release.ps1 -SkipBuild -Exe build/HoverBar_test.exe` bzw. `tools/release-hovermusic.ps1`.
4. Neuerungen setzen (beide Apps zeigen sie im Update-Fenster): `gh release edit <tag> --notes-file -` mit Heredoc in Git Bash (Umlaute, nicht PowerShell).
5. README-Funktionsliste aktuell halten.

## Bearbeiten
- Größere Änderungen per Python-Skript im Scratchpad, das exakte Textstellen ersetzt und `assert count == 1` prüft. CRLF beibehalten (Dateien haben gemischte Zeilenenden: lesen, `\r\n`→`\n`, zurück).
- Deutsche Texte nie über PowerShell schreiben („…“ zerbricht die Anführungszeichen).
- Neue Klickflächen über `ContentTop()` müssen in `IsHeaderHit` stehen, sonst weder gezeichnet noch klickbar.
- Daten sicher schreiben: `WriteAtomic` aus `src/fileio.h`.
- Reine Logik (Parser, Schnitte, LRC) in `src/parse.h` + Test in `tests/parse_test.cpp`.

## Sync-Ordner (Musik-Sync)
- Cloud-Ordner (bei mir `D:\MEGA\HoverBar-Musik`): je Song ein Ordner mit Datei, Cover und `.lrc`; oben `HoverBar-Bibliothek.json`.
- Handy → PC über Dateien im Ordner: `HoverMusic-Aenderungen.txt`, `HoverMusic-Playlists.txt`, Uploads `"<Künstler> - <Titel> [yt <ID>].m4a"`.
- PC- und Handy-Format müssen zusammenpassen: Änderungen daran immer in beiden Apps und zusammen releasen.

## Offen
- Schnitte am PC nur MP3-Block-genau (ca. 26 ms); am Handy spielt eine geschnittene Kopie (filesDir/cuts).
- Discord (src/discord.cpp): nur lokale RPC der Desktop-App; Web-Calls sind dort nicht sichtbar. Mikro-Knöpfe und Avatare nicht systematisch geprüft.
- Handy zeigte nach dem Umbau auf Song-Ordner fast keine Cover (PC-Dateien vollständig). Vermutung: Cloud-Ordner noch am Laden (EXTRA_LOADING, seit 30.11.2026 abgefragt), nicht am Handy bestätigt.
