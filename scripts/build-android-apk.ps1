param(
    [ValidateSet("debug", "release")]
    [string]$Variant = "debug"
)

$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $RepoRoot

try {
    $Variant = $Variant.ToLowerInvariant()
    $Task = ":composeApp:assembleDebug"
    if ($Variant -eq "release") {
        $Required = @(
            "GYM_ANDROID_KEYSTORE_PATH",
            "GYM_ANDROID_KEYSTORE_PASSWORD",
            "GYM_ANDROID_KEY_ALIAS",
            "GYM_ANDROID_KEY_PASSWORD"
        )
        $Missing = @($Required | Where-Object { [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($_)) })
        if ($Missing.Count -gt 0 -or -not (Test-Path -LiteralPath $env:GYM_ANDROID_KEYSTORE_PATH -PathType Leaf)) {
            $Reason = if ($Missing.Count) { "Missing: $($Missing -join ', ')" } else { "GYM_ANDROID_KEYSTORE_PATH must point to an existing file." }
            throw @"
Cannot sign the release APK. $Reason
Set all four environment variables: $($Required -join ', ').
For a new signing identity, generate a keystore outside the repository and keep it safe:
keytool -genkeypair -keystore "$HOME\gympro-release.jks" -alias gympro -keyalg RSA -keysize 3072 -validity 10000
"@
        }
        $Task = ":composeApp:assembleRelease"
    }

    Write-Host "==> 1/2 Building Android $Variant APK ($Task) ..."
    & .\gradlew.bat $Task --max-workers=1 --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle $Task failed with exit code $LASTEXITCODE"
    }

    $SourceApk = Join-Path $RepoRoot "composeApp\build\outputs\apk\$Variant\composeApp-$Variant.apk"
    if (-not (Test-Path -LiteralPath $SourceApk -PathType Leaf)) {
        throw "Expected $Variant APK not found at $SourceApk"
    }

    $InstallersDir = Join-Path $RepoRoot "build\installers"
    if (-not (Test-Path -LiteralPath $InstallersDir -PathType Container)) {
        New-Item -ItemType Directory -Path $InstallersDir -Force | Out-Null
    }

    $TargetApk = Join-Path $InstallersDir "gympro-android-v1.5.1-$Variant.apk"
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
