// Equalizer-Fenster: acht Schieberegler und die Voreinstellungen. Änderungen sind sofort zu hören.
#pragma once
#include <windows.h>
#include <windowsx.h>
#include <dwmapi.h>
#include <array>
#include <functional>
#include <string>
#include "eq.h"
#include "popup.h"
#include "theme.h"

namespace eqwin {

constexpr int kW = 600, kH = 420, kTop = 118, kBottom = 340, kLeft = 66, kStep = 66, kMax = 12;
using Gains = std::array<int, eq::kBands>;

struct State {
    HWND wnd = nullptr;
    Gains db{};
    Theme th;
    std::function<void(const Gains&)> changed;
    HFONT text = nullptr, big = nullptr, tiny = nullptr;
    int drag = -1;
    bool done = false;
};

inline std::wstring PresetName(const Gains& db) {
    for (auto& p : eq::kPresets) {
        bool same = true;
        for (int i = 0; i < eq::kBands; i++) same = same && (int)p.db[i] == db[i];
        if (same) return p.name;
    }
    return L"Eigene Einstellung";
}

inline RECT PresetRect() { return {hb::Px(28), hb::Px(58), hb::Px(268), hb::Px(92)}; }
inline RECT ResetRect() { return {hb::Px(kW - 150), hb::Px(58), hb::Px(kW - 28), hb::Px(92)}; }
inline RECT CloseRect() { return {hb::Px(kW - 44), hb::Px(12), hb::Px(kW - 12), hb::Px(44)}; }
inline int SliderX(int i) { return hb::Px(kLeft + i * kStep + 8); }
inline int KnobY(int db) { return hb::Px(kTop) + (hb::Px(kBottom) - hb::Px(kTop)) * (kMax - db) / (2 * kMax); }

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

inline void Paint(State& s, HDC dc) {
    using hb::Px;
    Fill(dc, {0, 0, Px(kW), Px(kH)}, s.th.bg);
    SetBkMode(dc, TRANSPARENT);
    Text(dc, s.big, s.th.text, L"Equalizer", {Px(28), Px(14), Px(kW - 60), Px(46)}, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    Text(dc, s.text, s.th.dim, L"✕", CloseRect(), DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    RECT pr = PresetRect(), rr = ResetRect();
    hb::Round(dc, pr, Px(8), s.th.line);
    Text(dc, s.text, s.th.text, PresetName(s.db), {pr.left + Px(14), pr.top, pr.right - Px(30), pr.bottom}, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
    Text(dc, s.tiny, s.th.dim, L"▼", {pr.right - Px(30), pr.top, pr.right - Px(8), pr.bottom}, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    Text(dc, s.text, s.th.dim, L"Zurücksetzen", rr, DT_RIGHT | DT_VCENTER | DT_SINGLELINE);
    // Skala links
    for (int v : {kMax, 0, -kMax}) {
        int y = KnobY(v);
        Text(dc, s.tiny, s.th.dim, (v > 0 ? L"+" : L"") + std::to_wstring(v), {Px(14), y - Px(9), Px(48), y + Px(9)}, DT_RIGHT | DT_VCENTER | DT_SINGLELINE);
    }
    Fill(dc, {Px(56), KnobY(0), Px(kW - 28), KnobY(0) + 1}, s.th.line);
    static const wchar_t* hz[] = {L"100", L"200", L"400", L"800", L"1,6k", L"3,2k", L"6,4k", L"12,8k"};
    for (int i = 0; i < eq::kBands; i++) {
        int x = SliderX(i), y = KnobY(s.db[i]), zero = KnobY(0);
        Fill(dc, {x - Px(2), Px(kTop), x + Px(2), Px(kBottom)}, s.th.line);
        Fill(dc, {x - Px(2), std::min(y, zero), x + Px(2), std::max(y, zero)}, s.th.accent);
        hb::Round(dc, {x - Px(11), y - Px(7), x + Px(11), y + Px(7)}, Px(8), s.drag == i ? s.th.accent : s.th.text);
        Text(dc, s.tiny, s.th.text, (s.db[i] > 0 ? L"+" : L"") + std::to_wstring(s.db[i]), {x - Px(30), Px(kTop - 24), x + Px(30), Px(kTop - 6)}, DT_CENTER | DT_SINGLELINE);
        Text(dc, s.tiny, s.th.dim, hz[i], {x - Px(30), Px(kBottom + 14), x + Px(30), Px(kBottom + 34)}, DT_CENTER | DT_SINGLELINE);
    }
    Text(dc, s.tiny, s.th.dim, L"Ziehen oder Mausrad · Doppelklick stellt einen Regler auf 0 · Angaben in dB, Frequenzen in Hz", {Px(28), Px(kH - 36), Px(kW - 20), Px(kH - 10)},
         DT_LEFT | DT_SINGLELINE | DT_END_ELLIPSIS);
}

inline void Set(State& s, int band, int db) {
    db = std::max(-kMax, std::min(kMax, db));
    if (s.db[band] == db) return;
    s.db[band] = db;
    s.changed(s.db);
    InvalidateRect(s.wnd, nullptr, FALSE);
}
inline int BandAt(POINT pt) {
    for (int i = 0; i < eq::kBands; i++)
        if (std::abs(pt.x - SliderX(i)) <= hb::Px(kStep / 2) && pt.y >= hb::Px(kTop - 12) && pt.y <= hb::Px(kBottom + 12)) return i;
    return -1;
}
inline int DbAt(int y) {
    double t = (double)(y - hb::Px(kTop)) / (hb::Px(kBottom) - hb::Px(kTop));
    return (int)std::lround(kMax - t * 2 * kMax);
}

inline void PickPreset(State& s) {
    HMENU m = CreatePopupMenu();
    for (int i = 0; i < eq::kPresetCount; i++)
        AppendMenuW(m, MF_STRING | (PresetName(s.db) == eq::kPresets[i].name ? MF_CHECKED : 0), i + 1, eq::kPresets[i].name);
    RECT r = PresetRect();
    POINT at = {r.left, r.bottom + 4};
    ClientToScreen(s.wnd, &at);
    int cmd = hb::Menu(m, s.wnd, at);
    DestroyMenu(m);
    if (!cmd) return;
    for (int i = 0; i < eq::kBands; i++) s.db[i] = (int)eq::kPresets[cmd - 1].db[i];
    s.changed(s.db);
    InvalidateRect(s.wnd, nullptr, FALSE);
}

inline LRESULT CALLBACK Proc(HWND h, UINT msg, WPARAM wp, LPARAM lp) {
    State* s = (State*)GetWindowLongPtrW(h, GWLP_USERDATA);
    if (!s) return DefWindowProcW(h, msg, wp, lp);
    POINT pt = {GET_X_LPARAM(lp), GET_Y_LPARAM(lp)};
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
    case WM_NCHITTEST: {
        ScreenToClient(h, &pt);
        RECT x = CloseRect();
        return pt.y < hb::Px(50) && !PtInRect(&x, pt) ? HTCAPTION : HTCLIENT;
    }
    case WM_LBUTTONDOWN: {
        RECT pr = PresetRect(), rr = ResetRect(), cr = CloseRect();
        if (PtInRect(&cr, pt)) s->done = true;
        else if (PtInRect(&pr, pt)) PickPreset(*s);
        else if (PtInRect(&rr, pt)) {
            s->db = Gains{};
            s->changed(s->db);
            InvalidateRect(h, nullptr, FALSE);
        } else if ((s->drag = BandAt(pt)) >= 0) {
            SetCapture(h);
            Set(*s, s->drag, DbAt(pt.y));
            InvalidateRect(h, nullptr, FALSE);
        }
        return 0;
    }
    case WM_MOUSEMOVE:
        if (s->drag >= 0) Set(*s, s->drag, DbAt(pt.y));
        return 0;
    case WM_LBUTTONUP:
        if (s->drag >= 0) ReleaseCapture();
        s->drag = -1;
        InvalidateRect(h, nullptr, FALSE);
        return 0;
    case WM_LBUTTONDBLCLK:
        if (BandAt(pt) >= 0) Set(*s, BandAt(pt), 0);
        return 0;
    case WM_MOUSEWHEEL: {
        ScreenToClient(h, &pt);
        int b = BandAt(pt);
        if (b >= 0) Set(*s, b, s->db[b] + (GET_WHEEL_DELTA_WPARAM(wp) > 0 ? 1 : -1));
        return 0;
    }
    case WM_KEYDOWN:
        if (wp == VK_ESCAPE) s->done = true;
        return 0;
    case WM_CLOSE: s->done = true; return 0;
    }
    return DefWindowProcW(h, msg, wp, lp);
}

// Zeigt das Fenster, bis es geschlossen wird; [changed] bekommt jede Änderung sofort
inline void Run(HWND owner, const Gains& start, COLORREF tint, std::function<void(const Gains&)> changed) {
    static bool registered = false;
    if (!registered) {
        WNDCLASSW wc = {};
        wc.lpfnWndProc = Proc;
        wc.hInstance = GetModuleHandleW(nullptr);
        wc.lpszClassName = L"HbEqualizer";
        wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        wc.style = CS_DROPSHADOW | CS_DBLCLKS;
        RegisterClassW(&wc);
        registered = true;
    }
    State s;
    s.db = start;
    s.th = ThemeFrom(tint);
    s.changed = std::move(changed);
    int w = hb::Px(kW), h = hb::Px(kH);
    RECT wa;
    SystemParametersInfoW(SPI_GETWORKAREA, 0, &wa, 0);
    s.wnd = CreateWindowExW(WS_EX_TOPMOST, L"HbEqualizer", L"Equalizer", WS_POPUP, (wa.left + wa.right - w) / 2, (wa.top + wa.bottom - h) / 2, w, h, owner, nullptr,
                            GetModuleHandleW(nullptr), nullptr);
    if (!s.wnd) return;
    int round = 2;
    DwmSetWindowAttribute(s.wnd, 33, &round, sizeof(round));
    auto mk = [](int px, int weight) {
        return CreateFontW(-hb::Px(px), 0, 0, 0, weight, 0, 0, 0, DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH, hb::g_style.font.c_str());
    };
    s.text = mk(15, FW_NORMAL);
    s.big = mk(22, FW_SEMIBOLD);
    s.tiny = mk(13, FW_NORMAL);
    SetWindowLongPtrW(s.wnd, GWLP_USERDATA, (LONG_PTR)&s);
    ShowWindow(s.wnd, SW_SHOW);
    SetForegroundWindow(s.wnd);
    SetFocus(s.wnd);
    MSG m;
    while (!s.done && IsWindow(s.wnd)) {
        if (GetMessageW(&m, nullptr, 0, 0) <= 0) {
            PostQuitMessage((int)m.wParam);
            break;
        }
        TranslateMessage(&m);
        DispatchMessageW(&m);
    }
    SetWindowLongPtrW(s.wnd, GWLP_USERDATA, 0);
    DestroyWindow(s.wnd);
    for (HGDIOBJ o : {(HGDIOBJ)s.text, (HGDIOBJ)s.big, (HGDIOBJ)s.tiny}) DeleteObject(o);
}

}  // namespace eqwin
