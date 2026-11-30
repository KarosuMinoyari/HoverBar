// Siehe discord.h. Ein Hintergrund-Thread hält die Verbindung; Nachrichten bleiben nur im Arbeitsspeicher.
#include "discord.h"
#include <shlobj.h>
#include <wincrypt.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Foundation.Collections.h>
#include <winrt/Windows.Data.Json.h>
#include <winrt/Windows.Web.Http.h>
#include <winrt/Windows.Web.Http.Headers.h>
#include <algorithm>
#include <atomic>
#include <mutex>
#include <set>
#include <urlmon.h>
#include <thread>
#include "fileio.h"

using namespace winrt::Windows::Data::Json;
using winrt::hstring;

namespace {

std::mutex g_lock;
DcState g_state;
std::thread g_thread;
std::atomic<bool> g_stop{false};
HWND g_notify = nullptr;
UINT g_msg = 0;
std::atomic<int> g_actions{0};  // gewünschte Aktionen, je ein Bit
std::set<std::wstring> g_speaking;  // wer gerade spricht (unter g_lock)
std::wstring g_why;  // letzter Fehler von Discord (nur im Hintergrund-Thread benutzt)

struct Setup { std::wstring id, secret, access, refresh; };

std::wstring SetupFile() {
    wchar_t* p = nullptr;
    std::wstring dir;
    if (SUCCEEDED(SHGetKnownFolderPath(FOLDERID_RoamingAppData, 0, nullptr, &p))) dir = p;
    CoTaskMemFree(p);
    dir += L"\\HoverBar";
    CreateDirectoryW(dir.c_str(), nullptr);
    return dir + L"\\discord.dat";
}

// Datei: vier Zeilen, als Ganzes mit dem Windows-Konto verschlüsselt
bool LoadSetup(Setup& s) {
    std::vector<BYTE> raw;
    if (!ReadAll(SetupFile(), raw) || raw.empty()) return false;
    DATA_BLOB in{(DWORD)raw.size(), raw.data()}, out{};
    if (!CryptUnprotectData(&in, nullptr, nullptr, nullptr, nullptr, 0, &out)) return false;
    std::wstring all((const wchar_t*)out.pbData, out.cbData / sizeof(wchar_t));
    LocalFree(out.pbData);
    std::wstring* part[] = {&s.id, &s.secret, &s.access, &s.refresh};
    size_t a = 0;
    for (auto* p : part) {
        size_t b = all.find(L'\n', a);
        if (a <= all.size()) *p = all.substr(a, b == std::wstring::npos ? std::wstring::npos : b - a);
        a = b == std::wstring::npos ? all.size() + 1 : b + 1;
    }
    return !s.id.empty() && !s.secret.empty();
}

void StoreSetup(const Setup& s) {
    std::wstring all = s.id + L"\n" + s.secret + L"\n" + s.access + L"\n" + s.refresh;
    DATA_BLOB in{(DWORD)(all.size() * sizeof(wchar_t)), (BYTE*)all.data()}, out{};
    if (!CryptProtectData(&in, L"HoverBar Discord", nullptr, nullptr, nullptr, 0, &out)) return;
    WriteAtomic(SetupFile(), out.pbData, out.cbData);
    LocalFree(out.pbData);
}

void Changed() {
    if (g_notify) PostMessageW(g_notify, g_msg, 0, 0);
}
void SetStatus(const std::wstring& text) {
    {
        std::lock_guard<std::mutex> l(g_lock);
        g_state.connected = false;
        g_state.status = text;
        g_state.channel.clear();
        g_state.members.clear();
    }
    Changed();
}

// ---------------------------------------------------------------- JSON (alles kann fehlen oder null sein)

JsonObject Obj(const JsonObject& o, const wchar_t* key) {
    if (o && o.HasKey(key) && o.GetNamedValue(key).ValueType() == JsonValueType::Object) return o.GetNamedObject(key);
    return nullptr;
}
std::wstring Str(const JsonObject& o, const wchar_t* key) {
    if (o && o.HasKey(key) && o.GetNamedValue(key).ValueType() == JsonValueType::String) return std::wstring(o.GetNamedString(key));
    return L"";
}
bool Flag(const JsonObject& o, const wchar_t* key) {
    return o && o.HasKey(key) && o.GetNamedValue(key).ValueType() == JsonValueType::Boolean && o.GetNamedBoolean(key);
}

// ---------------------------------------------------------------- Verbindung (Pipe): 4 Byte Art, 4 Byte Länge, JSON

struct Pipe {
    HANDLE h = INVALID_HANDLE_VALUE;
    int nonce = 0;
    ~Pipe() { if (h != INVALID_HANDLE_VALUE) CloseHandle(h); }

    bool Open() {
        for (int i = 0; i < 10 && h == INVALID_HANDLE_VALUE; i++)
            h = CreateFileW((L"\\\\.\\pipe\\discord-ipc-" + std::to_wstring(i)).c_str(), GENERIC_READ | GENERIC_WRITE, 0, nullptr, OPEN_EXISTING, 0, nullptr);
        return h != INVALID_HANDLE_VALUE;
    }
    bool Send(int op, const JsonObject& o) {
        std::string body = winrt::to_string(o.Stringify());
        std::string frame(8, '\0');
        int len = (int)body.size();
        memcpy(&frame[0], &op, 4);
        memcpy(&frame[4], &len, 4);
        frame += body;
        DWORD done = 0;
        return WriteFile(h, frame.data(), (DWORD)frame.size(), &done, nullptr) && done == frame.size();
    }
    bool Read(void* to, DWORD n) {
        BYTE* p = (BYTE*)to;
        while (n) {
            DWORD got = 0;
            if (!ReadFile(h, p, n, &got, nullptr) || !got) return false;
            p += got;
            n -= got;
        }
        return true;
    }
    // 1 = Nachricht, 0 = nichts da, -1 = Verbindung weg
    int Receive(JsonObject& out, DWORD wait) {
        ULONGLONG end = GetTickCount64() + wait;
        for (;;) {
            DWORD have = 0;
            if (!PeekNamedPipe(h, nullptr, 0, nullptr, &have, nullptr)) return -1;
            if (have >= 8) break;
            if (g_stop || GetTickCount64() >= end) return 0;
            Sleep(50);
        }
        int head[2];
        if (!Read(head, 8) || head[1] < 0 || head[1] > 4 * 1024 * 1024) return -1;
        std::string body((size_t)head[1], '\0');
        if (head[1] && !Read(&body[0], (DWORD)head[1])) return -1;
        if (head[0] == 2) return -1;  // Discord schließt
        if (!JsonObject::TryParse(winrt::to_hstring(body), out)) return 0;
        return 1;
    }
    std::wstring Command(const wchar_t* cmd, const JsonObject& args, const wchar_t* evt = nullptr) {
        std::wstring id = std::to_wstring(++nonce);
        JsonObject o;
        o.SetNamedValue(L"cmd", JsonValue::CreateStringValue(cmd));
        o.SetNamedValue(L"args", args);
        o.SetNamedValue(L"nonce", JsonValue::CreateStringValue(id));
        if (evt) o.SetNamedValue(L"evt", JsonValue::CreateStringValue(evt));
        return Send(1, o) ? id : L"";
    }
};

JsonObject Args(std::initializer_list<std::pair<const wchar_t*, std::wstring>> list) {
    JsonObject o;
    for (auto& p : list) o.SetNamedValue(p.first, JsonValue::CreateStringValue(p.second));
    return o;
}

// Profilbild einmal vom Discord-Bilderserver holen; ID und Prüfwert werden geprüft, weil daraus ein Dateiname wird
std::wstring Avatar(const std::wstring& id, const std::wstring& hash) {
    if (id.empty() || hash.empty() || id.find_first_not_of(L"0123456789") != std::wstring::npos ||
        hash.find_first_not_of(L"0123456789abcdef_") != std::wstring::npos)
        return L"";
    wchar_t temp[MAX_PATH];
    GetTempPathW(MAX_PATH, temp);
    std::wstring dir = std::wstring(temp) + L"HoverBarDiscord", file = dir + L"\\" + id + L"_" + hash + L".png";
    if (GetFileAttributesW(file.c_str()) != INVALID_FILE_ATTRIBUTES) return file;
    CreateDirectoryW(dir.c_str(), nullptr);
    std::wstring url = L"https://cdn.discordapp.com/avatars/" + id + L"/" + hash + L".png?size=128";
    return SUCCEEDED(URLDownloadToFileW(nullptr, url.c_str(), file.c_str(), 0, nullptr)) ? file : L"";
}

void OnSpeaking(const std::wstring& user, bool on) {
    {
        std::lock_guard<std::mutex> l(g_lock);
        if (on) g_speaking.insert(user);
        else g_speaking.erase(user);
    }
    Changed();
}

// Bild einer Benachrichtigung; nur vom Discord-Bilderserver, Dateiname aus einem Prüfwert der Adresse
std::wstring NoteIcon(const std::wstring& url) {
    if (url.rfind(L"https://cdn.discordapp.com/", 0) != 0) return L"";
    wchar_t temp[MAX_PATH];
    GetTempPathW(MAX_PATH, temp);
    std::wstring dir = std::wstring(temp) + L"HoverBarDiscord", file = dir + L"\\n_" + std::to_wstring(std::hash<std::wstring>()(url)) + L".img";
    if (GetFileAttributesW(file.c_str()) != INVALID_FILE_ATTRIBUTES) return file;
    CreateDirectoryW(dir.c_str(), nullptr);
    return SUCCEEDED(URLDownloadToFileW(nullptr, url.c_str(), file.c_str(), 0, nullptr)) ? file : L"";
}

void OnNotification(const JsonObject& data) {
    JsonObject msg = Obj(data, L"message");
    SYSTEMTIME t;
    GetLocalTime(&t);
    wchar_t time[8];
    swprintf(time, 8, L"%02d:%02d", t.wHour, t.wMinute);
    DcNote n{Str(data, L"title"), Str(data, L"body"), Str(data, L"channel_id"), Str(msg, L"guild_id"), NoteIcon(Str(data, L"icon_url")), time};
    {
        std::lock_guard<std::mutex> l(g_lock);
        g_state.notes.insert(g_state.notes.begin(), n);
        if (g_state.notes.size() > 100) g_state.notes.pop_back();
    }
    Changed();
}

void OnChannel(const JsonObject& data) {
    std::wstring name;
    std::vector<DcMember> members;
    if (data) {
        name = Str(data, L"name");
        if (name.empty() && !Str(data, L"id").empty()) name = L"Anruf";
        if (data.HasKey(L"voice_states") && data.GetNamedValue(L"voice_states").ValueType() == JsonValueType::Array)
            for (auto v : data.GetNamedArray(L"voice_states")) {
                if (v.ValueType() != JsonValueType::Object) continue;
                JsonObject o = v.GetObject(), s = Obj(o, L"voice_state"), u = Obj(o, L"user");
                DcMember m;
                m.name = Str(o, L"nick");
                if (m.name.empty()) m.name = Str(u, L"username");
                m.muted = Flag(s, L"mute") || Flag(s, L"self_mute");
                m.deaf = Flag(s, L"deaf") || Flag(s, L"self_deaf");
                m.id = Str(u, L"id");
                m.avatar = Avatar(m.id, Str(u, L"avatar"));
                members.push_back(m);
            }
    }
    bool differs;
    {
        std::lock_guard<std::mutex> l(g_lock);
        differs = name != g_state.channel || members.size() != g_state.members.size() ||
                  !std::equal(members.begin(), members.end(), g_state.members.begin(), [](const DcMember& a, const DcMember& b) {
                      return a.name == b.name && a.muted == b.muted && a.deaf == b.deaf;
                  });
        g_state.channel = name;
        g_state.members = members;
    }
    if (differs) Changed();
}

// Auf die Antwort zu einem Befehl warten; Benachrichtigungen dazwischen nicht verlieren. nullptr = Fehler oder keine Antwort.
JsonObject Answer(Pipe& p, const std::wstring& id, DWORD wait) {
    ULONGLONG end = GetTickCount64() + wait;
    while (!id.empty() && !g_stop && GetTickCount64() < end) {
        JsonObject o;
        int r = p.Receive(o, 500);
        if (r < 0) break;
        if (!r) continue;
        if (Str(o, L"nonce") == id) {
            if (Str(o, L"evt") == L"ERROR") {
                g_why = Str(Obj(o, L"data"), L"message");
                return nullptr;
            }
            JsonObject d = Obj(o, L"data");
            return d ? d : JsonObject();
        }
    }
    return nullptr;
}

// Token holen: grant "authorization_code" (code) oder "refresh_token"
bool Token(Setup& s, const wchar_t* grant, const wchar_t* key, const std::wstring& value) {
    try {
        using namespace winrt::Windows::Web::Http;
        auto form = winrt::single_threaded_map<hstring, hstring>();
        form.Insert(L"client_id", hstring(s.id));
        form.Insert(L"client_secret", hstring(s.secret));
        form.Insert(L"grant_type", grant);
        form.Insert(key, hstring(value));
        form.Insert(L"redirect_uri", L"http://localhost");
        HttpClient http;
        http.DefaultRequestHeaders().UserAgent().ParseAdd(L"HoverBar");
        auto res = http.PostAsync(winrt::Windows::Foundation::Uri(L"https://discord.com/api/oauth2/token"), HttpFormUrlEncodedContent(form)).get();
        JsonObject o;
        bool parsed = JsonObject::TryParse(res.Content().ReadAsStringAsync().get(), o);
        if (!res.IsSuccessStatusCode() || !parsed) {
            g_why = L"HTTP " + std::to_wstring((int)res.StatusCode()) + (parsed ? L" " + Str(o, L"error") : std::wstring());
            return false;
        }
        s.access = Str(o, L"access_token");
        s.refresh = Str(o, L"refresh_token");
        if (s.access.empty()) return false;
        StoreSetup(s);
        return true;
    } catch (winrt::hresult_error const& e) {
        g_why = std::wstring(e.message());
        return false;
    }
}

// Eine Verbindung vom Anmelden bis zum Abbruch. false = ohne neue Einrichtung zwecklos.
bool Session(Setup& s, bool& authorize) {
    Pipe p;
    if (!p.Open()) { SetStatus(L"Discord läuft nicht."); return true; }
    JsonObject hello = Args({{L"client_id", s.id}}), reply;
    hello.SetNamedValue(L"v", JsonValue::CreateNumberValue(1));
    if (!p.Send(0, hello) || p.Receive(reply, 10000) != 1) { SetStatus(L"Discord antwortet nicht. Stimmt die Client ID?"); return true; }

    auto authenticate = [&] { return !s.access.empty() && Answer(p, p.Command(L"AUTHENTICATE", Args({{L"access_token", s.access}})), 10000) != nullptr; };
    bool ok = authenticate();
    if (!ok && !s.refresh.empty() && Token(s, L"refresh_token", L"refresh_token", s.refresh)) ok = authenticate();
    if (!ok) {
        if (!authorize) { SetStatus(L"Nicht angemeldet. Richte Discord unter Erweiterungen neu ein."); return false; }
        authorize = false;  // nur ein Fenster je Einrichtung
        SetStatus(L"Bitte in Discord auf „Autorisieren“ klicken …");
        JsonObject args = Args({{L"client_id", s.id}});
        JsonArray scopes;
        for (const wchar_t* scope : {L"rpc", L"rpc.voice.read", L"rpc.voice.write", L"rpc.notifications.read"}) scopes.Append(JsonValue::CreateStringValue(scope));
        args.SetNamedValue(L"scopes", scopes);
        g_why = L"keine Antwort";
        JsonObject got = Answer(p, p.Command(L"AUTHORIZE", args), 120000);
        std::wstring code = Str(got, L"code");
        const wchar_t* step = code.empty() ? L"Erlaubnis" : nullptr;
        if (!step && !Token(s, L"authorization_code", L"code", code)) step = L"Secret/Token";
        if (!step && !authenticate()) step = L"Anmelden";
        if (step) {
            SetStatus(std::wstring(step) + L" fehlgeschlagen: " + g_why);
            return false;
        }
    }
    {
        std::lock_guard<std::mutex> l(g_lock);
        g_state.connected = true;
        g_state.status.clear();
    }
    Changed();

    ULONGLONG next = 0;
    p.Command(L"SUBSCRIBE", JsonObject(), L"NOTIFICATION_CREATE");
    std::wstring asked, askedVoice, channelId;
    g_actions = 0;
    while (!g_stop) {
        if (int todo = g_actions.exchange(0)) {
            bool mute, deaf;
            {
                std::lock_guard<std::mutex> l(g_lock);
                mute = g_state.selfMute;
                deaf = g_state.selfDeaf;
            }
            JsonObject args;
            if (todo & 1) args.SetNamedValue(L"mute", JsonValue::CreateBooleanValue(!mute));
            if (todo & 2) args.SetNamedValue(L"deaf", JsonValue::CreateBooleanValue(!deaf));
            if (todo & 3) p.Command(L"SET_VOICE_SETTINGS", args);
            if (todo & 4) {
                JsonObject leave;
                leave.SetNamedValue(L"channel_id", JsonValue::CreateNullValue());
                p.Command(L"SELECT_VOICE_CHANNEL", leave);
            }
            next = 0;  // gleich nachfragen
        }
        if (GetTickCount64() >= next) {  // alle 2 s nach dem Call fragen: erfasst Wechsel, Beitritte und Stummschalten
            next = GetTickCount64() + 2000;
            asked = p.Command(L"GET_SELECTED_VOICE_CHANNEL", JsonObject());
            askedVoice = p.Command(L"GET_VOICE_SETTINGS", JsonObject());
            if (asked.empty() || askedVoice.empty()) break;
        }
        JsonObject o;
        int r = p.Receive(o, 200);
        if (r < 0) break;
        if (!r) continue;
        if (Str(o, L"evt") == L"NOTIFICATION_CREATE") OnNotification(Obj(o, L"data"));
        else if (Str(o, L"evt") == L"SPEAKING_START") OnSpeaking(Str(Obj(o, L"data"), L"user_id"), true);
        else if (Str(o, L"evt") == L"SPEAKING_STOP") OnSpeaking(Str(Obj(o, L"data"), L"user_id"), false);
        else if (Str(o, L"nonce") == asked && Str(o, L"evt") != L"ERROR") {
            JsonObject data = Obj(o, L"data");
            std::wstring now = Str(data, L"id");
            if (now != channelId) {  // Sprech-Anzeige auf den neuen Kanal umstellen
                for (const wchar_t* evt : {L"SPEAKING_START", L"SPEAKING_STOP"}) {
                    if (!channelId.empty()) p.Command(L"UNSUBSCRIBE", Args({{L"channel_id", channelId}}), evt);
                    if (!now.empty()) p.Command(L"SUBSCRIBE", Args({{L"channel_id", now}}), evt);
                }
                channelId = now;
                std::lock_guard<std::mutex> l(g_lock);
                g_speaking.clear();
            }
            OnChannel(data);
        } else if (Str(o, L"nonce") == askedVoice && Str(o, L"evt") != L"ERROR") {
            JsonObject data = Obj(o, L"data");
            bool mute = Flag(data, L"mute"), deaf = Flag(data, L"deaf"), differs;
            {
                std::lock_guard<std::mutex> l(g_lock);
                differs = mute != g_state.selfMute || deaf != g_state.selfDeaf;
                g_state.selfMute = mute;
                g_state.selfDeaf = deaf;
            }
            if (differs) Changed();
        }
    }
    if (!g_stop) SetStatus(L"Verbindung zu Discord verloren.");
    return true;
}

void Run(bool authorize) {
    winrt::init_apartment(winrt::apartment_type::multi_threaded);
    Setup s;
    while (!g_stop && LoadSetup(s)) {
        bool again = false;
        try {
            again = Session(s, authorize);
        } catch (...) {
            SetStatus(L"Unerwartete Antwort von Discord.");
            again = true;
        }
        if (!again) break;
        for (int i = 0; i < 100 && !g_stop; i++) Sleep(100);
    }
    winrt::uninit_apartment();
}

}  // namespace

void Discord_Start(HWND notify, UINT msg, bool authorize) {
    Discord_Stop();
    g_notify = notify;
    g_msg = msg;
    g_stop = false;
    SetStatus(Discord_HasSetup() ? L"Verbinde …" : L"Noch nicht eingerichtet.");
    g_thread = std::thread(Run, authorize);
}

void Discord_Stop() {
    g_stop = true;
    if (g_thread.joinable()) g_thread.join();
}

DcState Discord_State() {
    std::lock_guard<std::mutex> l(g_lock);
    DcState s = g_state;
    for (auto& m : s.members) m.speaking = g_speaking.count(m.id) != 0;
    return s;
}

bool Discord_InCall() {
    std::lock_guard<std::mutex> l(g_lock);
    return g_state.connected && !g_state.channel.empty();
}

void Discord_Action(int what) { g_actions |= 1 << what; }

void Discord_MarkRead(int index) {
    std::lock_guard<std::mutex> l(g_lock);
    if (index >= 0 && index < (int)g_state.notes.size()) g_state.notes.erase(g_state.notes.begin() + index);
}

void Discord_MarkAllRead(bool direct) {
    std::lock_guard<std::mutex> l(g_lock);
    auto& n = g_state.notes;
    n.erase(std::remove_if(n.begin(), n.end(), [direct](const DcNote& note) { return note.guildId.empty() == direct; }), n.end());
}

bool Discord_HasSetup() {
    Setup s;
    return LoadSetup(s);
}

void Discord_SaveSetup(const std::wstring& clientId, const std::wstring& secret) {
    Discord_Stop();
    StoreSetup({clientId, secret, L"", L""});
}

void Discord_Forget() {
    Discord_Stop();
    DeleteFileW(SetupFile().c_str());
    std::lock_guard<std::mutex> l(g_lock);
    g_state = DcState();
}
