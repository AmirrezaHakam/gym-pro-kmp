$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $RepoRoot

try {
    Write-Host "==> 1/2 Building Android debug APK (:composeApp:assembleDebug) ..."
    & .\gradlew.bat :composeApp:assembleDebug --max-workers=1 --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle :composeApp:assembleDebug failed with exit code $LASTEXITCODE"
    }

    $SourceApk = Join-Path $RepoRoot "composeApp\build\outputs\apk\debug\composeApp-debug.apk"
    if (-not (Test-Path -LiteralPath $SourceApk -PathType Leaf)) {
        throw "Expected debug APK not found at $SourceApk"
    }

    $InstallersDir = Join-Path $RepoRoot "build\installers"
    if (-not (Test-Path -LiteralPath $InstallersDir -PathType Container)) {
        New-Item -ItemType Directory -Path $InstallersDir -Force | Out-Null
    }

    $TargetApk = Join-Path $InstallersDir "gympro-android-v1.5.0-debug.apk"
    Write-Host "==> 2/2 Copying APK to $TargetApk ..."
    Copy-Item -LiteralPath $SourceApk -Destination $TargetApk -Force

    $ApkInfo = Get-Item -LiteralPath $TargetApk
    $ApkHash = Get-FileHash -LiteralPath $TargetApk -Algorithm SHA256
    Write-Host "Done! Created $($ApkInfo.FullName) ($($ApkInfo.Length) bytes)"
    Write-Host "SHA-256: $($ApkHash.Hash)"
}
finally {
    Pop-Location
}
