@echo off
rem Tests fuer HoverBar (C++): Parser und Equalizer. Ausgabe "ok" je Test.
setlocal
cd /d "%~dp0.."
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
for /f "usebackq tokens=*" %%i in (`call "%VSWHERE%" -latest -products * -property installationPath`) do set "VSDIR=%%i"
call "%VSDIR%\VC\Auxiliary\Build\vcvars64.bat" >nul 2>nul
if not exist build\tests mkdir build\tests
cl /nologo /EHsc /std:c++17 /utf-8 /Fo:build\tests\ /Fe:build\tests\parse_test.exe tests\parse_test.cpp >nul || exit /b 1
build\tests\parse_test.exe || exit /b 1
cl /nologo /EHsc /std:c++17 /utf-8 /Fo:build\tests\ /Fe:build\tests\eq_test.exe tests\eq_test.cpp >nul || exit /b 1
build\tests\eq_test.exe || exit /b 1
