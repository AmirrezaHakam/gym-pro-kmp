param(
    [ValidateSet("msi", "app-image")]
    [string]$Type = "msi",
    [switch]$SkipGradleBuild
)

$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $RepoRoot

function Resolve-JpackageExecutable {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            return $candidate
        }
    }
    $cmd = Get-Command jpackage.exe -ErrorAction SilentlyContinue
    if ($cmd -and (Test-Path -LiteralPath $cmd.Source -PathType Leaf)) {
        return $cmd.Source
    }
    $jdk23Candidate = "C:\Program Files\Java\jdk-23\bin\jpackage.exe"
    if (Test-Path -LiteralPath $jdk23Candidate -PathType Leaf) {
        return $jdk23Candidate
    }
    $javaPrograms = Get-ChildItem -Path "C:\Program Files\Java" -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending
    foreach ($dir in $javaPrograms) {
        $candidate = Join-Path $dir.FullName "bin\jpackage.exe"
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            return $candidate
        }
    }
    throw "Unable to locate jpackage.exe. Ensure JDK 17+ is installed or set JAVA_HOME."
}

function Resolve-WixToolset {
    $hasCandle = [bool](Get-Command candle.exe -ErrorAction SilentlyContinue)
    $hasLight = [bool](Get-Command light.exe -ErrorAction SilentlyContinue)
    $hasWix = [bool](Get-Command wix.exe -ErrorAction SilentlyContinue)
    if (($hasCandle -and $hasLight) -or $hasWix) {
        return
    }

    $localWixDir = Join-Path $RepoRoot "build\wix311"
    $localCandle = Join-Path $localWixDir "candle.exe"
    $localLight = Join-Path $localWixDir "light.exe"
    if ((Test-Path -LiteralPath $localCandle -PathType Leaf) -and (Test-Path -LiteralPath $localLight -PathType Leaf)) {
        $env:PATH = "$localWixDir;$env:PATH"
        return
    }

    throw (
        "WiX Toolset (candle.exe / light.exe or wix.exe) is required to build a Windows .msi installer. " +
        "Install WiX Toolset 3.11+ (e.g. 'winget install WiXToolset.WiXToolset' or place WiX binaries under build\wix311), " +
        "or run with '-Type app-image' to produce a portable app-image instead."
    )
}

function Assert-StagingClean {
    param(
        [Parameter(Mandatory = $true)][string]$StagingRoot,
        [Parameter(Mandatory = $true)][string]$WebRoot
    )
    $mapFiles = @(Get-ChildItem -LiteralPath $WebRoot -Recurse -File -Force | Where-Object { $_.Extension -eq ".map" })
    if ($mapFiles.Count -gt 0) {
        throw "Staging Web directory still contains $($mapFiles.Count) *.map file(s)."
    }
    $forbidden = @(Get-ChildItem -LiteralPath $StagingRoot -Recurse -File -Force | Where-Object {
        $_.Name -eq ".env" -or
        $_.Name -match "^.*\.db(-wal|-shm)?$" -or
        $_.Name -match "^.*\.db\.enc$" -or
        $_.Extension -in @(".jks", ".keystore")
    })
    if ($forbidden.Count -gt 0) {
        throw "Staging directory contains forbidden state or secret file(s): $((($forbidden | ForEach-Object { $_.FullName }) -join ', '))"
    }
}

try {
    $JpackageExe = Resolve-JpackageExecutable
    if ($Type -eq "msi") {
        Resolve-WixToolset
    }

    $FatJar = Join-Path $RepoRoot "server\build\libs\gympro-server-all.jar"
    $WebDist = Join-Path $RepoRoot "composeApp\build\dist\wasmJs\productionExecutable"

    if (-not $SkipGradleBuild) {
        Write-Host "==> 1/4 Building server fat JAR and production Web bundle ..."
        & .\gradlew.bat :composeApp:wasmJsBrowserDistribution :server:buildFatJar --max-workers=1 --console=plain
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle build failed with exit code $LASTEXITCODE"
        }
    } else {
        Write-Host "==> 1/4 Skipping Gradle build (-SkipGradleBuild) ..."
    }

    if (-not (Test-Path -LiteralPath $FatJar -PathType Leaf)) {
        throw "Expected server fat JAR not found at $FatJar"
    }
    if (-not (Test-Path -LiteralPath (Join-Path $WebDist "index.html") -PathType Leaf)) {
        throw "Expected production Web bundle not found at $WebDist"
    }

    $StagingDir = Join-Path $RepoRoot "build\windows-installer-input"
    $InstallersDir = Join-Path $RepoRoot "build\installers"
    $StagingWebDir = Join-Path $StagingDir "web"

    Write-Host "==> 2/4 Staging installer payload in $StagingDir ..."
    if (Test-Path -LiteralPath $StagingDir) {
        Remove-Item -LiteralPath $StagingDir -Recurse -Force
    }
    New-Item -ItemType Directory -Path $StagingDir -Force | Out-Null
    New-Item -ItemType Directory -Path $StagingWebDir -Force | Out-Null
    if (-not (Test-Path -LiteralPath $InstallersDir -PathType Container)) {
        New-Item -ItemType Directory -Path $InstallersDir -Force | Out-Null
    }

    Copy-Item -LiteralPath $FatJar -Destination (Join-Path $StagingDir "gympro-server-all.jar") -Force
    Copy-Item -Path (Join-Path $WebDist "*") -Destination $StagingWebDir -Recurse -Force
    Get-ChildItem -LiteralPath $StagingWebDir -Filter "*.map" -Recurse -File | Remove-Item -Force

    $LauncherDir = Join-Path $PSScriptRoot "web-demo"
    foreach ($name in @("restore-backup.bat", "restore-backup.ps1")) {
        Copy-Item -LiteralPath (Join-Path $LauncherDir $name) -Destination (Join-Path $StagingDir $name) -Force
    }
    [IO.File]::WriteAllText(
        (Join-Path $StagingDir "README-fa.txt"),
        [IO.File]::ReadAllText((Join-Path $LauncherDir "README-fa.txt")),
        [Text.UTF8Encoding]::new($true)
    )

    # Default runtime data (.env, SQLite DB, backups, logs, media) to %LOCALAPPDATA%\GymPro (user-writable outside Program Files)
    $LauncherPs1 = @'
$ErrorActionPreference = "Stop"

$AppDir = $PSScriptRoot
$DataRoot = Join-Path $env:LOCALAPPDATA "GymPro"
$DataDir = Join-Path $DataRoot "data"
$BackupDir = Join-Path $DataRoot "backups"
$LogDir = Join-Path $DataRoot "logs"
$MediaDir = Join-Path $DataRoot "media"

foreach ($dir in @($DataRoot, $DataDir, $BackupDir, $LogDir, $MediaDir)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
    }
}

$EnvFile = Join-Path $DataRoot ".env"
if (-not (Test-Path -LiteralPath $EnvFile -PathType Leaf)) {
    @(
        "GYM_ENV=development"
        "GYM_DB_URL=jdbc:sqlite:$($DataDir.Replace('\', '/'))/gym-pro.db"
        "GYM_BACKUP_DIR=$($BackupDir.Replace('\', '/'))"
        "GYM_LOG_DIR=$($LogDir.Replace('\', '/'))"
        "GYM_MEDIA_DIR=$($MediaDir.Replace('\', '/'))"
        "GYM_WEB_DIR=$($AppDir.Replace('\', '/'))/web"
    ) | Set-Content -LiteralPath $EnvFile -Encoding UTF8
}

$env:GYM_DB_URL = "jdbc:sqlite:$($DataDir.Replace('\', '/'))/gym-pro.db"
$env:GYM_BACKUP_DIR = $BackupDir
$env:GYM_LOG_DIR = $LogDir
$env:GYM_MEDIA_DIR = $MediaDir
$env:GYM_WEB_DIR = Join-Path $AppDir "web"

$JavaExe = Join-Path (Split-Path -Parent $AppDir) "runtime\bin\java.exe"
if (-not (Test-Path -LiteralPath $JavaExe -PathType Leaf)) {
    $JavaExe = "java"
}

& $JavaExe "-DGYM_LOG_DIR=$LogDir" -jar (Join-Path $AppDir "gympro-server-all.jar")
'@
    [IO.File]::WriteAllText((Join-Path $StagingDir "launch-gympro.ps1"), $LauncherPs1, [Text.UTF8Encoding]::new($false))

    $LauncherBat = @'
@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0launch-gympro.ps1"
'@
    [IO.File]::WriteAllText((Join-Path $StagingDir "start-gympro.bat"), $LauncherBat, [Text.UTF8Encoding]::new($false))

    Assert-StagingClean -StagingRoot $StagingDir -WebRoot $StagingWebDir

    $MsiOut = Join-Path $InstallersDir "GymPro-1.5.1.msi"
    $AppImageOut = Join-Path $InstallersDir "GymPro"
    if ($Type -eq "msi" -and (Test-Path -LiteralPath $MsiOut)) {
        Remove-Item -LiteralPath $MsiOut -Force
    }
    if ($Type -eq "app-image" -and (Test-Path -LiteralPath $AppImageOut)) {
        Remove-Item -LiteralPath $AppImageOut -Recurse -Force
    }

    Write-Host "==> 3/4 Running jpackage ($Type) via $JpackageExe ..."
    $jpackageArgs = @(
        "--type", $Type,
        "--name", "GymPro",
        "--app-version", "1.5.1",
        "--vendor", "GymPro",
        "--description", "GymPro Gym Management System",
        "--input", $StagingDir,
        "--dest", $InstallersDir,
        "--main-jar", "gympro-server-all.jar",
        "--main-class", "com.gympro.server.ApplicationKt",
        "--java-options", "-DGYM_LOG_DIR=%LOCALAPPDATA%\GymPro\logs",
        "--win-console"
    )
    if ($Type -eq "msi") {
        $jpackageArgs += @(
            "--win-menu",
            "--win-menu-group", "GymPro",
            "--win-shortcut",
            "--win-dir-chooser",
            "--win-per-user-install"
        )
    }

    & $JpackageExe @jpackageArgs
    if ($LASTEXITCODE -ne 0) {
        throw "jpackage failed with exit code $LASTEXITCODE"
    }

    Write-Host "==> 4/4 Verifying output artifact ..."
    if ($Type -eq "msi") {
        if (-not (Test-Path -LiteralPath $MsiOut -PathType Leaf)) {
            throw "Expected MSI installer not found at $MsiOut"
        }
        $msiInfo = Get-Item -LiteralPath $MsiOut
        $msiHash = Get-FileHash -LiteralPath $MsiOut -Algorithm SHA256
        Write-Host "Done! Created $($msiInfo.FullName) ($($msiInfo.Length) bytes)"
        Write-Host "SHA-256: $($msiHash.Hash)"
    } else {
        $exePath = Join-Path $AppImageOut "GymPro.exe"
        if (-not (Test-Path -LiteralPath $exePath -PathType Leaf)) {
            throw "Expected app-image executable not found at $exePath"
        }
        $exeInfo = Get-Item -LiteralPath $exePath
        $exeHash = Get-FileHash -LiteralPath $exePath -Algorithm SHA256
        Write-Host "Done! Created app-image at $AppImageOut (launcher: $($exeInfo.FullName), $($exeInfo.Length) bytes)"
        Write-Host "Launcher SHA-256: $($exeHash.Hash)"
    }
}
finally {
    Pop-Location
}
