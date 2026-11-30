// Discord über die lokale Schnittstelle (RPC) der laufenden Discord-App: aktueller Call, neue Nachrichten und Pings.
// Braucht eine eigene Anwendung im Developer-Portal (Client ID + Secret, Redirect http://localhost).
#pragma once
#include <windows.h>
#include <string>
#include <vector>

// avatar = Bilddatei (leer = keines)
struct DcMember { std::wstring name, id, avatar; bool muted = false, deaf = false, speaking = false; };
// guildId leer = private Nachricht; icon = Bilddatei
struct DcNote { std::wstring title, body, channelId, guildId, icon, time; };
struct DcState {
    bool connected = false;
    std::wstring status;  // Meldung, solange nicht verbunden
    std::wstring channel;  // Name des Sprachkanals, leer = in keinem Call
    std::vector<DcMember> members;
    bool selfMute = false, selfDeaf = false;
    std::vector<DcNote> notes;  // neueste zuerst, nur seit HoverBar läuft
};

// authorize: Discord darf nach der Erlaubnis fragen (nur wenn der Nutzer gerade eingerichtet hat)
void Discord_Start(HWND notify, UINT msg, bool authorize = false);
void Discord_Stop();
void Discord_Action(int what);  // 0 = Mikro an/aus, 1 = Ton an/aus, 2 = Call verlassen
DcState Discord_State();
bool Discord_InCall();
// Als gelesen: nur aus der Liste in HoverBar nehmen (in Discord selbst bleibt die Nachricht ungelesen)
void Discord_MarkRead(int index);          // Nummer in DcState::notes
void Discord_MarkAllRead(bool direct);     // alle privaten Nachrichten bzw. alle Pings
bool Discord_HasSetup();
void Discord_SaveSetup(const std::wstring& clientId, const std::wstring& secret);  // verschlüsselt (DPAPI)
void Discord_Forget();
