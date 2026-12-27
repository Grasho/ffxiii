@echo off
rem Recompiles your default.xex into generated\ (ignored by git).
rem Usage:  tools\codegen.cmd [game-data-folder]
rem The folder is what tools\discs.py extracted. Default: XIII_GAME, else C:\dev\ffxiii-gamedata.
setlocal
set "XIII_ROOT=%~dp0.."
if not defined REXGLUE_PREFIX set "REXGLUE_PREFIX=C:\dev\rexglue"
if not "%~1"=="" set "XIII_GAME=%~f1"
if not defined XIII_GAME set "XIII_GAME=C:\dev\ffxiii-gamedata"
if not exist "%REXGLUE_PREFIX%\bin\rexglue.exe" goto :no_sdk

if exist "%XIII_ROOT%\game\default.xex" goto :have_game
if not exist "%XIII_GAME%\default.xex" goto :no_game
mklink /J "%XIII_ROOT%\game" "%XIII_GAME%" >nul || exit /b 1
:have_game

rem Refuse anything but the supported release.
python -I "%~dp0check_xex.py" "%XIII_ROOT%\game\default.xex" || exit /b 1

pushd "%XIII_ROOT%"
rem Forced: without it, a changed translator is not noticed and nothing is regenerated.
"%REXGLUE_PREFIX%\bin\rexglue.exe" codegen --force ffxiii_manifest.toml
set "XIII_RC=%errorlevel%"
popd
exit /b %XIII_RC%

:no_sdk
echo "%REXGLUE_PREFIX%\bin\rexglue.exe" not found. Run tools\setup_sdk.cmd first. 1>&2
exit /b 1
:no_game
echo No default.xex in "%XIII_GAME%". Extract your discs with tools\discs.py first. 1>&2
exit /b 1
