@echo off
rem Fetches ReXGlue 0.10.1, applies patches\rexglue-sdk, builds and installs it.
rem Usage:  tools\setup_sdk.cmd
rem Source:  REXGLUE_SDK_SOURCE (default C:\dev\rexglue-sdk)
rem Install: REXGLUE_PREFIX     (default C:\dev\rexglue)
setlocal
if not defined REXGLUE_SDK_SOURCE set "REXGLUE_SDK_SOURCE=C:\dev\rexglue-sdk"
if not defined REXGLUE_PREFIX set "REXGLUE_PREFIX=C:\dev\rexglue"
set "XIII_BASE=546a082a4356173635f6c40510a41ff53e518b5a"
set "XIII_PATCHES=%~dp0..\patches\rexglue-sdk"
call "%~dp0env.cmd" || exit /b 1

if exist "%REXGLUE_SDK_SOURCE%\.git" goto :have_source
git clone -c core.autocrlf=false -c core.longpaths=true https://github.com/rexglue/rexglue-sdk "%REXGLUE_SDK_SOURCE%" || exit /b 1
git -C "%REXGLUE_SDK_SOURCE%" checkout -q %XIII_BASE% || exit /b 1
git -C "%REXGLUE_SDK_SOURCE%" submodule update --init || exit /b 1
:have_source

rem libmspack reaches its sources through symlinks, which Git for Windows leaves as
rem stub files without Developer Mode. Put the real files in their place.
copy /y "%REXGLUE_SDK_SOURCE%\thirdparty\libmspack\libmspack\mspack\*" "%REXGLUE_SDK_SOURCE%\thirdparty\libmspack\cabextract\mspack\" >nul || exit /b 1

rem The marker records that the series was applied, so a second run only rebuilds.
if exist "%REXGLUE_SDK_SOURCE%\.git\xiii-patched" goto :patched
set "XIII_HEAD="
for /f %%i in ('git -C "%REXGLUE_SDK_SOURCE%" rev-parse HEAD') do set "XIII_HEAD=%%i"
if not "%XIII_HEAD%"=="%XIII_BASE%" goto :wrong_head
set "XIII_LIST=%TEMP%\xiii-patches-%RANDOM%.mbox"
copy /b "%XIII_PATCHES%\*.patch" "%XIII_LIST%" >nul || exit /b 1
git -C "%REXGLUE_SDK_SOURCE%" -c user.name=xiii-droid -c user.email=build@localhost am -q "%XIII_LIST%" || goto :am_failed
del "%XIII_LIST%"
echo patched> "%REXGLUE_SDK_SOURCE%\.git\xiii-patched"
:patched

pushd "%REXGLUE_SDK_SOURCE%"
cmake --preset win-amd64 "-DCMAKE_INSTALL_PREFIX=%REXGLUE_PREFIX:\=/%" -DCMAKE_EXE_LINKER_FLAGS=-fuse-ld=lld -DCMAKE_SHARED_LINKER_FLAGS=-fuse-ld=lld -DCMAKE_MODULE_LINKER_FLAGS=-fuse-ld=lld -DCMAKE_RC_COMPILER=llvm-rc -DREXGLUE_USE_VULKAN=ON -DREXGLUE_ENABLE_TRACY=OFF || goto :failed
cmake --build out\build\win-amd64 --config Release || goto :failed
cmake --install out\build\win-amd64 --config Release || goto :failed
popd
"%REXGLUE_PREFIX%\bin\rexglue.exe" --version
exit /b %errorlevel%

:wrong_head
echo "%REXGLUE_SDK_SOURCE%" is at %XIII_HEAD%, expected %XIII_BASE% with no patches. 1>&2
exit /b 1
:am_failed
git -C "%REXGLUE_SDK_SOURCE%" am --abort
del "%XIII_LIST%"
echo Applying the patches failed. 1>&2
exit /b 1
:failed
popd
exit /b 1
