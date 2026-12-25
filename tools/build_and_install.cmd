@echo off
rem Adds adb, builds the APK, installs it on the connected device and copies the game data.
setlocal
cd /d "%~dp0.."
set "JAVA_HOME=C:\dev\jdk17"
set "ANDROID_HOME=C:\dev\android-sdk"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%"
if not exist C:\dev\logs mkdir C:\dev\logs

if not exist "%ANDROID_HOME%\platform-tools\adb.exe" (
  echo === Installing platform-tools
  call "%ANDROID_HOME%\cmdline-tools\latest\bin\sdkmanager.bat" --sdk_root="%ANDROID_HOME%" platform-tools || goto :fail
)

echo === Building the APK. The first build is slow. Log: C:\dev\logs\android_build.log
python -I tools\build_android.py > C:\dev\logs\android_build.log 2>&1 || goto :fail

echo === Installing on the device
python -I tools\build_android.py install || goto :fail

echo === Copying game data, about 16 GB
python -I tools\push_game_data.py C:\dev\ffxiii-gamedata || goto :fail

echo.
echo DONE. Open XIII Droid on the Thor.
pause
exit /b 0

:fail
echo.
echo FAILED. Keep this window text and C:\dev\logs\android_build.log
pause
exit /b 1
