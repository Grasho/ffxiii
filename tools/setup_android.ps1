# Installs the Android SDK and NDK into C:\dev\android-sdk. Safe to run again.
# Run it yourself in a PowerShell window: you must read and accept Google's licences.
# Usage:  powershell -ExecutionPolicy Bypass -File .\tools\setup_android.ps1

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'   # the progress bar makes 5.1 downloads very slow

$url = 'https://dl.google.com/android/repository/commandlinetools-win-15859902_latest.zip'
$dlDir = 'C:\dev\dl'
$sdk = 'C:\dev\android-sdk'
$jdk = 'C:\dev\jdk17'
$zip = Join-Path $dlDir (Split-Path $url -Leaf)
$latest = Join-Path $sdk 'cmdline-tools\latest'
$sdkmanager = Join-Path $latest 'bin\sdkmanager.bat'
$packages = @(
    'platform-tools',
    'platforms;android-35',
    'build-tools;35.0.0',
    'ndk;28.2.13676358',
    'cmake;3.22.1'
)

if ([Console]::IsInputRedirected) {
    throw 'Input is redirected. Run this script by hand so you can read and answer the licence prompts.'
}

$release = Join-Path $jdk 'release'
if (-not ((Test-Path -LiteralPath (Join-Path $jdk 'bin\java.exe')) -and (Test-Path -LiteralPath $release))) {
    throw "JDK 17 not found at '$jdk' (expected bin\java.exe and a release file)."
}
if (-not (Select-String -LiteralPath $release -Pattern '^JAVA_VERSION="17[."]' -Quiet)) {
    throw "The JDK at '$jdk' is not version 17."
}
$env:JAVA_HOME = $jdk

New-Item -ItemType Directory -Force -Path $dlDir, $sdk | Out-Null

if (-not (Test-Path -LiteralPath $sdkmanager)) {
    if (Test-Path -LiteralPath $latest) {
        throw "'$latest' exists but has no bin\sdkmanager.bat. Delete that folder and run this script again."
    }

    if (-not (Test-Path -LiteralPath $zip)) {
        # Download under a temporary name so an interrupted file is never treated as complete.
        $part = "$zip.part"
        Write-Host "Downloading $url"
        [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
        try {
            Invoke-WebRequest -Uri $url -OutFile $part -UseBasicParsing
        } catch {
            throw "Download failed: $($_.Exception.Message)  Check your connection and run this script again."
        }
        Move-Item -LiteralPath $part -Destination $zip -Force
    }

    $tmp = Join-Path $sdk ('cmdline-tools.tmp.' + [Guid]::NewGuid().ToString('N'))
    Write-Host "Extracting to $latest"
    try {
        Expand-Archive -LiteralPath $zip -DestinationPath $tmp
    } catch {
        throw "Could not extract '$zip': $($_.Exception.Message)  Delete that file and run this script again."
    }
    $inner = Join-Path $tmp 'cmdline-tools'
    if (-not (Test-Path -LiteralPath (Join-Path $inner 'bin\sdkmanager.bat'))) {
        throw "'$zip' does not contain cmdline-tools\bin\sdkmanager.bat. Delete it and run this script again."
    }
    New-Item -ItemType Directory -Force -Path (Split-Path $latest -Parent) | Out-Null
    Move-Item -LiteralPath $inner -Destination $latest
    Remove-Item -LiteralPath $tmp -Recurse -Force
}

# No input is supplied on purpose: you read each licence and answer it yourself.
Write-Host ''
Write-Host 'Google will now show its SDK licences. Read them and answer each prompt.'
& $sdkmanager "--sdk_root=$sdk" --licenses
if ($LASTEXITCODE -ne 0) {
    throw "sdkmanager --licenses failed with exit code $LASTEXITCODE."
}

# The embedded quotes keep cmd.exe from splitting package names at ';'.
$quoted = @($packages | ForEach-Object { '"' + $_ + '"' })
Write-Host "Installing: $($packages -join ', ')"
& $sdkmanager "--sdk_root=$sdk" $quoted
if ($LASTEXITCODE -ne 0) {
    throw "Package installation failed with exit code $LASTEXITCODE. Run this script again."
}

$missing = @($packages | Where-Object {
    -not (Test-Path -LiteralPath (Join-Path $sdk (($_ -replace ';', '\') + '\source.properties')))
})
if ($missing.Count -gt 0) {
    throw "Not installed: $($missing -join ', '). If you declined a licence these cannot be installed; otherwise run this script again."
}

Write-Host ''
Write-Host "Android SDK and NDK are ready in $sdk."
Write-Host 'Next step: tell your Claude Code session that setup_android.ps1 finished, so the Android app can be build-checked.'
