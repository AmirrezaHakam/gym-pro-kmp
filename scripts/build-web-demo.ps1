$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $RepoRoot

function Resolve-JlinkExecutable {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME "bin\jlink.exe"
        if (Test-Path $candidate) { return $candidate }
    }
    $cmd = Get-Command jlink -ErrorAction SilentlyContinue
    if ($cmd -and (Test-Path $cmd.Source)) {
        return $cmd.Source
    }
    $javaPrograms = Get-ChildItem -Path "C:\Program Files\Java" -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending
    foreach ($dir in $javaPrograms) {
        $candidate = Join-Path $dir.FullName "bin\jlink.exe"
        if (Test-Path $candidate) { return $candidate }
    }
    throw "Unable to locate jlink.exe. Ensure a JDK (17+) is installed or set JAVA_HOME."
}

try {
    Write-Host "==> 1/4 Building :server:buildFatJar and :composeApp:wasmJsBrowserDistribution ..."
    & .\gradlew.bat :server:buildFatJar :composeApp:wasmJsBrowserDistribution --max-workers=1 --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE"
    }

    $FatJar = Join-Path $RepoRoot "server\build\libs\gympro-server-all.jar"
    $WebDist = Join-Path $RepoRoot "composeApp\build\dist\wasmJs\productionExecutable"
    if (-not (Test-Path $FatJar)) {
        throw "Expected fat JAR not found at $FatJar"
    }
    if (-not (Test-Path (Join-Path $WebDist "index.html"))) {
        throw "Expected Web distribution not found at $WebDist"
    }

    $PackageDir = Join-Path $RepoRoot "build\web-demo-package"
    $ZipPath = Join-Path $RepoRoot "build\gympro-web-demo-v1.2.0.zip"
    $RuntimeDir = Join-Path $PackageDir "runtime"

    Write-Host "==> 2/4 Assembling $PackageDir ..."
    if (Test-Path $PackageDir) {
        Remove-Item -Path $PackageDir -Recurse -Force
    }
    if (Test-Path $ZipPath) {
        Remove-Item -Path $ZipPath -Force
    }

    New-Item -ItemType Directory -Path $PackageDir -Force | Out-Null
    $TargetWebDir = Join-Path $PackageDir "web"
    New-Item -ItemType Directory -Path $TargetWebDir -Force | Out-Null

    Copy-Item -Path $FatJar -Destination (Join-Path $PackageDir "gympro-server-all.jar") -Force
    Copy-Item -Path (Join-Path $WebDist "*") -Destination $TargetWebDir -Recurse -Force
    Get-ChildItem -Path $TargetWebDir -Filter "*.map" -Recurse | Remove-Item -Force

    $JlinkExe = Resolve-JlinkExecutable
    Write-Host "==> 3/4 Building stripped portable JRE via $JlinkExe ..."
    & $JlinkExe `
        --add-modules "java.base,java.logging,java.naming,java.sql,java.management,java.instrument,jdk.crypto.ec,jdk.unsupported" `
        --strip-debug `
        --no-man-pages `
        --no-header-files `
        --compress=zip-6 `
        --output $RuntimeDir
    if ($LASTEXITCODE -ne 0) {
        throw "jlink failed with exit code $LASTEXITCODE"
    }
    if (-not (Test-Path (Join-Path $RuntimeDir "bin\java.exe"))) {
        throw "Expected jlink runtime java.exe not found in $RuntimeDir"
    }

    $StartBatContent = @'
@echo off
setlocal
pushd "%~dp0"

set "JAVA_CMD="
if exist "%~dp0runtime\bin\java.exe" (
    set "JAVA_CMD=%~dp0runtime\bin\java.exe"
) else (
    java -version >nul 2>&1
    if errorlevel 1 (
        echo [ERROR] Bundled runtime was not found and Java 17+ is not in PATH.
        echo Please install Java 17+ JRE/JDK and try again.
        pause
        exit /b 1
    )
    set "JAVA_CMD=java"
)

if not exist "demo-data\backups" mkdir "demo-data\backups"
if not exist "demo-data\logs" mkdir "demo-data\logs"

set "GYM_HOST=127.0.0.1"
set "GYM_WEB_DIR=web"
set "GYM_DEMO_SEED=true"
set "GYM_PORT=8080"
set "GYM_DB_URL=jdbc:sqlite:./demo-data/gym-demo.db"
set "GYM_BACKUP_DIR=./demo-data/backups"
set "GYM_LOG_DIR=./demo-data/logs"

echo.
echo ============================================================
echo   GymPro Admin Web Demo (v1.2.0)
echo   URL : http://127.0.0.1:%GYM_PORT%
echo   Stop: Press Ctrl+C in this window
echo ============================================================
echo.

start "" /b powershell -NoProfile -Command "$url='http://127.0.0.1:8080/health'; for($i=0; $i -lt 60; $i++){ try { $r = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 2; if($r.StatusCode -eq 200){ Start-Process 'http://127.0.0.1:8080'; break } } catch {}; Start-Sleep -Milliseconds 500 }"

"%JAVA_CMD%" -jar "%~dp0gympro-server-all.jar"
popd
'@
    Set-Content -Path (Join-Path $PackageDir "start-web-demo.bat") -Value $StartBatContent -Encoding ASCII

    # Use pure-ASCII \uXXXX escapes so Windows PowerShell 5.1 never produces UTF-8/CP1252 mojibake
    $DemoCredentialsTemplate = @'
GymPro Admin \u2014 Web Demo Credentials & Guided Tour (v1.2.0)
===========================================================

Launch:
1. Double-click start-web-demo.bat (no pre-installed Java required; uses bundled runtime).
2. Wait a few seconds for http://127.0.0.1:8080 to open automatically in your browser.
3. Press Ctrl+C in the terminal window to stop the demo server.

Staff Accounts (seeded automatically on first boot):
- OWNER (Full access, Audit verify, Backups, Staff management):
  Username : owner
  Password : Owner@1234

- MANAGER (Dashboard, Shifts, Plans, Inventory, Void):
  Username : manager
  Password : Manager@1234
  Quick-Switch PIN : 2222

- RECEPTIONIST (Check-in/out, Buffet POS, Active shift expenses):
  Username : reception
  Password : Recep@1234
  Quick-Switch PIN : 1234

Pre-Seeded Demo State:
- Open Shift: "\u0634\u06CC\u0641\u062A \u0639\u0635\u0631" (Opening float 1,000,000 Toman, expected cash 980,000 Toman)
- 7 Persian Members (2 checked in using lockers M-01 & M-02, 1 frozen, 2 expiring soon, 1 expired)
- 1 Low-Stock Alert ("\u067E\u0631\u0648\u062A\u0626\u06CC\u0646 \u0628\u0627\u0631 \u0634\u06A9\u0644\u0627\u062A\u06CC", stock 3 / min alert 5)
- 1 Split POS Sale (130,000 Cash + 200,000 POS Card) & 1 Cash Expense (150,000 Toman)

5-Step Guided Tour:
1. Dashboard Live Sync:
   Log in as `owner`, inspect the Owner Live Dashboard (active check-ins = 2,
   expiring alerts = 2, low-stock alert = 1, expected drawer = 980,000 Toman).
   Keep this tab open and open a second tab/window logged in as `reception`.

2. Reception Check-In:
   In Receptionist Check-In, search for a member (e.g. `\u0645\u0647\u0631\u062F\u0627\u062F \u06A9\u0627\u0638\u0645\u06CC`), assign an available
   locker (M-03..M-06), and check them in \u2014 watch the Owner Dashboard update via WebSocket.

3. Supplement POS + Atomic Void:
   In Buffet POS, sell a drink or protein shake (e.g. cash or wallet deduct for `\u0645\u0647\u0631\u062F\u0627\u062F \u06A9\u0627\u0638\u0645\u06CC`),
   then switch to Manager/Owner or Invoices to void it and confirm stock & cash ledger reverse.

4. Shift Close & Reconciliation:
   Go to Shift Reconciliation, inspect the Cash Ledger breakdown (opening float, cash in,
   cash expense out), enter actual counted cash, and close the shift.

5. Tamper-Evident Audit Chain Verify:
   Open Audit Logs as `owner` and click "\u0628\u0631\u0631\u0633\u06CC \u0627\u0635\u0627\u0644\u062A \u0632\u0646\u062C\u06CC\u0631\u0647 SHA-256" (Verify Chain) to confirm
   every seeded and interactive transaction passes SHA-256 hash-chain verification (`valid = true`).
'@
    $DemoCredentialsContent = [regex]::Unescape($DemoCredentialsTemplate)
    [System.IO.File]::WriteAllText(
        (Join-Path $PackageDir "DEMO-CREDENTIALS.txt"),
        $DemoCredentialsContent,
        [System.Text.UTF8Encoding]::new($true)
    )

    Write-Host "==> 4/4 Compressing $PackageDir contents into $ZipPath ..."
    Compress-Archive -Path (Join-Path $PackageDir "*") -DestinationPath $ZipPath -Force

    $zipInfo = Get-Item $ZipPath
    Write-Host "Done! Created $($zipInfo.FullName) ($($zipInfo.Length) bytes)"
}
finally {
    Pop-Location
}
