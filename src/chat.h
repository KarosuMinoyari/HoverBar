// Claude-Chat in der HoverBar: claude.ai in einer eingebetteten Webansicht (WebView2).
// Das Fenster liegt genau über dem Inhaltsbereich der Leiste. Speicher wird beim Schließen der Leiste freigegeben;
// die Anmeldung bleibt im eigenen Profilordner (%LOCALAPPDATA%\HoverBar\webview) erhalten.
#pragma once
#include <windows.h>
#include <string>

// id: 0 = Claude, 1 = Discord (jede mit eigenem Fenster; Profil und damit Anmeldungen im selben Ordner)
void Chat_Show(HWND owner, const RECT& screenRect, int cornerPx, int id = 0);  // anzeigen / verschieben
void Chat_Hide(int id = 0);
void Chat_Free(int id = 0);           // Webansicht beenden (gibt den Arbeitsspeicher frei)
bool Chat_IsOwnWindow(HWND h);        // gehört h zum Chat (für Fokus-/Schließen-Logik)?
void Chat_Navigate(const std::wstring& url);
std::wstring Chat_Status(int id = 0);           // "", "Lädt …" oder Fehlermeldung
