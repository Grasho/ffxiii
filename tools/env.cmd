@echo off
rem Puts MSVC, LLVM, CMake, Ninja and JDK 17 on the path of the calling cmd session.
rem Usage:  call tools\env.cmd
rem Override the defaults by setting XIII_LLVM or XIII_JDK first.
if not defined XIII_LLVM set "XIII_LLVM=C:\dev\llvm"
if not defined XIII_JDK set "XIII_JDK=C:\dev\jdk17"

if /i "%VSCMD_ARG_TGT_ARCH%"=="x64" goto :have_msvc
set "XIII_VSDIR=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer"
if not exist "%XIII_VSDIR%\vswhere.exe" goto :no_vs
rem vcvars64 also calls vswhere by bare name.
set "PATH=%PATH%;%XIII_VSDIR%"
set "XIII_VS="
for /f "usebackq delims=" %%i in (`vswhere.exe -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do set "XIII_VS=%%i"
if not defined XIII_VS goto :no_vs
call "%XIII_VS%\VC\Auxiliary\Build\vcvars64.bat" >nul
if errorlevel 1 goto :no_vs
:have_msvc

if not exist "%XIII_LLVM%\bin\clang.exe" goto :no_llvm
rem LLVM goes in front of the Visual Studio copy; CMake and Ninja come from vcvars64.
set "PATH=%XIII_LLVM%\bin;%VSINSTALLDIR%Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin;%VSINSTALLDIR%Common7\IDE\CommonExtensions\Microsoft\CMake\Ninja;%PATH%"
if not exist "%XIII_JDK%\bin\java.exe" goto :done
set "JAVA_HOME=%XIII_JDK%"
set "PATH=%XIII_JDK%\bin;%PATH%"
:done
where cmake >nul 2>&1 || goto :no_cmake
where ninja >nul 2>&1 || goto :no_cmake
exit /b 0

:no_vs
echo Visual Studio Build Tools with the C++ workload were not found. 1>&2
exit /b 1
:no_llvm
echo clang.exe not found under "%XIII_LLVM%\bin". Set XIII_LLVM. 1>&2
exit /b 1
:no_cmake
echo cmake or ninja not found. Install the Visual Studio CMake component. 1>&2
exit /b 1
