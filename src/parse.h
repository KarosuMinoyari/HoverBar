// Kleine Parser für Daten von außen (Spotify-CSV, Deezer-JSON). Test: tests\parse_test.cpp
#pragma once
#include <algorithm>
#include <cstdlib>
#include <cwchar>
#include <utility>
#include <string>
#include <vector>

// Schnitte vom Handy: "von-bis" in ms, Schritte mit ";", Bereiche mit ","; sortiert, überlappende zusammengefasst
inline std::vector<std::pair<int, int>> ParseCuts(const std::wstring& s) {
    std::vector<std::pair<int, int>> cut, merged;
    for (size_t p = 0; p < s.size();) {
        size_t e = s.find_first_of(L";,", p);
        if (e == std::wstring::npos) e = s.size();
        std::wstring part = s.substr(p, e - p);
        wchar_t *a = nullptr, *b = nullptr;
        long x = wcstol(part.c_str(), &a, 10);
        if (a != part.c_str() && *a == L'-') {
            long y = wcstol(a + 1, &b, 10);
            if (b != a + 1 && x >= 0 && y > x) cut.push_back({(int)x, (int)y});
        }
        p = e + 1;
    }
    std::sort(cut.begin(), cut.end());
    for (auto& r : cut) {
        if (!merged.empty() && r.first <= merged.back().second) merged.back().second = std::max(merged.back().second, r.second);
        else merged.push_back(r);
    }
    return merged;
}

// Bereiche sortieren, überlappende zusammenfassen, leere weglassen
template <class T>
inline std::vector<std::pair<T, T>> MergeCuts(std::vector<std::pair<T, T>> cut) {
    std::vector<std::pair<T, T>> merged;
    std::sort(cut.begin(), cut.end());
    for (auto& r : cut) {
        if (r.second <= r.first) continue;
        if (!merged.empty() && r.first <= merged.back().second) merged.back().second = std::max(merged.back().second, r.second);
        else merged.push_back(r);
    }
    return merged;
}

// Welche Blöcke wurden aus dem Original (no Blöcke) entfernt, damit die jetzige Datei (nc Blöcke) herauskommt?
// same(i, j): Block i des Originals gleich Block j von jetzt. false = die Dateien gehören nicht zusammen.
template <class Same>
inline bool FindCuts(size_t no, size_t nc, Same same, std::vector<std::pair<size_t, size_t>>& removed) {
    // nach einer Lücke müssen mehrere Blöcke am Stück passen; liegen zwei Schnitte enger zusammen, reicht im zweiten Anlauf einer
    for (size_t run : {8, 1}) {
        removed.clear();
        size_t i = 0, j = 0;
        while (j < nc) {
            if (i < no && same(i, j)) { i++, j++; continue; }
            size_t need = std::min(run, nc - j), k = i + 1, n = 0;
            for (; k + need <= no; k++) {
                for (n = 0; n < need && same(k + n, j + n);) n++;
                if (n == need) break;
            }
            if (n < need) break;
            removed.push_back({i, k});
            i = k;
        }
        if (j < nc) continue;
        if (i < no) removed.push_back({i, no});
        return true;
    }
    removed.clear();
    return false;
}

// Bereiche in der geschnittenen Datei (now) auf Zeiten im Original umrechnen und mit den vorhandenen Schnitten (old) zusammenfassen
inline std::vector<std::pair<double, double>> CutsInOriginal(const std::vector<std::pair<double, double>>& old, const std::vector<std::pair<double, double>>& now) {
    auto at = [&](double t, bool end) {
        for (auto& c : old) {
            if (end ? c.first >= t : c.first > t) break;
            t += c.second - c.first;
        }
        return t;
    };
    auto all = old;
    for (auto& c : now) all.push_back({at(c.first, false), at(c.second, true)});
    return MergeCuts(all);
}

// "Xing"-Block für den Anfang einer geschnittenen MP3: nennt die Blockzahl. Ohne ihn rechnet Windows die Länge aus
// Dateigröße und Bitrate und hört bei manchen Dateien Sekunden zu früh auf. hdr = Kopf eines Tonblocks, len = dessen Länge.
inline std::vector<unsigned char> InfoFrame(const unsigned char* hdr, size_t len, unsigned frames, unsigned bytes) {
    bool mpeg1 = ((hdr[1] >> 3) & 3) == 3, mono = (hdr[3] >> 6) == 3;
    size_t off = 4 + (mpeg1 ? (mono ? 17 : 32) : (mono ? 9 : 17));
    size_t n = len - ((hdr[2] >> 1) & 1);  // ohne Füllbyte
    if (n < off + 16) return {};
    std::vector<unsigned char> f(n, 0);
    f[0] = hdr[0];
    f[1] = hdr[1] | 1;  // ohne Prüfsumme
    f[2] = hdr[2] & ~2;
    f[3] = hdr[3];
    const char* tag = "Xing";  // mit "Info" rechnet Windows weiter über die Bitrate
    for (int i = 0; i < 4; i++) f[off + i] = tag[i];
    f[off + 7] = 3;  // Blockzahl und Bytezahl folgen
    unsigned total = bytes + (unsigned)n;
    for (int i = 0; i < 4; i++) {
        f[off + 8 + i] = (unsigned char)(frames >> (24 - 8 * i));
        f[off + 12 + i] = (unsigned char)(total >> (24 - 8 * i));
    }
    return f;
}

// Austauschdateien im Sync-Ordner heißen "<Name>.<Zeit in ms, 13 Ziffern>.<Endung>": Die MEGA-App am Handy lädt eine Datei gleichen
// Namens nie neu und kann vorhandene nicht überschreiben. Liefert die Zeit oder 0, wenn der Name nicht passt.
inline long long FileStamp(const std::wstring& name, const std::wstring& base, const std::wstring& ext) {
    if (name.size() != base.size() + ext.size() + 15 || name.compare(0, base.size() + 1, base + L".") || name.compare(base.size() + 14, std::wstring::npos, L"." + ext)) return 0;
    long long t = 0;
    for (size_t i = base.size() + 1; i < base.size() + 14; i++) {
        if (name[i] < L'0' || name[i] > L'9') return 0;
        t = t * 10 + (name[i] - L'0');
    }
    return t;
}

// Änderungen vom Handy (Zeilen "ID <Tab> Titel <Tab> Künstler <Tab> Cover [<Tab> Schnitte]"): je Song gilt die letzte Zeile,
// ein früheres Cover bleibt, wenn kein neues kommt (HoverMusic: Edits.parse)
inline std::string LatestEdits(const std::string& text) {
    struct Row { std::string id, names, cover, rest; };
    std::vector<Row> rows;
    for (size_t a = 0; a < text.size();) {
        size_t b = text.find('\n', a);
        if (b == std::string::npos) b = text.size();
        std::string line = text.substr(a, b - a);
        a = b + 1;
        if (!line.empty() && line.back() == '\r') line.pop_back();
        size_t t1 = line.find('\t'), t2 = t1 == std::string::npos ? t1 : line.find('\t', t1 + 1), t3 = t2 == std::string::npos ? t2 : line.find('\t', t2 + 1);
        if (t3 == std::string::npos) continue;
        size_t t4 = std::min(line.find('\t', t3 + 1), line.size());
        Row r{line.substr(0, t1), line.substr(t1, t3 + 1 - t1), line.substr(t3 + 1, t4 - t3 - 1), line.substr(t4)};
        auto it = std::find_if(rows.begin(), rows.end(), [&](const Row& x) { return x.id == r.id; });
        if (it == rows.end()) rows.push_back(r);
        else {
            if (r.cover.empty()) r.cover = it->cover;
            *it = r;
        }
    }
    std::string out;
    for (auto& r : rows) out += r.id + r.names + r.cover + r.rest + "\n";
    return out;
}

// Zeile eines Songtexts mit neuem Zeitstempel [mm:ss.hh] versehen; vorhandene Zeitstempel davor fallen weg
inline std::wstring StampLine(std::wstring line, double seconds) {
    while (!line.empty() && line[0] == L'[') {
        size_t e = line.find(L']');
        if (e == std::wstring::npos || e < 2 || line[1] < L'0' || line[1] > L'9') break;  // [Refrain] bleibt
        line.erase(0, e + 1);
    }
    int cs = seconds > 0 ? (int)(seconds * 100 + 0.5) : 0;
    wchar_t t[24];
    swprintf(t, 24, L"[%02d:%02d.%02d]", cs / 6000, cs / 100 % 60, cs % 100);
    return t + line;
}

// Für die Tabellenansicht im Editor: hinter die Zeitstempel am Zeilenanfang ein Tabulatorzeichen setzen (add) bzw. wieder entfernen.
// In der Datei steht nie ein Tabulator an dieser Stelle.
inline std::wstring LrcColumns(const std::wstring& text, bool add) {
    std::wstring out;
    for (size_t a = 0; a <= text.size();) {
        size_t nl = text.find_first_of(L"\r\n", a);
        size_t end = nl == std::wstring::npos ? text.size() : nl;
        size_t p = a;  // hinter dem letzten Zeitstempel
        while (p + 2 < end && text[p] == L'[' && text[p + 1] >= L'0' && text[p + 1] <= L'9') {
            size_t close = text.find(L']', p);
            if (close == std::wstring::npos || close >= end) break;
            p = close + 1;
        }
        size_t rest = p;
        if (p > a)
            while (rest < end && text[rest] == L'\t') rest++;
        out.append(text, a, p - a);
        if (add && p > a) out += L'\t';
        out.append(text, rest, end - rest);
        if (nl == std::wstring::npos) break;
        out += text[nl];
        a = nl + 1;
    }
    return out;
}

// Name des Ordners eines Songs im Sync-Ordner: wie die Datei, aber gekürzt (Windows-Pfade dürfen nicht beliebig lang sein)
inline std::wstring SongFolderName(const std::wstring& stem) {
    std::wstring n = stem.substr(0, 60);
    while (!n.empty() && (n.back() == L' ' || n.back() == L'.')) n.pop_back();  // das streicht Windows sonst selbst
    while (!n.empty() && n.front() == L' ') n.erase(0, 1);
    return n.empty() || n == L"Cover" || n == L"Songtexte" ? L"Song " + n : n;
}
// "…\Ordner\Datei.mp3": liegt die Datei in ihrem eigenen Ordner?
// Kopie der ungeschnittenen Datei: "<Name> (Original).mp3" neben dem Song
inline std::wstring OriginalPath(const std::wstring& file) {
    size_t dot = file.find_last_of(L'.');
    if (dot == std::wstring::npos) dot = file.size();
    return file.substr(0, dot) + L" (Original)" + file.substr(dot);
}

inline bool InOwnFolder(const std::wstring& file) {
    size_t slash = file.find_last_of(L'\\'), dot = file.find_last_of(L'.');
    if (slash == std::wstring::npos || slash == 0 || dot == std::wstring::npos || dot < slash) return false;
    size_t up = file.find_last_of(L'\\', slash - 1);
    if (up == std::wstring::npos) return false;
    return file.substr(up + 1, slash - up - 1) == SongFolderName(file.substr(slash + 1, dot - slash - 1));
}

// CSV mit Anführungszeichen ("" = ein Anführungszeichen, Komma und Zeilenumbruch darin erlaubt); BOM wird übersprungen
inline std::vector<std::vector<std::string>> ParseCsv(const std::string& s) {
    std::vector<std::vector<std::string>> rows;
    std::vector<std::string> row;
    std::string cell;
    bool quoted = false;
    for (size_t i = s.compare(0, 3, "\xEF\xBB\xBF") == 0 ? 3 : 0; i < s.size(); i++) {
        char c = s[i];
        if (quoted) {
            if (c != '"') cell += c;
            else if (i + 1 < s.size() && s[i + 1] == '"') cell += s[++i];
            else quoted = false;
        } else if (c == '"') quoted = true;
        else if (c == ',') { row.push_back(cell); cell.clear(); }
        else if (c == '\n') {
            row.push_back(cell);
            cell.clear();
            if (row.size() > 1 || !row[0].empty()) rows.push_back(row);
            row.clear();
        } else if (c != '\r') cell += c;
    }
    if (!cell.empty() || !row.empty()) { row.push_back(cell); rows.push_back(row); }
    return rows;
}

// Zeilen "<Video-ID> <Sekunden>" (yt-dlp --flat-playlist): erstes Video, dessen Länge höchstens tolerance abweicht; leer = keins
inline std::string PickByDuration(const std::string& lines, int seconds, int tolerance = 5) {
    for (size_t a = 0; a < lines.size();) {
        size_t b = lines.find('\n', a);
        if (b == std::string::npos) b = lines.size();
        std::string line = lines.substr(a, b - a);
        a = b + 1;
        size_t sp = line.find(' ');
        if (sp != 11) continue;  // keine Video-ID (z. B. eine Warnung)
        double d = atof(line.c_str() + sp + 1);
        if (d > 0 && d >= seconds - tolerance && d <= seconds + tolerance) return line.substr(0, sp);
    }
    return "";
}

// Suchtreffer "<Video-ID>|<Sekunden>|<Kanal>|<Titel>" (der Titel darf selbst "|" enthalten); andere Zeilen (Warnungen) zählen nicht
struct Hit11 { std::string id, channel, title; int seconds; };
inline std::vector<Hit11> ParseSearch(const std::string& lines) {
    std::vector<Hit11> out;
    for (size_t a = 0; a < lines.size();) {
        size_t b = lines.find('\n', a);
        if (b == std::string::npos) b = lines.size();
        std::string l = lines.substr(a, b - a);
        a = b + 1;
        if (!l.empty() && l.back() == '\r') l.pop_back();
        size_t p1 = l.find('|'), p2 = p1 == std::string::npos ? p1 : l.find('|', p1 + 1), p3 = p2 == std::string::npos ? p2 : l.find('|', p2 + 1);
        if (p1 != 11 || p3 == std::string::npos) continue;
        out.push_back({l.substr(0, p1), l.substr(p2 + 1, p3 - p2 - 1), l.substr(p3 + 1), (int)atof(l.c_str() + p1 + 1)});
    }
    return out;
}

// ---- iCal (Google Kalender): Termine im Zeitraum [from, to] (jjjjmmtt), Serien aufgelöst
struct IcsEvent { int date, minutes; std::string title; };  // minutes seit 0 Uhr, -1 = ganztägig

inline long IcsDays(int date) {  // Tage seit 1970
    int y = date / 10000, m = date / 100 % 100, d = date % 100;
    y -= m <= 2;
    long era = (y >= 0 ? y : y - 399) / 400;
    unsigned yoe = (unsigned)(y - era * 400), doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1, doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    return era * 146097 + (long)doe - 719468;
}
inline int IcsDate(long z) {
    z += 719468;
    long era = (z >= 0 ? z : z - 146096) / 146097;
    unsigned doe = (unsigned)(z - era * 146097), yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    unsigned doy = doe - (365 * yoe + yoe / 4 - yoe / 100), mp = (5 * doy + 2) / 153, d = doy - (153 * mp + 2) / 5 + 1, m = mp < 10 ? mp + 3 : mp - 9;
    return (int)((yoe + era * 400 + (m <= 2)) * 10000 + m * 100 + d);
}

// toLocal rechnet UTC-Zeiten ("...Z") um. shortcut: Zeiten mit TZID gelten als Ortszeit dieses PCs; bei Terminen aus anderen
// Zeitzonen um deren Unterschied daneben.
inline std::vector<IcsEvent> ParseIcs(const std::string& text, int from, int to, void (*toLocal)(int& date, int& minutes) = nullptr) {
    struct Raw { std::string uid, title, rule; int date = 0, minutes = -1, end = 0; bool utc = false, override_ = false, cancelled = false; std::vector<int> except; };
    std::vector<std::string> lines;
    for (size_t a = 0; a < text.size();) {  // Folgezeilen (beginnen mit Leerzeichen) anhängen
        size_t b = text.find('\n', a);
        if (b == std::string::npos) b = text.size();
        std::string l = text.substr(a, b - a);
        a = b + 1;
        if (!l.empty() && l.back() == '\r') l.pop_back();
        if (!l.empty() && (l[0] == ' ' || l[0] == '\t') && !lines.empty()) lines.back() += l.substr(1);
        else lines.push_back(l);
    }
    std::vector<Raw> raw;
    Raw cur;
    bool in = false;
    int nested = 0;
    for (auto& l : lines) {
        if (l == "BEGIN:VEVENT") { cur = Raw(); in = true; nested = 0; continue; }
        if (!in) continue;
        if (l == "END:VEVENT") { in = false; if (cur.date) raw.push_back(cur); continue; }
        if (l.rfind("BEGIN:", 0) == 0) { nested++; continue; }  // z. B. VALARM
        if (l.rfind("END:", 0) == 0) { nested--; continue; }
        size_t colon = l.find(':');
        if (nested || colon == std::string::npos) continue;
        std::string name = l.substr(0, l.find_first_of(";:")), value = l.substr(colon + 1);
        int date = atoi(value.substr(0, 8).c_str());
        if (name == "SUMMARY") {
            for (size_t i = 0; i < value.size(); i++) {
                if (value[i] == '\\' && i + 1 < value.size()) { i++; cur.title += value[i] == 'n' || value[i] == 'N' ? ' ' : value[i]; }
                else cur.title += value[i];
            }
        } else if (name == "DTSTART") {
            cur.date = date;
            if (value.size() >= 13 && value[8] == 'T') cur.minutes = atoi(value.substr(9, 2).c_str()) * 60 + atoi(value.substr(11, 2).c_str());
            cur.utc = value.back() == 'Z';
        } else if (name == "DTEND") cur.end = value.size() == 8 ? date : 0;
        else if (name == "UID") cur.uid = value;
        else if (name == "RRULE") cur.rule = value;
        else if (name == "STATUS") cur.cancelled = value == "CANCELLED";
        else if (name == "RECURRENCE-ID") { cur.override_ = true; cur.except.push_back(date); }
        else if (name == "EXDATE")
            for (size_t p = 0; p < value.size(); p = value.find(',', p) == std::string::npos ? value.size() : value.find(',', p) + 1)
                cur.except.push_back(atoi(value.substr(p, 8).c_str()));
    }
    for (auto& r : raw)  // geänderte Einzeltermine ersetzen den Serientermin
        if (r.override_ && !r.except.empty())
            for (auto& m : raw)
                if (!m.override_ && m.uid == r.uid) m.except.push_back(r.except[0]);
    std::vector<IcsEvent> out;
    auto emit = [&](const Raw& r, int date) {
        int minutes = r.minutes;
        if (r.utc && minutes >= 0 && toLocal) toLocal(date, minutes);
        if (date >= from && date <= to && out.size() < 5000) out.push_back({date, minutes, r.title.empty() ? "(ohne Titel)" : r.title});
    };
    for (auto& r : raw) {
        if (r.cancelled) continue;
        auto skipped = [&](int d) { return !r.override_ && std::find(r.except.begin(), r.except.end(), d) != r.except.end(); };
        auto field = [&](const char* key) {
            std::string k = std::string(key) + "=", s = ";" + r.rule;
            size_t p = s.find(";" + k);
            if (p == std::string::npos) return std::string();
            p += k.size() + 1;
            size_t e = s.find(';', p);
            return s.substr(p, e == std::string::npos ? std::string::npos : e - p);
        };
        if (r.rule.empty() || r.override_) {
            long a = IcsDays(r.date), b = r.minutes < 0 && r.end > r.date ? IcsDays(r.end) : a + 1;  // mehrtägig: Ende zählt nicht mit
            for (long d = a; d < b && d < a + 62; d++)
                if (!skipped(IcsDate(d))) emit(r, IcsDate(d));
            continue;
        }
        std::string freq = field("FREQ"), byday = field("BYDAY");
        int interval = std::max(1, atoi(field("INTERVAL").c_str())), count = atoi(field("COUNT").c_str());
        int until = atoi(field("UNTIL").substr(0, 8).c_str());
        static const char* wd[] = {"MO", "TU", "WE", "TH", "FR", "SA", "SU"};
        auto weekday = [](long d) { return (int)(((d + 3) % 7 + 7) % 7); };  // 0 = Montag
        long start = IcsDays(r.date), last = IcsDays(to);
        int made = 0;
        for (long d = start; d <= last && d < start + 366 * 60; d++) {
            int date = IcsDate(d);
            if (until && date > until) break;
            int dy = date / 10000 - r.date / 10000, dm = dy * 12 + date / 100 % 100 - r.date / 100 % 100;
            bool hit = false;
            if (freq == "DAILY") hit = (d - start) % interval == 0;
            else if (freq == "WEEKLY") {
                bool day = byday.empty() ? weekday(d) == weekday(start) : byday.find(wd[weekday(d)]) != std::string::npos;
                hit = day && ((d - weekday(d)) - (start - weekday(start))) / 7 % interval == 0;
            } else if (freq == "MONTHLY" && dm % interval == 0) {
                if (byday.size() >= 3) {  // z. B. 2TU = zweiter Dienstag, -1FR = letzter Freitag
                    int n = atoi(byday.c_str()), dom = date % 100;
                    bool day = byday.find(wd[weekday(d)]) != std::string::npos;
                    hit = day && (n > 0 ? (dom - 1) / 7 + 1 == n : IcsDate(d + 7) / 100 != date / 100);
                } else hit = date % 100 == r.date % 100;
            } else if (freq == "YEARLY") hit = dy % interval == 0 && date % 10000 == r.date % 10000;
            if (!hit) continue;
            if (count && ++made > count) break;
            if (!skipped(date)) emit(r, date);
        }
    }
    return out;
}

// Die Objekte des Feldes "data":[{...},{...}] einer Deezer-Antwort, jedes als eigener Text
inline std::vector<std::string> JsonObjects(const std::string& json) {
    std::vector<std::string> out;
    size_t a = json.find("\"data\":[");
    if (a == std::string::npos) return out;
    int depth = 0;
    bool str = false;
    size_t start = 0;
    for (size_t i = a + 8; i < json.size(); i++) {
        char c = json[i];
        if (str) {
            if (c == '\\') i++;
            else if (c == '"') str = false;
        } else if (c == '"') str = true;
        else if (c == '{') { if (!depth++) start = i; }
        else if (c == '}') { if (!--depth) out.push_back(json.substr(start, i - start + 1)); }
        else if (c == ']' && !depth) break;
    }
    return out;
}
