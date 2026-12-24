// Schnittfenster: große, zoombare Wellenform, zwei Linien auf die Millisekunde, Probehören, Schneiden.
// Klebt wie der Songtext-Editor links an der Leiste und klappt mit ihr ein und aus.
#pragma once
#include "lrcedit.h"  // gemeinsame Zeichenhilfen (Text, Fill) und Schriften
#include "music.h"    // CutList, Player_State
#include "parse.h"    // MergeCuts
#include <algorithm>
#include <cmath>
#include <functional>
#include <string>
#include <vector>

namespace cutwin {

constexpr int kW = 760, kH = 556, kPad = 24, kHead = 56, kWaveTop = 84, kWaveBot = 250, kGap = 8;
enum { ID_START = 201, ID_END, ID_PLAY, ID_SEAM, ID_ALL, ID_REMOVE, ID_KEEP, ID_UNDO, ID_CLOSE, ID_LISTEN, ID_SETA, ID_SETB, ID_CLEAR };

struct Host {  // was HoverBar für das Fenster tut
    std::function<const std::vector<float>*()> wave;
    std::function<void(double, double)> preview;             // von..bis abspielen
    std::function<void()> toggle;                            // pausieren / weiter
    std::function<CutList()> cuts;                           // vorhandene Schnitte (Zeiten im Original)
    std::function<bool(const CutList&)> apply;               // Datei mit diesen Schnitten neu schreiben
    std::function<bool(const CutList&, double)> listen;      // so klänge es, ohne zu schneiden
    std::function<void(bool)> view;                          // true = Original mit allen Schnitten zeigen
    std::function<bool()> undo;                              // letzte Änderung an der Datei zurücknehmen
    std::function<void()> quiet;                             // Hörprobe stoppen
    std::function<double()> length;
};

struct Selection {
    double a, b;
    int cut;
    bool operator!=(const Selection& o) const { return a != o.a || b != o.b || cut != o.cut; }
};

struct State {
    HWND wnd = nullptr;
    std::wstring title;
    std::string unused;
    Host host;
    double len = 0, a = 0, b = 0, v0 = 0, v1 = 0, previewFrom = 0, previewTo = 0;  // Sekunden; v0..v1 = sichtbarer Ausschnitt
    std::wstring songId;
    int sel = 1, drag = 0;  // Linie: 1 Anfang, 2 Ende
    double cursor = 0;      // zuletzt gehörte Stelle (bleibt beim Pausieren stehen)
    bool listening = false; // läuft das freie Probehören (ID_LISTEN)?
    std::vector<Selection> history;  // frühere Auswahlen, für "Rückgängig"
    CutList cuts;                    // Schnitte der Datei
    bool full = false;               // "Ganzer Song": Original mit allen Schnitten
    int cut = -1;                    // ausgewählter Schnitt (a..b sind dann seine Grenzen), -1 = neue Auswahl
    int pending = 0;        // Schnitt erst zur Probe: 0 keiner, 1 wegschneiden, 2 behalten
    Theme th{};
    HFONT text = nullptr, big = nullptr, tiny = nullptr;
};
inline State* g_ed = nullptr;

inline bool IsEditor(HWND h) {
    wchar_t c[16] = {};
    return GetClassNameW(h, c, 16) && !wcscmp(c, L"HbCutWin");
}
inline bool Contains(POINT pt) {
    RECT r;
    return g_ed && IsWindowVisible(g_ed->wnd) && GetWindowRect(g_ed->wnd, &r) && PtInRect(&r, pt);
}

inline std::wstring Ms(double s) {
    long long ms = (long long)(std::max(0.0, s) * 1000 + 0.5);
    wchar_t t[32];
    swprintf(t, 32, L"%lld:%02lld.%03lld", ms / 60000, ms / 1000 % 60, ms % 1000);
    return t;
}

inline RECT Wave() { return {hb::Px(kPad), hb::Px(kWaveTop), hb::Px(kW - kPad), hb::Px(kWaveBot)}; }
inline RECT Overview() { return {hb::Px(kPad), hb::Px(kWaveBot + 8), hb::Px(kW - kPad), hb::Px(kWaveBot + 26)}; }
inline int X(const State& s, double t) {
    RECT r = Wave();
    return r.left + (int)std::lround((r.right - r.left) * (t - s.v0) / std::max(0.001, s.v1 - s.v0));
}
inline double T(const State& s, int x) {
    RECT r = Wave();
    return std::max(0.0, std::min(s.len, s.v0 + (s.v1 - s.v0) * (x - r.left) / std::max<int>(1, r.right - r.left)));
}
// Räder für Minute, Sekunde, Millisekunde: which 1 = Anfang (links), 2 = Ende (rechts), unit 0..2
inline RECT Wheel(int which, int unit) {
    int x = (which == 1 ? kPad : kW - kPad - 212) + unit * 72;
    return {hb::Px(x), hb::Px(kWaveBot + 54), hb::Px(x + (unit == 2 ? 68 : 62)), hb::Px(kWaveBot + 126)};
}
inline void Redraw(State& s) { InvalidateRect(s.wnd, nullptr, FALSE); }

// Knöpfe passend zum Stand beschriften
inline void Labels(State& s) {
    SetWindowTextW(GetDlgItem(s.wnd, ID_REMOVE), s.pending ? L"Schnitt übernehmen" : s.cut >= 0 ? L"Schnitt ändern" : L"Auswahl wegschneiden");
    SetWindowTextW(GetDlgItem(s.wnd, ID_KEEP), s.pending ? L"Abbrechen" : s.cut >= 0 ? L"Schnitt löschen" : L"Nur Auswahl behalten");
    SetWindowTextW(GetDlgItem(s.wnd, ID_UNDO), s.pending ? L"▶ Nochmal" : L"Rückgängig");
    InvalidateRect(s.wnd, nullptr, FALSE);
    for (int id : {ID_REMOVE, ID_KEEP, ID_UNDO}) InvalidateRect(GetDlgItem(s.wnd, id), nullptr, FALSE);
}
inline void SetPending(State& s, int pending) {
    if (s.pending && !pending) s.host.quiet();
    s.pending = pending;
    Labels(s);
}
// vor jeder Änderung der Auswahl aufheben, damit "Rückgängig" die letzte Aktion zurücknimmt
inline void Remember(State& s) {
    Selection now{s.a, s.b, s.cut};
    if (s.history.empty() || s.history.back() != now) s.history.push_back(now);
}
// Schnitt k bearbeiten; -1 = wieder eine neue Auswahl
inline void Select(State& s, int k) {
    if (k == s.cut) return;
    Remember(s);
    s.cut = k;
    s.a = k >= 0 ? s.cuts[k].first : 0;
    s.b = k >= 0 ? s.cuts[k].second : s.len;
    SetPending(s, 0);
}
// Schnittliste, wie sie nach "wegschneiden/ändern" (1) bzw. "behalten" (2) aussähe
inline CutList Planned(const State& s, int pending) {
    CutList c = s.cuts;
    if (pending == 2) {
        c.push_back({0, s.a});
        c.push_back({s.b, s.len});
    } else {
        if (s.cut >= 0) c.erase(c.begin() + s.cut);
        c.push_back({s.a, s.b});
    }
    return MergeCuts(c);
}
inline void Move(State& s, int which, double t) {
    if (s.pending) SetPending(s, 0);  // andere Auswahl: neu probehören
    if (which == 1) s.a = std::max(0.0, std::min(t, s.b - 0.05));
    else s.b = std::min(s.len, std::max(t, s.a + 0.05));
    s.sel = which;
    Redraw(s);
}
inline void Zoom(State& s, double factor, double around) {
    double span = std::max(0.5, std::min(s.len, (s.v1 - s.v0) * factor));
    double rel = (around - s.v0) / std::max(0.001, s.v1 - s.v0);
    s.v0 = std::max(0.0, std::min(s.len - span, around - span * rel));
    s.v1 = s.v0 + span;
    Redraw(s);
}
// Stand der Datei neu übernehmen; Ausschnitt und Hörstelle bleiben
inline void Reload(State& s) {
    bool whole = s.v0 <= 0 && s.v1 >= s.len;  // alles sichtbar: auch bei neuer Länge alles zeigen
    s.cuts = s.host.cuts();
    s.cut = -1;
    s.history.clear();
    s.listening = false;
    s.len = s.host.length();
    s.a = 0;
    s.b = s.len;
    if (whole || s.v1 > s.len || s.v1 <= s.v0) s.v0 = 0, s.v1 = s.len;
    s.cursor = std::min(s.cursor, s.len);
    ShowWindow(GetDlgItem(s.wnd, ID_CLEAR), s.full ? SW_SHOWNA : SW_HIDE);
    SetPending(s, 0);
}
inline bool Apply(State& s, const CutList& cuts) {
    if (!s.host.apply(cuts)) {
        hb::Dialog(s.wnd, L"Schneiden", L"Schneiden hat nicht geklappt (fast nichts übrig, oder die Datei ist gesperrt).", {{L"OK", IDOK}}, 0, IDOK);
        Reload(s);
        return false;
    }
    Reload(s);
    return true;
}
inline void Preview(State& s, double from, double to) {
    s.listening = false;
    s.previewFrom = std::max(0.0, from);
    s.previewTo = std::min(s.len, to);
    if (s.previewTo > s.previewFrom) s.host.preview(s.previewFrom, s.previewTo);
}

// Hörstelle versetzen; läuft gerade etwas, geht es dort weiter
inline void Seek(State& s, double t) {
    PlayerState ps = Player_State();
    bool playing = ps.active && ps.playing && ps.songId == s.songId;
    s.cursor = std::max(0.0, std::min(t, s.len));
    if (playing) {
        Preview(s, s.cursor, s.len);
        s.listening = true;
    } else s.listening = false;  // "Probehören" beginnt dann dort
    Redraw(s);
}

inline void Command(State& s, int id) {
    if (id == ID_LISTEN) {  // hören / pausieren / weiter
        PlayerState ps = Player_State();
        if (s.listening && ps.active && ps.songId == s.songId) s.host.toggle();
        else {
            Preview(s, s.cursor > 0.05 && s.cursor < s.len - 0.5 ? s.cursor : s.a, s.len);
            s.listening = true;
        }
    } else if (id == ID_SETA) {  // gehörte Stelle übernehmen
        Remember(s);
        if (s.cursor >= s.b - 0.05) s.b = s.len;
        Move(s, 1, s.cursor);
    } else if (id == ID_SETB) {
        Remember(s);
        if (s.cursor <= s.a + 0.05) s.a = 0;
        Move(s, 2, s.cursor);
    } else if (id == ID_START) Preview(s, s.a, std::min(s.b, s.a + 5));
    else if (id == ID_END) Preview(s, std::max(s.a, s.b - 5), s.b);
    else if (id == ID_PLAY) Preview(s, s.a, s.b);
    else if (id == ID_SEAM) Preview(s, s.b, s.b + 3);  // wie es nach dem Ende der Auswahl weitergeht
    else if (id == ID_ALL) {  // zwischen jetziger Fassung und ganzem Song (Original) wechseln
        SetPending(s, 0);
        s.full = !s.full;
        s.host.view(s.full);
        s.cursor = 0;
        s.v1 = 0;  // alles zeigen
        Reload(s);
        SetWindowTextW(GetDlgItem(s.wnd, ID_ALL), s.full ? L"Zurück" : L"Ganzer Song");
        InvalidateRect(GetDlgItem(s.wnd, ID_ALL), nullptr, FALSE);
    }
    else if (s.pending && id == ID_KEEP) SetPending(s, 0);  // Abbrechen
    else if (s.pending && id == ID_UNDO) s.host.listen(Planned(s, s.pending), s.pending == 2 ? -1 : s.a);
    else if (s.pending && id == ID_REMOVE) {  // übernehmen
        CutList c = Planned(s, s.pending);
        SetPending(s, 0);
        Apply(s, c);
    } else if (id == ID_KEEP && s.cut >= 0) {  // ausgewähltes Linienpaar löschen
        CutList c = s.cuts;
        c.erase(c.begin() + s.cut);
        Apply(s, c);
    } else if (id == ID_REMOVE || id == ID_KEEP) {  // erst nur anhören
        if (s.a < 0.05 && s.b > s.len - 0.05) { MessageBeep(MB_ICONHAND); return; }
        int pending = id == ID_KEEP ? 2 : 1;
        if (s.host.listen(Planned(s, pending), pending == 2 ? -1 : s.a)) SetPending(s, pending);
        else MessageBeep(MB_ICONHAND);
    } else if (id == ID_CLEAR) {
        if (s.cuts.empty()) MessageBeep(MB_ICONHAND);
        else if (hb::Dialog(s.wnd, L"Schneiden", L"Alle Schnitte entfernen und die Originaldatei zurückholen?", {{L"Entfernen", IDOK}, {L"Abbrechen", IDCANCEL}}, 0, IDCANCEL) == IDOK)
            Apply(s, {});
    } else if (id == ID_UNDO) {  // letzte Aktion: erst die Auswahl, danach die letzte Änderung an den Schnitten
        if (!s.history.empty()) {
            s.a = s.history.back().a;
            s.b = s.history.back().b;
            s.cut = s.history.back().cut;
            s.history.pop_back();
            Labels(s);
        } else if (s.host.undo()) {
            Reload(s);
        } else MessageBeep(MB_ICONHAND);
    } else if (id == ID_CLOSE) {
        DestroyWindow(s.wnd);
        return;
    }
    SetFocus(s.wnd);
}

inline void Paint(State& s, HDC dc) {
    using hb::Px;
    using lrced::Fill;
    using lrced::Text;
    Fill(dc, {0, 0, Px(kW), Px(kH)}, s.th.bg);
    SetBkMode(dc, TRANSPARENT);
    Fill(dc, {0, 0, Px(kW), Px(kHead)}, s.th.line);
    Text(dc, s.big, s.th.text, L"Schneiden – " + s.title, {Px(kPad), 0, Px(kW - 260), Px(kHead)}, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
    Text(dc, s.tiny, s.th.dim, L"Linien ziehen · „Ganzer Song“ zeigt alle Schnitte · Klick setzt die Hörstelle · Rad auf der Welle zoomt, auf den Zahlen stellt es die Zeit · ← → 10 ms (Umschalt 100 ms, Strg 1 ms) · Leertaste hört/pausiert",
         {Px(kPad), Px(kHead + 4), Px(kW - kPad), Px(kWaveTop - 4)}, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);

    RECT w = Wave();
    Fill(dc, w, s.th.line);
    const COLORREF cutBg = RGB(105, 40, 48), cutLine = RGB(235, 100, 100);
    for (int k = 0; k < (int)s.cuts.size(); k++) {
        double from = k == s.cut ? s.a : s.cuts[k].first, to = k == s.cut ? s.b : s.cuts[k].second;
        int x0 = std::max((int)w.left, X(s, from)), x1 = std::min((int)w.right, X(s, to));
        if (x1 > x0) Fill(dc, {x0, w.top, x1, w.bottom}, cutBg);
    }
    const std::vector<float>* wave = s.host.wave();
    int mid = (w.top + w.bottom) / 2, half = (w.bottom - w.top) / 2 - Px(6);
    if (wave && !wave->empty() && s.len > 0) {
        int n = (int)wave->size();
        for (int x = w.left; x < w.right; x += 2) {
            int i0 = (int)(T(s, x) / s.len * n), i1 = (int)(T(s, x + 2) / s.len * n);
            float v = 0;
            for (int i = std::max(0, i0); i <= std::min(n - 1, std::max(i0, i1 - 1)); i++) v = std::max(v, (*wave)[i]);
            int h = std::max(1, (int)(v * half));
            double t = T(s, x);
            Fill(dc, {x, mid - h, x + 1, mid + h}, t >= s.a && t <= s.b ? s.th.accent : s.th.dim);
        }
    } else Text(dc, s.text, s.th.dim, L"Wellenform wird geladen …", w, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    for (int k = 0; k < (int)s.cuts.size(); k++) {
        if (k == s.cut) continue;  // dessen Linien sind die Auswahl
        for (int which = 1; which <= 2; which++) {
            int x = X(s, which == 1 ? s.cuts[k].first : s.cuts[k].second);
            if (x < w.left - 1 || x > w.right + 1) continue;
            Fill(dc, {x - Px(1), w.top, x + Px(1), w.bottom}, cutLine);
            hb::Round(dc, {x - Px(5), which == 1 ? w.top : w.bottom - Px(14), x + Px(5), which == 1 ? w.top + Px(14) : w.bottom}, Px(4), cutLine);
        }
    }
    for (int k = 1; k <= 2; k++) {
        double t = k == 1 ? s.a : s.b;
        int x = X(s, t);
        if (x < w.left - 1 || x > w.right + 1) continue;
        Fill(dc, {x - Px(1), w.top, x + Px(1), w.bottom}, s.th.text);
        RECT grip = {x - Px(7), k == 1 ? w.top : w.bottom - Px(18), x + Px(7), k == 1 ? w.top + Px(18) : w.bottom};
        hb::Round(dc, grip, Px(6), s.sel == k ? s.th.accent : s.th.text);
    }
    if (s.cursor > 0) {  // gehörte Stelle, bleibt beim Pausieren stehen
        int x = X(s, s.cursor);
        if (x >= w.left && x <= w.right) Fill(dc, {x, w.top, x + std::max(1, Px(1)), w.bottom}, RGB(255, 210, 90));
    }
    RECT o = Overview();  // wo im Song der sichtbare Ausschnitt liegt
    Fill(dc, o, s.th.line);
    auto ox = [&](double t) { return o.left + (int)((o.right - o.left) * t / std::max(0.001, s.len)); };
    Fill(dc, {ox(s.v0), o.top, std::max(ox(s.v1), ox(s.v0) + 3), o.bottom}, s.th.dim);
    Fill(dc, {ox(s.a), o.top + Px(6), ox(s.b), o.bottom - Px(6)}, s.th.accent);
    for (auto& c : s.cuts) Fill(dc, {ox(c.first), o.top, std::max(ox(c.second), ox(c.first) + 2), o.top + Px(5)}, cutLine);

    for (int which = 1; which <= 2; which++) {
        long long ms = (long long)((which == 1 ? s.a : s.b) * 1000 + 0.5);
        int value[3] = {(int)(ms / 60000), (int)(ms / 1000 % 60), (int)(ms % 1000)};
        static const wchar_t* unit[3] = {L"min", L"s", L"ms"};
        RECT first = Wheel(which, 0), last = Wheel(which, 2);
        Text(dc, s.text, s.sel == which ? s.th.accent : s.th.text, which == 1 ? L"Anfang" : L"Ende", {first.left, Px(kWaveBot + 30), last.right, first.top},
             DT_CENTER | DT_VCENTER | DT_SINGLELINE);
        for (int u = 0; u < 3; u++) {
            RECT r = Wheel(which, u);
            hb::Round(dc, r, Px(10), s.th.line);
            int row = (r.bottom - r.top) / 3, top = u == 0 ? 99 : u == 1 ? 59 : 999;
            for (int k = -1; k <= 1; k++) {  // Mitte = Wert, darüber/darunter der nächste kleinere/größere
                int v = (value[u] + k + top + 1) % (top + 1);
                wchar_t t[8];
                swprintf(t, 8, u == 2 ? L"%03d" : L"%02d", v);
                RECT line = {r.left, r.top + (k + 1) * row, r.right, r.top + (k + 2) * row};
                Text(dc, k ? s.tiny : s.big, k ? s.th.dim : s.th.text, t, line, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
            }
            Text(dc, s.tiny, s.th.dim, unit[u], {r.left, r.bottom, r.right, r.bottom + Px(16)}, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
        }
    }
    Text(dc, s.big, RGB(255, 210, 90), Ms(s.cursor), {Px(270), Px(kWaveBot + 26), Px(490), Px(kWaveBot + 50)}, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    Text(dc, s.text, s.th.dim, L"Auswahl  " + Ms(s.b - s.a), {Px(kW - 250), 0, Px(kW - 60), Px(kHead)}, DT_RIGHT | DT_VCENTER | DT_SINGLELINE);
}

inline void DrawButton(State& s, const DRAWITEMSTRUCT& d) {
    wchar_t label[64] = {};
    GetWindowTextW(d.hwndItem, label, 64);
    RECT r = d.rcItem;
    lrced::Fill(d.hDC, r, d.CtlID == ID_CLOSE ? s.th.line : s.th.bg);
    SetBkMode(d.hDC, TRANSPARENT);
    bool down = (d.itemState & ODS_SELECTED) != 0, main = d.CtlID == ID_REMOVE || d.CtlID == ID_KEEP;
    if (d.CtlID != ID_CLOSE) hb::Round(d.hDC, r, hb::Px(10), down ? s.th.dim : main ? s.th.accent : s.th.line);
    lrced::Text(d.hDC, s.text, main ? RGB(16, 22, 34) : s.th.text, label, r, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
}

inline LRESULT CALLBACK Proc(HWND h, UINT msg, WPARAM wp, LPARAM lp) {
    State* s = (State*)GetWindowLongPtrW(h, GWLP_USERDATA);
    if (!s) return DefWindowProcW(h, msg, wp, lp);
    switch (msg) {
    case WM_PAINT: {
        PAINTSTRUCT ps;
        HDC dc = BeginPaint(h, &ps);
        HDC mem = CreateCompatibleDC(dc);
        HBITMAP bmp = CreateCompatibleBitmap(dc, hb::Px(kW), hb::Px(kH));
        HGDIOBJ old = SelectObject(mem, bmp);
        Paint(*s, mem);
        BitBlt(dc, 0, 0, hb::Px(kW), hb::Px(kH), mem, 0, 0, SRCCOPY);
        SelectObject(mem, old);
        DeleteObject(bmp);
        DeleteDC(mem);
        EndPaint(h, &ps);
        return 0;
    }
    case WM_ERASEBKGND: return 1;
    case WM_TIMER: {
        PlayerState ps = Player_State();
        bool mine = ps.active && ps.songId == s->songId;
        if (mine) s->cursor = std::min(s->len, ps.pos + (ps.dur < s->len - 0.5 ? s->previewFrom : 0));
        const wchar_t* label = s->listening && mine && ps.playing ? L"❚❚ Pause" : L"▶ Probehören";
        wchar_t now[32] = {};
        GetWindowTextW(GetDlgItem(h, ID_LISTEN), now, 32);
        if (wcscmp(now, label)) {
            SetWindowTextW(GetDlgItem(h, ID_LISTEN), label);
            InvalidateRect(GetDlgItem(h, ID_LISTEN), nullptr, FALSE);
        }
        if (IsWindowVisible(h)) Redraw(*s);
        return 0;
    }
    case WM_LBUTTONDOWN: {
        SetFocus(h);
        POINT pt = {GET_X_LPARAM(lp), GET_Y_LPARAM(lp)};
        RECT w = Wave(), o = Overview();
        if (PtInRect(&w, pt)) {
            int da = std::abs(pt.x - X(*s, s->a)), db = std::abs(pt.x - X(*s, s->b));
            int drag = std::min(da, db) <= hb::Px(10) ? (da <= db ? 1 : 2) : 0;
            for (int k = 0; !drag && k < (int)s->cuts.size(); k++) {  // Linie eines Schnitts: ihn auswählen und ziehen
                int d1 = std::abs(pt.x - X(*s, s->cuts[k].first)), d2 = std::abs(pt.x - X(*s, s->cuts[k].second));
                if (std::min(d1, d2) > hb::Px(10)) continue;
                Select(*s, k);
                drag = d1 <= d2 ? 1 : 2;
            }
            if (drag) {  // an einer Linie: sie ziehen
                s->drag = drag;
                SetCapture(h);
                Remember(*s);
                Move(*s, s->drag, T(*s, pt.x));
            } else {  // dazwischen: Hörstelle versetzen; in einem roten Bereich auch den Schnitt auswählen
                double t = T(*s, pt.x);
                int hit = -1;
                for (int k = 0; k < (int)s->cuts.size(); k++)
                    if (t >= s->cuts[k].first && t <= s->cuts[k].second) hit = k;
                bool moved = s->cut >= 0 && (s->a != s->cuts[s->cut].first || s->b != s->cuts[s->cut].second);
                if (!moved && (hit >= 0 || s->cut >= 0)) Select(*s, hit);  // verschobene Linien bleiben, bis man speichert oder zurücknimmt
                Seek(*s, t);
            }
        } else if (PtInRect(&o, pt)) {
            double span = s->v1 - s->v0, mid = s->len * (pt.x - o.left) / (o.right - o.left);
            s->v0 = std::max(0.0, std::min(s->len - span, mid - span / 2));
            s->v1 = s->v0 + span;
            Redraw(*s);
        }
        return 0;
    }
    case WM_RBUTTONDOWN: {  // ab hier hören
        POINT pt = {GET_X_LPARAM(lp), GET_Y_LPARAM(lp)};
        RECT w = Wave();
        if (PtInRect(&w, pt)) {
            s->cursor = T(*s, pt.x);
            Preview(*s, s->cursor, s->len);
            s->listening = true;
        }
        return 0;
    }
    case WM_MOUSEMOVE:
        if (s->drag) Move(*s, s->drag, T(*s, GET_X_LPARAM(lp)));
        return 0;
    case WM_LBUTTONUP:
        if (s->drag) { s->drag = 0; ReleaseCapture(); }
        return 0;
    case WM_MOUSEWHEEL: {
        POINT pt = {GET_X_LPARAM(lp), GET_Y_LPARAM(lp)};
        ScreenToClient(h, &pt);
        int dir = GET_WHEEL_DELTA_WPARAM(wp) > 0 ? 1 : -1;
        for (int which = 1; which <= 2; which++)
            for (int u = 0; u < 3; u++) {
                RECT r = Wheel(which, u);
                if (!PtInRect(&r, pt)) continue;
                double step = u == 0 ? 60.0 : u == 1 ? 1.0 : (GET_KEYSTATE_WPARAM(wp) & MK_SHIFT) ? 0.01 : 0.001;
                Remember(*s);
                Move(*s, which, (which == 1 ? s->a : s->b) + dir * step);
                double t = which == 1 ? s->a : s->b, span = s->v1 - s->v0;
                if (t < s->v0 || t > s->v1) {  // Ausschnitt der Linie nachführen
                    s->v0 = std::max(0.0, std::min(s->len - span, t - span / 2));
                    s->v1 = s->v0 + span;
                }
                return 0;
            }
        if (GET_KEYSTATE_WPARAM(wp) & MK_SHIFT) {
            double span = s->v1 - s->v0;
            s->v0 = std::max(0.0, std::min(s->len - span, s->v0 - dir * span * 0.2));
            s->v1 = s->v0 + span;
            Redraw(*s);
        } else Zoom(*s, dir > 0 ? 0.7 : 1 / 0.7, T(*s, pt.x));
        return 0;
    }
    case WM_KEYDOWN:
        if (wp == VK_LEFT || wp == VK_RIGHT) {
            double step = GetKeyState(VK_CONTROL) < 0 ? 0.001 : GetKeyState(VK_SHIFT) < 0 ? 0.1 : 0.01;
            Remember(*s);
            Move(*s, s->sel, (s->sel == 1 ? s->a : s->b) + (wp == VK_LEFT ? -step : step));
        } else if (wp == VK_SPACE) Command(*s, ID_LISTEN);
        else if (wp == VK_TAB) { s->sel = 3 - s->sel; Redraw(*s); }
        return 0;
    case WM_DRAWITEM: DrawButton(*s, *(DRAWITEMSTRUCT*)lp); return TRUE;
    case WM_COMMAND:
        if (HIWORD(wp) == BN_CLICKED) Command(*s, LOWORD(wp));
        return 0;
    case WM_CLOSE: return 0;  // zu geht es nur über den Knopf oben rechts (nicht Esc oder Alt+F4)
    case WM_NCDESTROY:
        s->host.quiet();
        SetWindowLongPtrW(h, GWLP_USERDATA, 0);
        for (HGDIOBJ o : {(HGDIOBJ)s->text, (HGDIOBJ)s->big, (HGDIOBJ)s->tiny}) DeleteObject(o);
        if (g_ed == s) g_ed = nullptr;
        delete s;
        break;
    }
    return DefWindowProcW(h, msg, wp, lp);
}

inline void Follow(int barX, int y, int h, int shownX, int hiddenX) {
    if (!g_ed) return;
    double t = hiddenX > shownX ? std::max(0.0, std::min(1.0, (double)(barX - shownX) / (hiddenX - shownX))) : 0;
    if (t > 0.97) { ShowWindow(g_ed->wnd, SW_HIDE); return; }
    int w = hb::Px(kW), docked = shownX - hb::Px(kGap) - w;
    MONITORINFO mi = {sizeof(mi)};
    GetMonitorInfoW(MonitorFromPoint({shownX, y}, MONITOR_DEFAULTTONEAREST), &mi);
    docked = std::max(docked, (int)mi.rcWork.left);
    SetWindowPos(g_ed->wnd, HWND_TOPMOST, docked + (int)((hiddenX - docked) * t), y + std::max(0, (h - hb::Px(kH)) / 2), w, hb::Px(kH), SWP_NOACTIVATE | SWP_SHOWWINDOW);
}
inline void Hide() {
    if (g_ed) ShowWindow(g_ed->wnd, SW_HIDE);
}
inline void Close() {
    if (g_ed) DestroyWindow(g_ed->wnd);
}

inline void Open(HWND owner, const std::wstring& songId, const std::wstring& title, COLORREF tint, Host host) {
    Close();
    static bool registered = false;
    if (!registered) {
        WNDCLASSW wc = {};
        wc.lpfnWndProc = Proc;
        wc.hInstance = GetModuleHandleW(nullptr);
        wc.lpszClassName = L"HbCutWin";
        wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        wc.style = CS_DROPSHADOW;
        RegisterClassW(&wc);
        registered = true;
    }
    State* s = new State();
    s->songId = songId;
    s->title = title;
    s->host = std::move(host);
    s->th = ThemeFrom(tint);
    s->wnd = CreateWindowExW(WS_EX_TOPMOST | WS_EX_TOOLWINDOW, L"HbCutWin", L"Schneiden", WS_POPUP | WS_CLIPCHILDREN, 0, 0, hb::Px(kW), hb::Px(kH), owner, nullptr,
                             GetModuleHandleW(nullptr), nullptr);
    if (!s->wnd) { delete s; return; }
    int round = 2;  // DWMWCP_ROUND
    DwmSetWindowAttribute(s->wnd, 33, &round, sizeof(round));
    auto mk = [](int px, int weight) {
        return CreateFontW(-hb::Px(px), 0, 0, 0, weight, 0, 0, 0, DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH,
                           hb::g_style.font.c_str());
    };
    s->text = mk(15, FW_NORMAL);
    s->big = mk(19, FW_SEMIBOLD);
    s->tiny = mk(13, FW_NORMAL);
    auto button = [&](const wchar_t* label, int id, int x, int y, int w) {
        CreateWindowExW(0, L"BUTTON", label, WS_CHILD | WS_VISIBLE | BS_OWNERDRAW, hb::Px(x), hb::Px(y), hb::Px(w), hb::Px(34), s->wnd, (HMENU)(INT_PTR)id,
                        GetModuleHandleW(nullptr), nullptr);
    };
    button(L"▶ Anfang", ID_START, 24, 412, 130);
    button(L"▶ Auswahl", ID_PLAY, 162, 412, 130);
    button(L"▶ Ende", ID_END, 300, 412, 130);
    button(L"▶ Danach", ID_SEAM, 438, 412, 130);
    button(L"Ganzer Song", ID_ALL, kW - 24 - 130, 412, 130);
    button(L"Auswahl wegschneiden", ID_REMOVE, 24, 460, 220);
    button(L"Nur Auswahl behalten", ID_KEEP, 252, 460, 220);
    button(L"Rückgängig", ID_UNDO, kW - 24 - 150, 460, 150);
    button(L"✕", ID_CLOSE, kW - 46, 11, 34);
    button(L"Alle Schnitte entfernen", ID_CLEAR, 24, 502, 220);
    auto middle = [&](const wchar_t* label, int id, int y) {  // zwischen den Rädern, etwas flacher
        button(label, id, 270, y, 220);
        SetWindowPos(GetDlgItem(s->wnd, id), nullptr, 0, 0, hb::Px(220), hb::Px(26), SWP_NOMOVE | SWP_NOZORDER);
    };
    middle(L"▶ Probehören", ID_LISTEN, 302);
    middle(L"Hier = Anfang", ID_SETA, 330);
    middle(L"Hier = Ende", ID_SETB, 358);
    SetWindowLongPtrW(s->wnd, GWLP_USERDATA, (LONG_PTR)s);
    g_ed = s;
    Reload(*s);
    SetTimer(s->wnd, 1, 60, nullptr);
}

}  // namespace cutwin
