// Probelauf für die Ordner je Song: arbeitet NUR auf dem übergebenen Ordner (eine Kopie!) und dem Datenordner in HB_TEST.
//   set HB_TEST=<Ordner mit musik.txt>
//   cl /std:c++17 /utf-8 /EHsc /DUNICODE /D_UNICODE /DNOMINMAX "/DHB_TEST_DATADIR=std::wstring(_wgetenv(L\"HB_TEST\"))" tests\folders_test.cpp src\music.cpp /link <Bibliotheken wie build.bat>
//   folders_test.exe <Kopie des Song-Ordners>
#include <windows.h>
#include <cstdio>
#include <cwchar>
#include "../src/music.h"

int wmain(int argc, wchar_t** argv) {
    if (argc < 2 || !_wgetenv(L"HB_TEST")) return 2;
    CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
    Music_SetFolder(argv[1]);
    Music_SetSyncExport(true);
    Music_Init(nullptr);
    int missing = 0, own = 0;
    for (auto& s : Music_Songs()) {
        if (GetFileAttributesW(s.file.c_str()) == INVALID_FILE_ATTRIBUTES) missing++;
        if (s.file.find(L'\\', wcslen(argv[1]) + 1) != std::wstring::npos) own++;
    }
    printf("Songs %zu, im eigenen Ordner %d, fehlend %d\n", Music_Songs().size(), own, missing);
    return missing ? 1 : 0;
}
