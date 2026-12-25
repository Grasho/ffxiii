# Puts LLVM, CMake, Ninja, JDK 17 and MSVC on the path for this PowerShell session.
# Usage:  . .\tools\env.ps1

$llvmBin = 'C:\dev\llvm\bin'
$jdkHome = 'C:\dev\jdk17'

$vswhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
if (-not (Test-Path -LiteralPath $vswhere)) {
    throw "vswhere.exe not found at '$vswhere'. Install the Visual Studio Build Tools with the C++ workload."
}
$vsPath = & $vswhere -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (-not $vsPath) {
    throw 'No Visual Studio installation with the x64 C++ tools was found.'
}

# Import vcvars64 once; repeating it keeps lengthening PATH until cmd.exe fails.
if (-not ($env:VSCMD_VER -and $env:VSCMD_ARG_TGT_ARCH -eq 'x64')) {
    $vcvars = Join-Path $vsPath 'VC\Auxiliary\Build\vcvars64.bat'
    if (-not (Test-Path -LiteralPath $vcvars)) {
        throw "vcvars64.bat not found at '$vcvars'."
    }
    # vcvars64 calls vswhere.exe by bare name.
    $env:Path = (Split-Path $vswhere -Parent) + ';' + $env:Path
    $lines = & $env:ComSpec /s /c "`"$vcvars`" >nul && set"
    if ($LASTEXITCODE -ne 0) {
        throw "vcvars64.bat failed with exit code $LASTEXITCODE."
    }
    foreach ($line in $lines) {
        $eq = $line.IndexOf('=')
        if ($eq -gt 0) {
            Set-Item -LiteralPath ('Env:' + $line.Substring(0, $eq)) -Value $line.Substring($eq + 1)
        }
    }
}

$vsCMake = Join-Path $vsPath 'Common7\IDE\CommonExtensions\Microsoft\CMake'
$tools = @(
    @{ Dir = $llvmBin; Exe = 'clang.exe' },
    @{ Dir = (Join-Path $vsCMake 'CMake\bin'); Exe = 'cmake.exe' },
    @{ Dir = (Join-Path $vsCMake 'Ninja'); Exe = 'ninja.exe' },
    @{ Dir = (Join-Path $jdkHome 'bin'); Exe = 'java.exe' }
)
foreach ($tool in $tools) {
    $exe = Join-Path $tool.Dir $tool.Exe
    if (-not (Test-Path -LiteralPath $exe)) {
        throw "$($tool.Exe) not found at '$exe'."
    }
}

$front = @($tools | ForEach-Object { $_.Dir })
$rest = @($env:Path -split ';' | Where-Object { $_ -and ($front -notcontains $_) })
$env:Path = ($front + $rest) -join ';'
$env:JAVA_HOME = $jdkHome
if (Test-Path -LiteralPath 'C:\dev\android-sdk') {
    $env:ANDROID_HOME = 'C:\dev\android-sdk'
}
