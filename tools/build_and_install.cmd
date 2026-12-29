@echo off
rem Builds the APK, installs it on the connected device and copies the game data.
rem Usage:  tools\build_and_install.cmd [game-data-folder]
rem The folder is what tools\discs.py extracted. Default: C:\dev\ffxiii-gamedata.
setlocal
set "XIII_DATA=%~f1"
if "%~1"=="" set "XIII_DATA=C:\dev\ffxiii-gamedata"
cd /d "%~dp0.."
if not defined XIII_JDK set "XIII_JDK=C:\dev\jdk17"
if not defined ANDROID_HOME set "ANDROID_HOME=C:\dev\android-sdk"
set "JAVA_HOME=%XIII_JDK%"
set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"
set "XIII_LOG=%CD%\out\android_build.log"
if not exist out mkdir out

if not exist "%XIII_DATA%\default.xex" (
  echo No default.xex in "%XIII_DATA%". Unpack your discs with tools\discs.py first.
  goto :fail
)
if not exist "%ADB%" (
  echo "%ADB%" not found. Run tools\setup_android.ps1 first.
  goto :fail
)
rem Before the long build, so that a missing device is noticed now.
"%ADB%" get-state >nul || goto :fail

echo === Building the app. The first build is slow. Log: %XIII_LOG%
python -I tools\build_android.py sdk native apk > "%XIII_LOG%" 2>&1 || goto :fail

echo === Installing on the device
python -I tools\build_android.py install || goto :fail

rem The app creates its own folders when it opens; the copy goes into them.
"%ADB%" shell am start -W -n io.github.xiiidroid/.LauncherActivity || goto :fail
"%ADB%" shell am force-stop io.github.xiiidroid || goto :fail

echo === Copying the game data, about 16 GB
python -I tools\push_game_data.py "%XIII_DATA%" || goto :fail

echo.
echo DONE. Open XIII Droid on the device.
pause
exit /b 0

:fail
echo.
echo FAILED. See the message above; the build log is %XIII_LOG%
pause
exit /b 1
