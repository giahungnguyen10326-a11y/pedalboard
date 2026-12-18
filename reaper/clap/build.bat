@echo off
rem Builds Pedalboard.clap (and the test host) with MSVC. Run from any folder.
setlocal
set HERE=%~dp0
set VCVARS=C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools\VC\Auxiliary\Build\vcvars64.bat
if not exist "%VCVARS%" set VCVARS=C:\Program Files\Microsoft Visual Studio\2022\Community\VC\Auxiliary\Build\vcvars64.bat
call "%VCVARS%" >nul || exit /b 1
node "%HERE%gen.js" || exit /b 1
if not exist "%HERE%build" mkdir "%HERE%build"
pushd "%HERE%build"
cl /nologo /utf-8 /std:c++17 /O2 /fp:fast /EHsc /MT /LD /I"%HERE%third_party\clap\include" "%HERE%pedalboard.cpp" /Fe:Pedalboard.clap /link /NOIMPLIB /NOEXP || (popd & exit /b 1)
cl /nologo /utf-8 /std:c++17 /O2 /EHsc /MT /I"%HERE%third_party\clap\include" "%HERE%test\clap_test.cpp" /Fe:clap_test.exe || (popd & exit /b 1)
cl /nologo /utf-8 /std:c++17 /O2 /EHsc /MT /I"%HERE%third_party\clap\include" "%HERE%test\gui_test.cpp" /Fe:gui_test.exe user32.lib gdi32.lib || (popd & exit /b 1)
del /q *.obj 2>nul
popd
echo OK: %HERE%build\Pedalboard.clap
