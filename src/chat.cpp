// Claude-Chat: eigenes (nicht durchsichtiges) Fenster mit WebView2, über dem Inhaltsbereich der Leiste.
#define NOMINMAX
#include "chat.h"
#include <shlobj.h>
#include <dwmapi.h>
#include <wrl.h>
#include "WebView2.h"

using Microsoft::WRL::Callback;
using Microsoft::WRL::ComPtr;

struct WebPane {
    HWND wnd = nullptr;
    ComPtr<ICoreWebView2Environment> env;
    ComPtr<ICoreWebView2Controller> ctl;
    ComPtr<ICoreWebView2> web;
    bool creating = false;
    std::wstring status, pending, site;
    RECT last = {};
};
static WebPane g_pane[2] = {{nullptr, {}, {}, {}, false, L"", L"https://claude.ai/new", L"claude.ai"},
                            {nullptr, {}, {}, {}, false, L"", L"https://discord.com/login", L"discord.com"}};

static void Fit(int i) {
    WebPane& p = g_pane[i];
    if (!p.ctl || !p.wnd) return;
    RECT r;
    GetClientRect(p.wnd, &r);
    p.ctl->put_Bounds(r);
}

static LRESULT CALLBACK ChatProc(HWND h, UINT m, WPARAM wp, LPARAM lp) {
    switch (m) {
    case WM_SIZE:
        for (int i = 0; i < 2; i++)
            if (g_pane[i].wnd == h) Fit(i);
        return 0;
    case WM_ERASEBKGND: {  // dunkler Grund, solange die Seite lädt
        RECT r;
        GetClientRect(h, &r);
        HBRUSH b = CreateSolidBrush(RGB(38, 38, 36));
        FillRect((HDC)wp, &r, b);
        DeleteObject(b);
        return 1;
    }
    case WM_MOUSEACTIVATE:
        return MA_ACTIVATE;
    }
    return DefWindowProcW(h, m, wp, lp);
}

static std::wstring ProfileDir() {
    PWSTR p = nullptr;
    std::wstring d;
    if (SUCCEEDED(SHGetKnownFolderPath(FOLDERID_LocalAppData, 0, nullptr, &p))) d = p;
    CoTaskMemFree(p);
    return d + L"\\HoverBar\\webview";
}

static void CreateWebView(int i) {
    WebPane& p = g_pane[i];
    if (p.creating || p.ctl) return;
    p.creating = true;
    p.status = L"Lädt …";
    HRESULT hr = CreateCoreWebView2EnvironmentWithOptions(
        nullptr, ProfileDir().c_str(), nullptr,
        Callback<ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler>([i](HRESULT res, ICoreWebView2Environment* env) -> HRESULT {
            WebPane& p = g_pane[i];
            if (FAILED(res) || !env || !p.wnd) {
                p.creating = false;
                p.status = L"Webansicht konnte nicht gestartet werden (WebView2-Laufzeit fehlt?).";
                return S_OK;
            }
            p.env = env;
            env->CreateCoreWebView2Controller(
                p.wnd, Callback<ICoreWebView2CreateCoreWebView2ControllerCompletedHandler>([i](HRESULT r2, ICoreWebView2Controller* ctl) -> HRESULT {
                           WebPane& p = g_pane[i];
                           p.creating = false;
                           if (FAILED(r2) || !ctl || !p.wnd) {
                               p.status = L"Webansicht konnte nicht erstellt werden.";
                               return S_OK;
                           }
                           p.ctl = ctl;
                           ctl->get_CoreWebView2(&p.web);
                           // dunkler Hintergrund passend zur Leiste
                           ComPtr<ICoreWebView2Controller2> c2;
                           if (SUCCEEDED(ctl->QueryInterface(IID_PPV_ARGS(&c2)))) c2->put_DefaultBackgroundColor({255, 38, 38, 36});
                           ComPtr<ICoreWebView2Settings> s;
                           if (p.web && SUCCEEDED(p.web->get_Settings(&s))) {
                               s->put_AreDevToolsEnabled(FALSE);
                               s->put_IsStatusBarEnabled(FALSE);
                           }
                           // Links zu anderen Seiten im normalen Browser öffnen, claude.ai bleibt hier
                           if (p.web) {
                               EventRegistrationToken tok;
                               p.web->add_NewWindowRequested(
                                   Callback<ICoreWebView2NewWindowRequestedEventHandler>([](ICoreWebView2*, ICoreWebView2NewWindowRequestedEventArgs* a) -> HRESULT {
                                       LPWSTR uri = nullptr;
                                       if (SUCCEEDED(a->get_Uri(&uri)) && uri) {
                                           std::wstring u = uri;
                                           CoTaskMemFree(uri);
                                           // Anmelde-Fenster (Google, Apple, claude.ai selbst) im eigenen Popup lassen,
                                           // sonst kommt die Anmeldung nie im Chat an
                                           size_t hs = u.find(L"://");
                                           std::wstring host = hs == std::wstring::npos ? L"" : u.substr(hs + 3, u.find(L'/', hs + 3) - hs - 3);
                                           for (auto& c : host) c = towlower(c);
                                           auto ends = [&](const wchar_t* d) {
                                               size_t n = wcslen(d);
                                               return host == d + 1 || (host.size() > n && host.compare(host.size() - n, n, d) == 0);
                                           };
                                           if (ends(L".google.com") || ends(L".apple.com") || ends(L".claude.ai") || ends(L".anthropic.com") || ends(L".discord.com"))
                                               return S_OK;  // WebView2 öffnet ein eigenes Fenster (mit Verbindung zur Seite)
                                           ShellExecuteW(nullptr, L"open", u.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
                                       }
                                       a->put_Handled(TRUE);
                                       return S_OK;
                                   }).Get(),
                                   &tok);
                               p.web->Navigate(p.pending.c_str());
                           }
                           Fit(i);
                           if (i == 1) ctl->put_ZoomFactor(0.8);  // die Leiste ist schmal
                           ctl->put_IsVisible(TRUE);
                           ctl->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
                           p.status.clear();
                           return S_OK;
                       }).Get());
            return S_OK;
        }).Get());
    if (FAILED(hr)) {
        p.creating = false;
        p.status = L"WebView2-Laufzeit nicht gefunden.";
    }
}

void Chat_Show(HWND owner, const RECT& sr, int corner, int id) {
    WebPane& p = g_pane[id];
    static bool reg = false;
    if (!reg) {
        WNDCLASSW wc = {};
        wc.lpfnWndProc = ChatProc;
        wc.hInstance = GetModuleHandleW(nullptr);
        wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        wc.lpszClassName = L"HoverBarChat";
        RegisterClassW(&wc);
        reg = true;
    }
    if (!p.wnd) {
        p.wnd = CreateWindowExW(WS_EX_TOOLWINDOW | WS_EX_TOPMOST | WS_EX_LAYERED, L"HoverBarChat", id ? L"Discord" : L"Claude", WS_POPUP | WS_CLIPCHILDREN,
                                sr.left, sr.top, sr.right - sr.left, sr.bottom - sr.top, owner, nullptr, GetModuleHandleW(nullptr), nullptr);
        if (!p.wnd) return;
        SetLayeredWindowAttributes(p.wnd, 0, id ? 235 : 178, LWA_ALPHA);  // durchsichtig: die Glasleiste scheint durch
        // runde Ecken wie die Karten der Leiste (Windows 11)
        DWM_WINDOW_CORNER_PREFERENCE pref = DWMWCP_ROUNDSMALL;
        DwmSetWindowAttribute(p.wnd, DWMWA_WINDOW_CORNER_PREFERENCE, &pref, sizeof(pref));
        (void)corner;
    }
    // nur bei Änderung verschieben/zeigen – und nie aktivieren (sonst verliert das Eingabefeld bei jedem Neuzeichnen den Fokus)
    bool wasVisible = IsWindowVisible(p.wnd) != FALSE;
    if (!wasVisible || !EqualRect(&p.last, &sr)) {
        p.last = sr;
        SetWindowPos(p.wnd, HWND_TOPMOST, sr.left, sr.top, sr.right - sr.left, sr.bottom - sr.top, SWP_SHOWWINDOW | SWP_NOACTIVATE);
    }
    if (!p.ctl) CreateWebView(id);
    else if (!wasVisible) {
        p.ctl->put_IsVisible(TRUE);
        Fit(id);
    }
}

void Chat_Hide(int id) {
    WebPane& p = g_pane[id];
    if (p.ctl) p.ctl->put_IsVisible(FALSE);
    if (p.wnd) ShowWindow(p.wnd, SW_HIDE);
}

void Chat_Free(int id) {
    WebPane& p = g_pane[id];
    if (p.web) {  // Seite merken (laufende Unterhaltung), damit sie beim nächsten Öffnen wieder kommt
        LPWSTR u = nullptr;
        if (SUCCEEDED(p.web->get_Source(&u)) && u) {
            std::wstring s = u;
            if (s.find(p.site) != std::wstring::npos) p.pending = s;
            CoTaskMemFree(u);
        }
    }
    if (p.ctl) p.ctl->Close();
    p.web.Reset();
    p.ctl.Reset();
    p.env.Reset();
    if (p.wnd) { DestroyWindow(p.wnd); p.wnd = nullptr; }
    p.creating = false;
    p.status.clear();
}

bool Chat_IsOwnWindow(HWND h) {
    for (auto& p : g_pane)
        if (p.wnd && h && (h == p.wnd || IsChild(p.wnd, h) || GetAncestor(h, GA_ROOT) == p.wnd)) return true;
    return false;
}

void Chat_Navigate(const std::wstring& url) {
    g_pane[0].pending = url;
    if (g_pane[0].web) g_pane[0].web->Navigate(url.c_str());
}

std::wstring Chat_Status(int id) { return g_pane[id].status; }
