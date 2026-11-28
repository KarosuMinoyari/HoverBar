// LRC-Editor: Songtext als Text bearbeiten und beim Mithören je Zeile einen Zeitstempel setzen (Knopf oder F8).
// Er klebt links an der Leiste und klappt mit ihr ein und aus; offen bleibt er, bis man ihn selbst schließt.
#pragma once
#include <windows.h>
#include <windowsx.h>
#include <commctrl.h>
#include <dwmapi.h>
#include <richedit.h>
#include <uxtheme.h>
#include <functional>
#include <string>
#include <vector>
#include "music.h"
#include "parse.h"
#include "popup.h"
#include "theme.h"
#pragma comment(lib, "uxtheme.lib")
#pragma comment(lib, "comctl32.lib")

namespace lrced {

enum { ID_PLAY = 101, ID_BACK, ID_FWD, ID_STAMP, ID_SAVE, ID_CANCEL, ID_CLOSE, ID_HELP };
constexpr UINT WM_FINISH = WM_APP + 1;  // Fenster schließen, nachdem die laufende Meldung fertig ist
// Maße bei 96 dpi; die Höhe richtet sich nach der Leiste
constexpr int kW = 560, kSide = 240, kPad = 26, kHead = 62, kTop = 132, kFoot = 68, kBarY = 96, kGap = 8;

struct State {
    HWND wnd = nullptr, edit = nullptr;
    std::wstring songId, title;
    std::function<void(const std::wstring&)> saved;
    int seconds = 0, h = 0;  // h: Fensterhöhe in Pixeln
    Theme th{};
    HFONT lyric = nullptr, text = nullptr, big = nullptr, tiny = nullptr, glyph = nullptr;
    HBRUSH bg = nullptr;
    std::vector<double> marks;  // Zeitstempel im Text (Sekunden)
    bool dirty = false, done = false, playing = false, help = false;  // help: Anleitung links sichtbar
};
inline State* g_ed = nullptr;  // höchstens ein Editor

inline bool IsEditor(HWND h) {
    wchar_t c[16] = {};
    return GetClassNameW(h, c, 16) && !wcscmp(c, L"HbLrcEdit");
}
// liegt der Punkt über dem sichtbaren Editor? (dann darf die Killzone die Leiste nicht schließen)
inline bool Contains(POINT pt) {
    RECT r;
    return g_ed && IsWindowVisible(g_ed->wnd) && GetWindowRect(g_ed->wnd, &r) && PtInRect(&r, pt);
}

inline std::wstring EditText(HWND edit) {
    std::wstring t(GetWindowTextLengthW(edit) + 1, L'\0');
    t.resize(GetWindowTextW(edit, &t[0], (int)t.size()));
    return t;
}

inline RECT BarRect() { return {hb::Px(kPad), hb::Px(kBarY - 14), hb::Px(kW - kPad), hb::Px(kBarY + 28)}; }

inline void ReadMarks(State& s) {
    s.marks.clear();
    std::wstring t = EditText(s.edit);
    for (size_t a = 0; a < t.size();) {
        int m = 0;
        double sec = 0;
        if (t[a] == L'[' && swscanf_s(t.c_str() + a, L"[%d:%lf]", &m, &sec) == 2) s.marks.push_back(m * 60 + sec);
        size_t b = t.find(L'\n', a);
        if (b == std::wstring::npos) break;
        a = b + 1;
    }
    RECT r = BarRect();
    InvalidateRect(s.wnd, &r, FALSE);
}

// Zeile mit der Einfügemarke bekommt die aktuelle Zeit, dann geht es zur nächsten
inline void Stamp(State& s) {
    PlayerState ps = Player_State();
    if (!ps.active || ps.songId != s.songId) { MessageBeep(MB_ICONHAND); return; }  // es läuft ein anderer Song
    CHARRANGE sel = {};
    SendMessageW(s.edit, EM_EXGETSEL, 0, (LPARAM)&sel);
    // Text so holen, wie das Feld zählt (Zeilenende = nur \r), damit die Positionen passen
    std::wstring all(GetWindowTextLengthW(s.edit) + 2, L'\0');
    GETTEXTEX gt = {(DWORD)(all.size() * sizeof(wchar_t)), GT_DEFAULT, 1200, nullptr, nullptr};
    all.resize(SendMessageW(s.edit, EM_GETTEXTEX, (WPARAM)&gt, (LPARAM)&all[0]));
    size_t at = std::min<size_t>(sel.cpMin, all.size());
    size_t a = at ? all.rfind(L'\r', at - 1) : std::wstring::npos;
    a = a == std::wstring::npos ? 0 : a + 1;
    size_t b = all.find(L'\r', a);
    if (b == std::wstring::npos) b = all.size();
    std::wstring neu = LrcColumns(StampLine(LrcColumns(all.substr(a, b - a), false), ps.pos), true);
    SendMessageW(s.edit, EM_SETSEL, a, b);
    SendMessageW(s.edit, EM_REPLACESEL, TRUE, (LPARAM)neu.c_str());
    if (b < all.size()) SendMessageW(s.edit, EM_SETSEL, a + neu.size() + 1, a + neu.size() + 1);  // nächste Textzeile
    SendMessageW(s.edit, EM_SCROLLCARET, 0, 0);
}

inline void Layout(State& s);
inline void Command(State& s, int id) {
    if (s.done) return;
    PlayerState ps = Player_State();
    bool mine = ps.active && ps.songId == s.songId;
    if (id == ID_PLAY) {
        if (mine) Player_Toggle();
        else Player_Play({s.songId}, 0);
    } else if ((id == ID_BACK || id == ID_FWD) && mine && ps.dur > 0) {
        Player_Seek((ps.pos + (id == ID_BACK ? -3 : 3)) / ps.dur);
    } else if (id == ID_HELP) {
        s.help = !s.help;
        Layout(s);
        InvalidateRect(s.wnd, nullptr, FALSE);
        InvalidateRect(GetDlgItem(s.wnd, ID_HELP), nullptr, FALSE);
    } else if (id == ID_STAMP) {
        Stamp(s);
    } else if (id == ID_SAVE) {
        if (!Music_SaveLyrics(s.songId, LrcColumns(EditText(s.edit), false))) {
            hb::Dialog(s.wnd, L"Songtext", L"Speichern fehlgeschlagen.", {{L"OK", IDOK}}, 0, IDOK);
            return;
        }
        s.done = true;
        if (s.saved) s.saved(s.songId);
        PostMessageW(s.wnd, WM_FINISH, 0, 0);
        return;
    } else if (id == ID_CANCEL || id == ID_CLOSE) {
        if (!s.dirty || hb::Dialog(s.wnd, L"Änderungen verwerfen?", L"Der Songtext wurde nicht gespeichert.",
                                   {{L"Verwerfen", IDYES}, {L"Weiter bearbeiten", IDNO}}, 1, IDNO) == IDYES) {
            s.done = true;
            PostMessageW(s.wnd, WM_FINISH, 0, 0);
        }
        return;
    }
    SetFocus(s.edit);
}

inline void Layout(State& s) {
    using hb::Px;
    int bh = Px(38), by = s.h - Px(kFoot - 15);
    int left = s.help ? kSide + 14 : kPad;
    MoveWindow(s.edit, Px(left), Px(kTop), Px(kW - left - kPad), s.h - Px(kTop + kFoot + 8), TRUE);
    MoveWindow(GetDlgItem(s.wnd, ID_HELP), Px(kPad - 8), Px(14), Px(34), Px(34), TRUE);
    auto put = [&](int id, int x, int w) { MoveWindow(GetDlgItem(s.wnd, id), Px(x), by, Px(w), bh, TRUE); };
    put(ID_BACK, 12, 48);
    put(ID_PLAY, 62, 38);
    put(ID_FWD, 102, 48);
    put(ID_STAMP, 158, 142);
    put(ID_CANCEL, kW - 222, 96);
    put(ID_SAVE, kW - 118, 104);
    MoveWindow(GetDlgItem(s.wnd, ID_CLOSE), Px(kW - 50), Px(14), Px(34), Px(34), TRUE);
}

inline void Text(HDC dc, HFONT f, COLORREF c, const std::wstring& t, RECT r, UINT flags) {
    SelectObject(dc, f);
    SetTextColor(dc, c);
    DrawTextW(dc, t.c_str(), -1, &r, flags | DT_NOPREFIX);
}
inline void Fill(HDC dc, const RECT& r, COLORREF c) {
    HBRUSH b = CreateSolidBrush(c);
    FillRect(dc, &r, b);
    DeleteObject(b);
}
inline std::wstring Time(double sec) {
    wchar_t b[16];
    swprintf(b, 16, L"%d:%02d", (int)sec / 60, (int)sec % 60);
    return b;
}

inline void PaintBar(State& s, HDC dc) {
    using hb::Px;
    PlayerState ps = Player_State();
    bool mine = ps.active && ps.songId == s.songId;
    double dur = mine && ps.dur > 0 ? ps.dur : s.seconds, pos = mine ? ps.pos : 0;
    int x0 = Px(kPad), x1 = Px(kW - kPad), y = Px(kBarY);
    auto at = [&](double t) { return x0 + (int)((x1 - x0) * (dur > 0 ? std::max(0.0, std::min(1.0, t / dur)) : 0)); };
    Fill(dc, {x0, y, x1, y + Px(3)}, s.th.line);
    Fill(dc, {x0, y, at(pos), y + Px(3)}, s.th.accent);
    for (double t : s.marks)  // je gestempelter Zeile ein Strich
        Fill(dc, {at(t), y - Px(9), at(t) + std::max(1, Px(2)), y - Px(2)}, t <= pos && mine ? s.th.accent : s.th.dim);
    Fill(dc, {at(pos) - Px(1), y - Px(11), at(pos) + Px(2), y + Px(8)}, s.th.text);
    Text(dc, s.tiny, s.th.dim, Time(pos), {x0, y + Px(10), x0 + Px(80), y + Px(30)}, DT_LEFT | DT_SINGLELINE);
    Text(dc, s.tiny, s.th.dim, Time(dur), {x1 - Px(80), y + Px(10), x1, y + Px(30)}, DT_RIGHT | DT_SINGLELINE);
}

inline void Paint(State& s, HDC dc) {
    using hb::Px;
    Fill(dc, {0, 0, Px(kW), s.h}, s.th.bg);
    SetBkMode(dc, TRANSPARENT);
    // Überschriftleiste, abgesetzt vom Rest
    Fill(dc, {0, 0, Px(kW), Px(kHead)}, s.th.line);
    Text(dc, s.big, s.th.text, L"Songtext – " + s.title, {Px(kPad + 40), 0, Px(kW - 60), Px(kHead)}, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
    PaintBar(s, dc);
    Fill(dc, {0, s.h - Px(kFoot), Px(kW), s.h - Px(kFoot) + 1}, s.th.line);

    if (!s.help) return;
    // Anleitung links, über den "?"-Knopf ein- und ausgeblendet
    Fill(dc, {Px(kSide), Px(kTop), Px(kSide) + 1, s.h - Px(kFoot + 8)}, s.th.line);
    int x = Px(kPad), r = Px(kSide - 18), y = Px(kTop);
    static const wchar_t* steps[] = {
        L"Songtext einfügen oder tippen: eine Zeile je Gesangszeile.",
        L"In die erste Zeile klicken und den Song starten.",
        L"Sobald die Zeile gesungen wird: F8 drücken. Weiter geht es in der nächsten Zeile.",
        L"Verpasst? Zurückspulen, die Zeile anklicken und noch einmal F8.",
        L"Speichern. Der Text läuft dann bei „Läuft gerade“ mit."};
    for (int i = 0; i < 5; i++) {
        RECT m = {x + Px(34), y, r, y};
        SelectObject(dc, s.text);
        DrawTextW(dc, steps[i], -1, &m, DT_CALCRECT | DT_WORDBREAK | DT_NOPREFIX);
        RECT num = {x, y, x + Px(24), y + Px(24)};
        hb::Round(dc, num, Px(24), s.th.accent);
        Text(dc, s.tiny, RGB(16, 22, 34), std::to_wstring(i + 1), num, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
        Text(dc, s.text, s.th.text, steps[i], {x + Px(34), y + Px(1), r, m.bottom + Px(2)}, DT_LEFT | DT_WORDBREAK);
        y = std::max((int)m.bottom, y + Px(24)) + Px(14);
    }
    Text(dc, s.tiny, s.th.dim, L"F8  Zeit setzen\nEsc  Schließen\nKlick auf die Zeitleiste spult.\nLeer speichern löscht den Songtext.",
         {x, y + Px(6), r, s.h - Px(kFoot + 6)}, DT_LEFT | DT_WORDBREAK);
}

inline void DrawButton(State& s, const DRAWITEMSTRUCT& d) {
    wchar_t label[64] = {};
    GetWindowTextW(d.hwndItem, label, 64);
    RECT r = d.rcItem;
    Fill(d.hDC, r, d.CtlID == ID_CLOSE || d.CtlID == ID_HELP ? s.th.line : s.th.bg);
    SetBkMode(d.hDC, TRANSPARENT);
    bool down = (d.itemState & ODS_SELECTED) != 0;
    RECT in = {r.left, r.top, r.right - 1, r.bottom - 1};
    // nur "Speichern" ist gefüllt; "Zeit setzen" hat eine Fläche, der Rest ist reiner Text
    if (d.CtlID == ID_HELP) hb::Round(d.hDC, {r.left + 3, r.top + 3, r.right - 3, r.bottom - 3}, in.bottom, s.help ? s.th.accent : s.th.bg);
    if (d.CtlID == ID_SAVE) hb::Round(d.hDC, in, hb::Px(8), down ? RGB(70, 130, 215) : s.th.accent);
    else if (d.CtlID == ID_STAMP || down) hb::Round(d.hDC, in, hb::Px(8), down ? s.th.dim : s.th.line);
    if (d.CtlID == ID_PLAY) Text(d.hDC, s.glyph, s.th.text, s.playing ? L"" : L"", r, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    else Text(d.hDC, s.text, d.CtlID == ID_SAVE || (d.CtlID == ID_HELP && s.help) ? RGB(16, 22, 34) : d.CtlID == ID_CANCEL ? s.th.dim : s.th.text, label, r, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
}

// F8 und Esc auch dann, wenn der Cursor im Text steht
inline LRESULT CALLBACK EditProc(HWND h, UINT msg, WPARAM wp, LPARAM lp, UINT_PTR, DWORD_PTR ref) {
    State* s = (State*)ref;
    if (msg == WM_KEYDOWN && wp == VK_F8) { Command(*s, ID_STAMP); return 0; }
    if (msg == WM_KEYDOWN && wp == VK_ESCAPE) { Command(*s, ID_CANCEL); return 0; }
    if (msg == WM_CHAR && wp == 27) return 0;
    bool ctrl = GetKeyState(VK_CONTROL) < 0, shift = GetKeyState(VK_SHIFT) < 0;
    if (msg == WM_PASTE || (msg == WM_KEYDOWN && ((ctrl && wp == 'V') || (shift && wp == VK_INSERT)))) {  // nie fremde Formatierung einfügen
        std::wstring clip;
        if (OpenClipboard(h)) {
            if (HANDLE d = GetClipboardData(CF_UNICODETEXT)) {
                if (const wchar_t* t = (const wchar_t*)GlobalLock(d)) clip = t;
                GlobalUnlock(d);
            }
            CloseClipboard();
        }
        if (!clip.empty()) SendMessageW(h, EM_REPLACESEL, TRUE, (LPARAM)LrcColumns(clip, true).c_str());
        return 0;
    }
    return DefSubclassProc(h, msg, wp, lp);
}

inline LRESULT CALLBACK Proc(HWND h, UINT msg, WPARAM wp, LPARAM lp) {
    State* s = (State*)GetWindowLongPtrW(h, GWLP_USERDATA);
    if (!s) return DefWindowProcW(h, msg, wp, lp);
    switch (msg) {
    case WM_PAINT: {  // erst im Speicher zeichnen: die Zeitleiste läuft mit, ohne zu flackern
        PAINTSTRUCT ps;
        HDC dc = BeginPaint(h, &ps);
        HDC mem = CreateCompatibleDC(dc);
        HBITMAP bmp = CreateCompatibleBitmap(dc, hb::Px(kW), s->h);
        HGDIOBJ old = SelectObject(mem, bmp);
        Paint(*s, mem);
        BitBlt(dc, 0, 0, hb::Px(kW), s->h, mem, 0, 0, SRCCOPY);
        SelectObject(mem, old);
        DeleteObject(bmp);
        DeleteDC(mem);
        EndPaint(h, &ps);
        return 0;
    }
    case WM_ERASEBKGND: return 1;
    case WM_TIMER: {
        if (!IsWindowVisible(h)) return 0;
        PlayerState ps = Player_State();
        bool playing = ps.active && ps.playing && ps.songId == s->songId;
        if (playing != s->playing) { s->playing = playing; InvalidateRect(GetDlgItem(h, ID_PLAY), nullptr, FALSE); }
        RECT r = BarRect();
        InvalidateRect(h, &r, FALSE);
        return 0;
    }
    case WM_LBUTTONDOWN: {
        POINT pt = {GET_X_LPARAM(lp), GET_Y_LPARAM(lp)};
        RECT r = BarRect();
        PlayerState ps = Player_State();
        if (PtInRect(&r, pt) && ps.active && ps.songId == s->songId) Player_Seek((double)(pt.x - r.left) / (r.right - r.left));
        return 0;
    }
    case WM_KEYDOWN:
        if (wp == VK_F8) Command(*s, ID_STAMP);
        if (wp == VK_ESCAPE) Command(*s, ID_CANCEL);
        return 0;
    case WM_DRAWITEM: DrawButton(*s, *(DRAWITEMSTRUCT*)lp); return TRUE;
    case WM_CTLCOLOREDIT:
        SetTextColor((HDC)wp, s->th.text);
        SetBkColor((HDC)wp, s->th.bg);
        return (LRESULT)s->bg;
    case WM_COMMAND:
        if ((HWND)lp == s->edit) {
            if (HIWORD(wp) == EN_CHANGE) { s->dirty = true; ReadMarks(*s); }
        } else if (HIWORD(wp) == BN_CLICKED) Command(*s, LOWORD(wp));
        return 0;
    case WM_CLOSE: Command(*s, ID_CANCEL); return 0;
    case WM_FINISH: DestroyWindow(h); return 0;
    case WM_NCDESTROY:
        SetWindowLongPtrW(h, GWLP_USERDATA, 0);
        for (HGDIOBJ o : {(HGDIOBJ)s->lyric, (HGDIOBJ)s->text, (HGDIOBJ)s->big, (HGDIOBJ)s->tiny, (HGDIOBJ)s->glyph, (HGDIOBJ)s->bg}) DeleteObject(o);
        if (g_ed == s) g_ed = nullptr;
        delete s;
        break;
    }
    return DefWindowProcW(h, msg, wp, lp);
}

// Neben die Leiste setzen: barX/y/h = Lage der Leiste, shownX/hiddenX = ihre Endstellungen (beim Ein- und Ausfahren dazwischen)
inline void Follow(int barX, int y, int h, int shownX, int hiddenX) {
    if (!g_ed) return;
    State& s = *g_ed;
    double t = hiddenX > shownX ? std::max(0.0, std::min(1.0, (double)(barX - shownX) / (hiddenX - shownX))) : 0;
    int w = hb::Px(kW), docked = shownX - hb::Px(kGap) - w;
    MONITORINFO mi = {sizeof(mi)};
    GetMonitorInfoW(MonitorFromPoint({shownX, y}, MONITOR_DEFAULTTONEAREST), &mi);
    docked = std::max(docked, (int)mi.rcWork.left);
    int x = docked + (int)((hiddenX - docked) * t);  // fährt mit der Leiste bis hinter den rechten Rand
    h = std::max(h, hb::Px(560));
    bool resize = h != s.h;
    s.h = h;
    if (t > 0.97) { ShowWindow(s.wnd, SW_HIDE); return; }
    SetWindowPos(s.wnd, HWND_TOPMOST, x, y, w, h, SWP_NOACTIVATE | SWP_SHOWWINDOW);
    if (resize) { Layout(s); InvalidateRect(s.wnd, nullptr, FALSE); }
}
// Leiste zu: nur ausblenden, der Inhalt bleibt
inline void Hide() {
    if (g_ed) ShowWindow(g_ed->wnd, SW_HIDE);
}

// Öffnet den Editor (nicht blockierend). Ist schon einer für einen anderen Song mit Änderungen offen, bleibt der.
// lyricFont = Schrift der mitlaufenden Songtexte in der Leiste
inline void Open(HWND owner, const std::wstring& songId, const std::wstring& title, int seconds, const std::wstring& text, COLORREF tint, HFONT lyricFont,
                 std::function<void(const std::wstring&)> saved) {
    if (g_ed) {
        if (g_ed->songId == songId || g_ed->dirty) {
            SetForegroundWindow(g_ed->wnd);
            if (g_ed->songId != songId) MessageBeep(MB_ICONHAND);  // erst den offenen speichern oder verwerfen
            return;
        }
        DestroyWindow(g_ed->wnd);
    }
    static bool registered = false;
    if (!registered) {
        WNDCLASSW wc = {};
        wc.lpfnWndProc = Proc;
        wc.hInstance = GetModuleHandleW(nullptr);
        wc.lpszClassName = L"HbLrcEdit";
        wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        wc.style = CS_DROPSHADOW;
        RegisterClassW(&wc);
        registered = true;
    }
    State* s = new State();
    s->songId = songId;
    s->title = title;
    s->seconds = seconds;
    s->saved = std::move(saved);
    s->th = ThemeFrom(tint);
    s->h = hb::Px(640);
    s->wnd = CreateWindowExW(WS_EX_TOPMOST | WS_EX_TOOLWINDOW, L"HbLrcEdit", L"Songtext", WS_POPUP | WS_CLIPCHILDREN, 0, 0, hb::Px(kW), s->h, owner, nullptr,
                             GetModuleHandleW(nullptr), nullptr);
    if (!s->wnd) { delete s; return; }
    int round = 2;  // DWMWCP_ROUND
    DwmSetWindowAttribute(s->wnd, 33, &round, sizeof(round));
    auto mk = [](int px, int weight, const wchar_t* face) {
        return CreateFontW(-hb::Px(px), 0, 0, 0, weight, 0, 0, 0, DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH, face);
    };
    const wchar_t* face = hb::g_style.font.c_str();  // die in HoverBar gewählte Schrift
    LOGFONTW lf = {};
    // Schriftart wie bei den mitlaufenden Songtexten, aber kleiner und etwas leichter: hier soll viel auf einmal zu sehen sein
    if (lyricFont && GetObjectW(lyricFont, sizeof(lf), &lf)) {
        lf.lfHeight = -hb::Px(15);
        lf.lfWeight = FW_SEMIBOLD;
        s->lyric = CreateFontIndirectW(&lf);
    } else s->lyric = mk(15, FW_SEMIBOLD, face);
    s->text = mk(16, FW_NORMAL, face);
    s->big = mk(21, FW_SEMIBOLD, face);
    s->tiny = mk(14, FW_NORMAL, face);
    s->glyph = mk(17, FW_NORMAL, L"Segoe MDL2 Assets");
    s->bg = CreateSolidBrush(s->th.bg);
    auto child = [&](const wchar_t* cls, const wchar_t* label, DWORD style, int id, HFONT f) {
        HWND c = CreateWindowExW(0, cls, label, WS_CHILD | WS_VISIBLE | style, 0, 0, 0, 0, s->wnd, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
        SendMessageW(c, WM_SETFONT, (WPARAM)f, TRUE);
        return c;
    };
    // Rich-Edit statt einfachem Eingabefeld: nur das kann den Zeilenabstand vergrößern (Inhalt bleibt reiner Text)
    LoadLibraryW(L"Msftedit.dll");
    s->edit = child(MSFTEDIT_CLASS, L"", ES_MULTILINE | ES_AUTOVSCROLL | ES_WANTRETURN | ES_NOHIDESEL | WS_VSCROLL, 0, s->lyric);
    SendMessageW(s->edit, WM_SETFONT, (WPARAM)s->lyric, TRUE);
    SendMessageW(s->edit, EM_SETBKGNDCOLOR, 0, s->th.bg);
    SetWindowTheme(s->edit, L"DarkMode_Explorer", nullptr);  // dunkle Bildlaufleiste
    SetWindowSubclass(s->edit, EditProc, 1, (DWORD_PTR)s);
    SendMessageW(s->edit, EM_EXLIMITTEXT, 0, 500000);
    SendMessageW(s->edit, EM_SETTARGETDEVICE, 0, 0);  // am Fensterrand umbrechen
    child(L"BUTTON", L"Play / Pause", BS_OWNERDRAW, ID_PLAY, s->text);
    child(L"BUTTON", L"−3 s", BS_OWNERDRAW, ID_BACK, s->text);
    child(L"BUTTON", L"+3 s", BS_OWNERDRAW, ID_FWD, s->text);
    child(L"BUTTON", L"Zeit setzen  F8", BS_OWNERDRAW, ID_STAMP, s->text);
    child(L"BUTTON", L"Speichern", BS_OWNERDRAW, ID_SAVE, s->text);
    child(L"BUTTON", L"Schließen", BS_OWNERDRAW, ID_CANCEL, s->text);
    child(L"BUTTON", L"✕", BS_OWNERDRAW, ID_CLOSE, s->text);
    child(L"BUTTON", L"?", BS_OWNERDRAW, ID_HELP, s->text);
    std::wstring crlf;  // das Eingabefeld braucht \r\n
    for (wchar_t c : text)
        if (c == L'\n') crlf += L"\r\n";
        else if (c != L'\r') crlf += c;
    SetWindowTextW(s->edit, LrcColumns(crlf, true).c_str());
    CHARFORMAT2W cf = {};
    cf.cbSize = sizeof(cf);
    cf.dwMask = CFM_COLOR;
    cf.crTextColor = s->th.text;
    SendMessageW(s->edit, EM_SETCHARFORMAT, SCF_ALL, (LPARAM)&cf);
    PARAFORMAT2 pf = {};
    pf.cbSize = sizeof(pf);
    pf.dwMask = PFM_LINESPACING | PFM_STARTINDENT | PFM_OFFSET | PFM_TABSTOPS;
    // wie eine Tabelle: links die Zeit, nach etwas Abstand der Text; umbrochene Reihen bleiben in der Textspalte
    HDC dc = GetDC(s->wnd);
    HGDIOBJ before = SelectObject(dc, s->lyric);
    SIZE stamp = {};
    GetTextExtentPoint32W(dc, L"[00:00.00]", 10, &stamp);
    pf.dxOffset = MulDiv(stamp.cx + hb::Px(22), 1440, GetDeviceCaps(dc, LOGPIXELSX));  // in Twips
    pf.cTabCount = 1;
    pf.rgxTabs[0] = pf.dxOffset;
    SelectObject(dc, before);
    ReleaseDC(s->wnd, dc);
    pf.bLineSpacingRule = 5;  // Vielfaches in Zwanzigsteln
    pf.dyLineSpacing = 32;    // 1,6-facher Abstand
    SendMessageW(s->edit, EM_SETSEL, 0, -1);  // auf alle Zeilen; neue übernehmen den Abstand
    SendMessageW(s->edit, EM_SETPARAFORMAT, 0, (LPARAM)&pf);
    SetWindowLongPtrW(s->wnd, GWLP_USERDATA, (LONG_PTR)s);
    g_ed = s;
    Layout(*s);
    ReadMarks(*s);
    SendMessageW(s->edit, EM_SETSEL, 0, 0);
    SendMessageW(s->edit, EM_SETEVENTMASK, 0, ENM_CHANGE);  // sonst meldet das Rich-Edit keine Änderungen
    s->dirty = false;
    SetTimer(s->wnd, 1, 200, nullptr);
}

}  // namespace lrced
