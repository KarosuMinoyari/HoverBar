// cl /EHsc /std:c++17 /utf-8 tests\parse_test.cpp && parse_test.exe
#include <cstdio>
#include "../src/parse.h"

#define CHECK(x) if (!(x)) { printf("FEHLER Zeile %d: %s\n", __LINE__, #x); return 1; }

int main() {
    auto r = ParseCsv("\xEF\xBB\xBF\"Track Name\",\"Artist Name(s)\"\r\n\"Say \"\"Hi\"\", Bob\",\"A;B\"\r\n\r\nplain,x");
    CHECK(r.size() == 3);
    CHECK(r[0][0] == "Track Name");
    CHECK(r[1][0] == "Say \"Hi\", Bob" && r[1][1] == "A;B");
    CHECK(r[2][1] == "x");
    auto o = JsonObjects("{\"data\":[{\"t\":\"a}\\\"]\",\"x\":{\"y\":[1]}},{\"t\":\"b\"}],\"total\":2}");
    CHECK(o.size() == 2 && o[1] == "{\"t\":\"b\"}");
    CHECK(JsonObjects("{\"error\":{}}").empty());
    std::string l = "WARNING: x 200\naaaaaaaaaaa 340.0\r\nbbbbbbbbbbb NA\nccccccccccc 337\n";
    CHECK(PickByDuration(l, 337) == "aaaaaaaaaaa");
    CHECK(PickByDuration(l, 330) == "");
    CHECK(PickByDuration(l, 332) == "ccccccccccc");
    auto f = ParseSearch("WARNING: a|b|c|d\naaaaaaaaaaa|340.0|Kanal|Lied | Live\r\n");
    CHECK(f.size() == 1 && f[0].seconds == 340 && f[0].channel == "Kanal" && f[0].title == "Lied | Live");
    std::string ics = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:a\r\nSUMMARY:Sport\\, lang\r\n  weiter\r\nDTSTART;TZID=Europe/Berlin:20261102T180000\r\n"
        "RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=4\r\nEXDATE;TZID=Europe/Berlin:20261104T180000\r\nBEGIN:VALARM\r\nSUMMARY:x\r\nEND:VALARM\r\nEND:VEVENT\r\n"
        "BEGIN:VEVENT\r\nUID:b\r\nSUMMARY:Urlaub\r\nDTSTART;VALUE=DATE:20261224\r\nDTEND;VALUE=DATE:20261226\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n";
    auto e = ParseIcs(ics, 20260101, 20271231);
    CHECK(e.size() == 5);
    CHECK(e[0].date == 20261102 && e[0].minutes == 18 * 60 && e[0].title == "Sport, lang weiter");
    CHECK(e[1].date == 20261109 && e[2].date == 20261111);
    CHECK(e[3].date == 20261224 && e[3].minutes == -1 && e[4].date == 20261225);
    CHECK(IcsDate(IcsDays(20240229) + 1) == 20240301);
    auto c = ParseCuts(L"5000-8000;1000-2000,7000-9000;x;3-1;-5-10");
    CHECK(c.size() == 2 && c[0] == std::make_pair(1000, 2000) && c[1] == std::make_pair(5000, 9000));
    CHECK(ParseCuts(L"").empty());
    std::string orig = "abcdefghijklmnopqrstuvwxyz0123456789", cut = "abcfghijklmnopqrstuvwx456789";
    std::vector<std::pair<size_t, size_t>> gone;
    auto find = [&](const std::string& now) { return FindCuts(orig.size(), now.size(), [&](size_t i, size_t j) { return orig[i] == now[j]; }, gone); };
    CHECK(find(cut) && gone.size() == 2 && gone[0] == std::make_pair(size_t(3), size_t(5)) && gone[1] == std::make_pair(size_t(24), size_t(30)));
    CHECK(find(orig) && gone.empty());
    CHECK(find(orig.substr(10, 20)) && gone.size() == 2 && gone[0].second == 10 && gone[1].first == 30);
    CHECK(!find("abcXYZ"));
    CHECK(find("abcfghklmnopqrstuvwxyz0123456789") && gone.size() == 2 && gone[1] == std::make_pair(size_t(8), size_t(10)));  // nur 3 Blöcke zwischen zwei Schnitten
    auto inOrig = CutsInOriginal({{10, 20}, {50, 60}}, {{5, 12}, {35, 45}});  // jetzige Zeiten: Nähte bei 10 und 40
    CHECK(inOrig.size() == 2 && inOrig[0] == std::make_pair(5.0, 22.0) && inOrig[1] == std::make_pair(45.0, 65.0));
    inOrig = CutsInOriginal({{10, 20}}, {{0, 10}, {30, 40}});  // Ende bzw. Anfang genau auf der Naht
    CHECK(inOrig.size() == 2 && inOrig[0] == std::make_pair(0.0, 20.0) && inOrig[1] == std::make_pair(40.0, 50.0));
    const unsigned char hdr[4] = {0xFF, 0xFA, 0xB2, 0x40};  // MPEG1, 192 kbit/s, mit Füllbyte und Prüfsumme
    auto info = InfoFrame(hdr, 627, 258, 1000);
    CHECK(info.size() == 626 && info[1] == 0xFB && info[2] == 0xB0 && std::string(info.begin() + 36, info.begin() + 40) == "Xing");
    CHECK(info[43] == 3 && info[46] == 1 && info[47] == 2 && info[50] == ((1626 >> 8) & 255) && info[51] == (1626 & 255));
    auto m = MergeCuts<double>({{5, 8}, {1, 2}, {7, 9}, {3, 3}});
    CHECK(m.size() == 2 && m[1].first == 5 && m[1].second == 9);
    CHECK(StampLine(L"Hallo", 65.239) == L"[01:05.24]Hallo");
    CHECK(StampLine(L"[00:01.00][00:09]Hallo", 0) == L"[00:00.00]Hallo");
    CHECK(StampLine(L"[Refrain]", 1) == L"[00:01.00][Refrain]");
    std::wstring lrcText = L"[00:01.00]Eins\r\n[00:02.00][00:03.00] Zwei\r\n[Refrain]\r\nohne\r\n[00:04.00]";
    std::wstring cols = LrcColumns(lrcText, true);
    CHECK(cols == L"[00:01.00]\tEins\r\n[00:02.00][00:03.00]\t Zwei\r\n[Refrain]\r\nohne\r\n[00:04.00]\t");
    CHECK(LrcColumns(cols, false) == lrcText);
    CHECK(LrcColumns(cols, true) == cols);
    CHECK(SongFolderName(L"Creo - Crazy") == L"Creo - Crazy");
    CHECK(SongFolderName(std::wstring(59, L'a') + L" bc") == std::wstring(59, L'a'));
    CHECK(SongFolderName(L"Cover") == L"Song Cover");
    CHECK(OriginalPath(L"C:\\M\\a.b\\x.mp3") == L"C:\\M\\a.b\\x (Original).mp3");
    CHECK(InOwnFolder(L"D:\\M\\Creo - Crazy\\Creo - Crazy.mp3") && !InOwnFolder(L"D:\\M\\Creo - Crazy.mp3"));
    CHECK(InOwnFolder(L"D:\\M\\" + std::wstring(60, L'x') + L"\\" + std::wstring(90, L'x') + L".m4a"));
    CHECK(FileStamp(L"HoverMusic-Stand.1798147298123.json", L"HoverMusic-Stand", L"json") == 1798147298123LL);
    CHECK(!FileStamp(L"HoverMusic-Stand.json", L"HoverMusic-Stand", L"json") && !FileStamp(L"HoverMusic-Stand.179814729812x.json", L"HoverMusic-Stand", L"json"));
    CHECK(!FileStamp(L"HoverMusic-Stand.1798147298123.json.tmp", L"HoverMusic-Stand", L"json"));
    CHECK(LatestEdits("a\tAlt\tX\tCover/1.jpg\t1-2\r\nkaputt\nb\tB\t\t\na\tNeu\tY\t\t5-9\n") == "a\tNeu\tY\tCover/1.jpg\t5-9\nb\tB\t\t\n");
    puts("ok");
    return 0;
}
