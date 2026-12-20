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

function ConvertTo-InvariantDouble {
    param([string]$Value)
    if ([string]::IsNullOrWhiteSpace($Value)) { return 0.0 }
    return [double]::Parse($Value, [Globalization.CultureInfo]::InvariantCulture)
}

function Format-Seconds {
    param([double]$Seconds)
    return $Seconds.ToString('0.000', [Globalization.CultureInfo]::InvariantCulture)
}

function Get-JUnitSuiteReport {
    param(
        [Parameter(Mandatory = $true)][string]$Module,
        [Parameter(Mandatory = $true)][string]$ResultsDir
    )
    $fullResultsDir = Join-Path $RepoRoot $ResultsDir
    if (-not (Test-Path -LiteralPath $fullResultsDir -PathType Container)) {
        throw "JUnit results directory not found for ${Module}: $fullResultsDir"
    }
    $xmlFiles = @(Get-ChildItem -LiteralPath $fullResultsDir -Filter "TEST-*.xml" -File | Sort-Object Name)
    if ($xmlFiles.Count -eq 0) {
        throw "No JUnit XML report files found for ${Module} in $fullResultsDir"
    }

    $suites = @()
    foreach ($xmlFile in $xmlFiles) {
        $document = [xml][IO.File]::ReadAllText($xmlFile.FullName)
        $suiteNodes = @()
        if ($null -ne $document.testsuites) {
            $suiteNodes = @($document.testsuites.testsuite)
        } elseif ($null -ne $document.testsuite) {
            $suiteNodes = @($document.testsuite)
        }
        foreach ($suiteNode in $suiteNodes) {
            if ($null -eq $suiteNode) { continue }
            $cases = @()
            foreach ($caseNode in @($suiteNode.testcase)) {
                if ($null -eq $caseNode) { continue }
                $cases += [pscustomobject]@{
                    Name = [string]$caseNode.name
                    ClassName = [string]$caseNode.classname
                    TimeSeconds = ConvertTo-InvariantDouble ([string]$caseNode.time)
                }
            }
            $suites += [pscustomobject]@{
                Name = [string]$suiteNode.name
                Tests = [int]$suiteNode.tests
                Failures = [int]$suiteNode.failures
                Errors = [int]$suiteNode.errors
                Skipped = [int]$suiteNode.skipped
                TimeSeconds = ConvertTo-InvariantDouble ([string]$suiteNode.time)
                Cases = $cases
            }
        }
    }
    if ($suites.Count -eq 0) {
        throw "JUnit XML reports for ${Module} contained no test suites."
    }

    [pscustomobject]@{
        Module = $Module
        ResultsDir = $ResultsDir.Replace('\', '/')
        Suites = $suites
        Tests = [int](($suites | Measure-Object -Property Tests -Sum).Sum)
        Failures = [int](($suites | Measure-Object -Property Failures -Sum).Sum)
        Errors = [int](($suites | Measure-Object -Property Errors -Sum).Sum)
        Skipped = [int](($suites | Measure-Object -Property Skipped -Sum).Sum)
        TimeSeconds = [double](($suites | Measure-Object -Property TimeSeconds -Sum).Sum)
    }
}

function New-TestReportMarkdown {
    param(
        [Parameter(Mandatory = $true)][object[]]$Reports,
        [Parameter(Mandatory = $true)][string]$TestGradleCommand,
        [Parameter(Mandatory = $true)][string]$BuildGradleCommand
    )
    $invariant = [Globalization.CultureInfo]::InvariantCulture
    $generatedUtc = [DateTime]::UtcNow.ToString("yyyy-MM-dd HH:mm:ss 'UTC'", $invariant)
    $totalSuites = 0
    foreach ($report in $Reports) { $totalSuites += $report.Suites.Count }
    $totalTests = [int](($Reports | Measure-Object -Property Tests -Sum).Sum)
    $totalFailures = [int](($Reports | Measure-Object -Property Failures -Sum).Sum)
    $totalErrors = [int](($Reports | Measure-Object -Property Errors -Sum).Sum)
    $totalSkipped = [int](($Reports | Measure-Object -Property Skipped -Sum).Sum)
    $totalSeconds = [double](($Reports | Measure-Object -Property TimeSeconds -Sum).Sum)
    $overall = if ($totalFailures -eq 0 -and $totalErrors -eq 0) { "PASSED" } else { "FAILED" }

    $apkPath = Join-Path $RepoRoot "composeApp\build\outputs\apk\debug\composeApp-debug.apk"
    $apkEvidence = if (Test-Path -LiteralPath $apkPath -PathType Leaf) {
        "``composeApp/build/outputs/apk/debug/composeApp-debug.apk`` ($((Get-Item -LiteralPath $apkPath).Length) bytes)"
    } else {
        "Gradle exit code 0"
    }
    $webIndexPath = Join-Path $RepoRoot "composeApp\build\dist\wasmJs\productionExecutable\index.html"
    $webEvidence = if (Test-Path -LiteralPath $webIndexPath -PathType Leaf) {
        "``composeApp/build/dist/wasmJs/productionExecutable/index.html`` present"
    } else {
        "Gradle exit code 0"
    }
    $desktopClassesPath = Join-Path $RepoRoot "composeApp\build\classes\kotlin\desktop\main"
    $desktopEvidence = if (Test-Path -LiteralPath $desktopClassesPath -PathType Container) {
        "``composeApp/build/classes/kotlin/desktop/main`` present"
    } else {
        "Gradle exit code 0"
    }

    $md = New-Object 'System.Collections.Generic.List[string]'
    $md.Add("# GymPro v1.5.1 - Automated Test Report")
    $md.Add("")
    $md.Add("| Field | Value |")
    $md.Add("| --- | --- |")
    $md.Add("| Release | GymPro v1.5.1 |")
    $md.Add("| Build timestamp (UTC) | $generatedUtc |")
    $md.Add("| Test Gradle command | ``$TestGradleCommand`` |")
    $md.Add("| Build Gradle command | ``$BuildGradleCommand`` |")
    $md.Add("| Overall result | **$overall** - $totalTests tests, $totalFailures failures, $totalErrors errors, $totalSkipped skipped |")
    $md.Add("")
    $md.Add("Every count and test name below was parsed from the JUnit XML reports produced by the Gradle invocation above during this packaging run.")
    $md.Add("")
    $md.Add("## Test Summary")
    $md.Add("")
    $md.Add("| Module | Test suites | Tests | Failures | Errors | Skipped | Duration (s) |")
    $md.Add("| --- | ---: | ---: | ---: | ---: | ---: | ---: |")
    foreach ($report in $Reports) {
        $md.Add("| ``$($report.Module)`` | $($report.Suites.Count) | $($report.Tests) | $($report.Failures) | $($report.Errors) | $($report.Skipped) | $(Format-Seconds $report.TimeSeconds) |")
    }
    $md.Add("| **Total** | **$totalSuites** | **$totalTests** | **$totalFailures** | **$totalErrors** | **$totalSkipped** | **$(Format-Seconds $totalSeconds)** |")
    $md.Add("")
    foreach ($report in $Reports) {
        $md.Add("## Module ``$($report.Module)``")
        $md.Add("")
        $md.Add("- Results directory: ``$($report.ResultsDir)``")
        $md.Add("- Test suites: $($report.Suites.Count)")
        $md.Add("- Tests: $($report.Tests) | Failures: $($report.Failures) | Errors: $($report.Errors) | Skipped: $($report.Skipped)")
        $md.Add("- Execution duration: $(Format-Seconds $report.TimeSeconds) s")
        $md.Add("")
        foreach ($suite in $report.Suites) {
            $md.Add("### ``$($suite.Name)``")
            $md.Add("")
            $md.Add("Tests: $($suite.Tests) | Failures: $($suite.Failures) | Errors: $($suite.Errors) | Skipped: $($suite.Skipped) | Duration: $(Format-Seconds $suite.TimeSeconds) s")
            $md.Add("")
            foreach ($case in $suite.Cases) {
                $md.Add("- ``$($case.Name)`` ($(Format-Seconds $case.TimeSeconds) s)")
            }
            $md.Add("")
        }
    }
    $md.Add("## Client Build Verification")
    $md.Add("")
    $md.Add("| Task | Status | Evidence |")
    $md.Add("| --- | --- | --- |")
    $md.Add("| ``:composeApp:compileKotlinDesktop`` | PASSED | $desktopEvidence |")
    $md.Add("| ``:composeApp:assembleDebug`` | PASSED | $apkEvidence |")
    $md.Add("| ``:composeApp:wasmJsBrowserDistribution`` | PASSED | $webEvidence |")
    $md.Add("")
    $md.Add("These tasks ran in the build invocation shown above; a non-zero exit code aborts packaging before this report is written.")
    $md.Add("")
    $md.Add("## Reproduce These Results")
    $md.Add("")
    $md.Add("From the source checkout, the full developer gate is:")
    $md.Add("")
    $md.Add('```powershell')
    $md.Add(".\gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test :composeApp:compileKotlinDesktop :composeApp:assembleDebug :composeApp:wasmJsBrowserDevelopmentWebpack --max-workers=1 --console=plain")
    $md.Add('```')
    $md.Add("")
    $md.Add("Or run ``scripts\run-tests.bat``. To rebuild this package, run ``powershell -ExecutionPolicy Bypass -File scripts\build-web-demo.ps1``.")
    return ($md -join "`r`n") + "`r`n"
}

function Assert-PackageClean {
    param(
        [Parameter(Mandatory = $true)][string]$PackageRoot,
        [Parameter(Mandatory = $true)][string]$WebRoot
    )
    $mapFiles = @(Get-ChildItem -LiteralPath $WebRoot -Recurse -File -Force | Where-Object { $_.Extension -eq ".map" })
    if ($mapFiles.Count -gt 0) {
        throw "Release package Web directory still contains $($mapFiles.Count) source map file(s)."
    }
    $forbidden = @(Get-ChildItem -LiteralPath $PackageRoot -Recurse -File -Force | Where-Object {
        $_.Name -eq ".env" -or
        $_.Name -match "^.*\.db(-wal|-shm)?$" -or
        $_.Name -match "^.*\.db\.enc$"
    })
    if ($forbidden.Count -gt 0) {
        throw "Release package contains forbidden state file(s): $((($forbidden | ForEach-Object { $_.FullName }) -join ', '))"
    }
}

function Assert-ReleaseZip {
    param([Parameter(Mandatory = $true)][string]$ZipPath)
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($ZipPath)
    try {
        $entryNames = @($archive.Entries | ForEach-Object { $_.FullName.Replace('\', '/') })
    } finally {
        $archive.Dispose()
    }

    $requiredEntries = @(
        "setup.bat",
        "start-web-demo.bat",
        "launch-web-demo.ps1",
        "restore-backup.bat",
        "restore-backup.ps1",
        "README-fa.txt",
        "DEMO-CREDENTIALS.txt",
        "TEST-REPORT.md",
        "tools/stress_test_gympro.py",
        "tools/README-STRESS-TEST.txt",
        "gympro-server-all.jar",
        "runtime/bin/java.exe",
        "web/index.html"
    )
    foreach ($required in $requiredEntries) {
        if ($entryNames -notcontains $required) {
            throw "Release ZIP is missing required entry: $required"
        }
    }
    $mapEntries = @($entryNames | Where-Object { $_ -match "^web/.*\.map$" })
    if ($mapEntries.Count -gt 0) {
        throw "Release ZIP contains $($mapEntries.Count) *.map file(s) under web/."
    }
    $forbiddenEntries = @($entryNames | Where-Object {
        $_ -match "(^|/)\.env$" -or
        $_ -match "\.db(-wal|-shm)?$" -or
        $_ -match "\.db\.enc$"
    })
    if ($forbiddenEntries.Count -gt 0) {
        throw "Release ZIP contains forbidden state file(s): $($forbiddenEntries -join ', ')"
    }
}

try {
    $TestGradleCommand = ".\gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test --rerun-tasks --max-workers=1 --console=plain"
    $BuildGradleCommand = ".\gradlew.bat :composeApp:compileKotlinDesktop :composeApp:assembleDebug :composeApp:wasmJsBrowserDistribution :server:buildFatJar --max-workers=1 --console=plain"

    Write-Host "==> 1/5 Running automated tests with forced fresh JUnit XML reports ..."
    Write-Host "    $TestGradleCommand"
    & .\gradlew.bat :shared:domain:jvmTest :shared:data:jvmTest :server:test --rerun-tasks --max-workers=1 --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle test run failed with exit code $LASTEXITCODE"
    }

    Write-Host "    $BuildGradleCommand"
    & .\gradlew.bat :composeApp:compileKotlinDesktop :composeApp:assembleDebug :composeApp:wasmJsBrowserDistribution :server:buildFatJar --max-workers=1 --console=plain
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
    $ZipPath = Join-Path $RepoRoot "build\gympro-web-demo-v1.5.1.zip"
    $RuntimeDir = Join-Path $PackageDir "runtime"

    Write-Host "==> 2/5 Assembling $PackageDir ..."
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

    $LauncherDir = Join-Path $PSScriptRoot "web-demo"
    foreach ($name in @("setup.bat", "start-web-demo.bat", "launch-web-demo.ps1", "restore-backup.bat", "restore-backup.ps1")) {
        Copy-Item -LiteralPath (Join-Path $LauncherDir $name) -Destination $PackageDir
    }
    [IO.File]::WriteAllText(
        (Join-Path $PackageDir "README-fa.txt"),
        [IO.File]::ReadAllText((Join-Path $LauncherDir "README-fa.txt")),
        [Text.UTF8Encoding]::new($true)
    )

    # Use pure-ASCII \uXXXX escapes so Windows PowerShell 5.1 never produces UTF-8/CP1252 mojibake
    $DemoCredentialsTemplate = @'
GymPro Admin \u2014 Web Demo Credentials & Guided Tour (v1.5.1)
===========================================================

\u0645\u062D\u062F\u0648\u062F\u0647 \u0627\u06CC\u0646 \u0628\u0633\u062A\u0647 (Release Scope \u2014 v1.5.1):
\u0627\u06CC\u0646 \u0641\u0627\u06CC\u0644 \u06CC\u06A9 \u0628\u0633\u062A\u0647 \u0642\u0627\u0628\u0644\u200C\u062D\u0645\u0644 \u0648 \u0645\u0633\u062A\u0642\u0644 \u0633\u0631\u0648\u0631 + \u067E\u0646\u0644 \u0648\u0628 \u0645\u062F\u06CC\u0631\u06CC\u062A \u0648 \u067E\u0630\u06CC\u0631\u0634 \u0628\u0631\u0627\u06CC \u0648\u06CC\u0646\u062F\u0648\u0632 (Windows Portable Server & Web Bundle) \u0647\u0645\u0631\u0627\u0647 \u0628\u0627 JRE \u062F\u0627\u062E\u0644\u06CC \u0627\u0633\u062A \u0648 \u0646\u06CC\u0627\u0632\u06CC \u0628\u0647 \u0646\u0635\u0628 \u062C\u0627\u0648\u0627 \u0646\u062F\u0627\u0631\u062F.
\u0646\u0633\u062E\u0647\u200C\u0647\u0627\u06CC \u06A9\u0644\u0627\u06CC\u0646\u062A \u0628\u0648\u0645\u06CC (Next Milestone): \u062E\u0631\u0648\u062C\u06CC \u0646\u0635\u0627\u0628 \u0648\u06CC\u0646\u062F\u0648\u0632 (.msi / Auto-Updater) \u0648 \u0641\u0627\u06CC\u0644 \u0646\u0635\u0628\u06CC \u0627\u0646\u062F\u0631\u0648\u06CC\u062F (.apk\u060C \u06A9\u0647 \u06A9\u0627\u0645\u067E\u0627\u06CC\u0644 :composeApp:assembleDebug \u0622\u0646 \u062F\u0631 \u0628\u06CC\u0644\u062F \u062A\u0627\u06CC\u06CC\u062F \u0634\u062F\u0647 \u0627\u0633\u062A) \u062F\u0631 \u0641\u0627\u0632 \u0628\u0639\u062F\u06CC \u0628\u0633\u062A\u0647\u200C\u0628\u0646\u062F\u06CC \u06A9\u0644\u0627\u06CC\u0646\u062A \u0627\u0631\u0627\u0626\u0647 \u0645\u06CC\u200C\u0634\u0648\u0646\u062F.

Verifiable Test Evidence (v1.5.1):
- TEST-REPORT.md in this package root lists every automated test class and test
  case, exact counts, 0 failures / 0 errors, durations, and client build status.
- tools/stress_test_gympro.py plus tools/README-STRESS-TEST.txt run the HTTP and
  WebSocket stress test against this running demo.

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

Financial Note - Voiding a Settled Credit Invoice:
\u0627\u06AF\u0631 \u0641\u0627\u06A9\u062A\u0648\u0631 \u0646\u0633\u06CC\u0647\u200C\u0627\u06CC \u06A9\u0647 \u0628\u062E\u0634\u06CC \u06CC\u0627 \u062A\u0645\u0627\u0645 \u0622\u0646 \u062A\u0633\u0648\u06CC\u0647 \u0634\u062F\u0647 \u0627\u0633\u062A \u0627\u0628\u0637\u0627\u0644 \u0634\u0648\u062F\u060C \u0645\u0628\u0627\u0644\u063A \u0646\u0642\u062F\u06CC \u062F\u0631\u06CC\u0627\u0641\u062A\u200C\u0634\u062F\u0647 \u062F\u0631 \u0635\u0646\u062F\u0648\u0642 \u0628\u0627\u0642\u06CC \u0645\u06CC\u200C\u0645\u0627\u0646\u062F \u0648 \u0628\u062E\u0634 \u062A\u0633\u0648\u06CC\u0647\u200C\u0634\u062F\u0647 \u0628\u0647\u200C\u0635\u0648\u0631\u062A \u062E\u0648\u062F\u06A9\u0627\u0631 \u0628\u0647 \u06A9\u06CC\u0641 \u067E\u0648\u0644 \u0639\u0636\u0648 \u0628\u0627 \u0646\u0648\u0639 \u062A\u0631\u0627\u06A9\u0646\u0634 REFUND \u0628\u0631\u06AF\u0634\u062A \u062F\u0627\u062F\u0647 \u0645\u06CC\u200C\u0634\u0648\u062F. \u0627\u06AF\u0631 \u0628\u0627\u0634\u06AF\u0627\u0647 \u0628\u062E\u0648\u0627\u0647\u062F \u067E\u0648\u0644 \u0646\u0642\u062F \u0631\u0627 \u0628\u0647 \u0639\u0636\u0648 \u0628\u0631\u06AF\u0631\u062F\u0627\u0646\u062F\u060C \u06A9\u0627\u0631\u06A9\u0646\u0627\u0646 \u0628\u0627\u06CC\u062F \u06CC\u06A9 \u067E\u0631\u062F\u0627\u062E\u062A \u0646\u0642\u062F\u06CC/\u062A\u0633\u0648\u06CC\u0647 \u062C\u062F\u0627\u06AF\u0627\u0646\u0647 \u062B\u0628\u062A \u06A9\u0646\u0646\u062F.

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

    $JlinkExe = Resolve-JlinkExecutable
    Write-Host "==> 3/5 Building stripped portable JRE via $JlinkExe ..."
    & $JlinkExe `
        --add-modules "java.base,java.logging,java.naming,java.sql,java.management,java.instrument,java.net.http,jdk.crypto.ec,jdk.unsupported" `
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

    Write-Host "==> 4/5 Generating TEST-REPORT.md and bundling stress test tools ..."
    $Reports = @(
        Get-JUnitSuiteReport -Module ":shared:domain" -ResultsDir "shared\domain\build\test-results\jvmTest"
        Get-JUnitSuiteReport -Module ":shared:data" -ResultsDir "shared\data\build\test-results\desktopTest"
        Get-JUnitSuiteReport -Module ":server" -ResultsDir "server\build\test-results\test"
    )
    $TestReport = New-TestReportMarkdown -Reports $Reports -TestGradleCommand $TestGradleCommand -BuildGradleCommand $BuildGradleCommand
    [IO.File]::WriteAllText((Join-Path $PackageDir "TEST-REPORT.md"), $TestReport, [Text.UTF8Encoding]::new($false))

    $ToolsDir = Join-Path $PackageDir "tools"
    New-Item -ItemType Directory -Path $ToolsDir -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "stress_test_gympro.py") -Destination (Join-Path $ToolsDir "stress_test_gympro.py") -Force
    $StressTestReadme = @'
GymPro v1.5.1 - HTTP + WebSocket Stress Test
============================================

This tool exercises the running demo server: REST reads (dashboard, members,
financial summary), unique POS checkouts (SQLite WAL write contention and
stock race guard), a shared-idempotency-key retry storm, and live WebSocket
subscribers. It then verifies the audit hash chain, cash reconciliation, and
non-negative stock.

Prerequisites
-------------
- Python 3.9 or newer (the "py" launcher on Windows).
- aiohttp:  py -m pip install aiohttp

Run
---
1. Start the demo: double-click start-web-demo.bat and wait for the browser.
2. Open a second terminal in this package root.
3. Run the stress test:
   py tools\stress_test_gympro.py --workers 15 --ws-clients 10 --duration 20

Defaults: URL http://127.0.0.1:8080, username owner, password Owner@1234.
Options: --url, --username, --password, --workers, --ws-clients, --duration.

The script prints a Markdown report with throughput, p50/p95/p99 latency,
HTTP status distribution, WebSocket frames, audit-chain validity, cash-match
and minimum-stock checks. Verdict PASS requires zero 5xx responses, zero
network errors, a valid audit chain, matching shift/dashboard cash, and
non-negative stock.
'@
    [IO.File]::WriteAllText((Join-Path $ToolsDir "README-STRESS-TEST.txt"), $StressTestReadme, [Text.UTF8Encoding]::new($false))

    Assert-PackageClean -PackageRoot $PackageDir -WebRoot $TargetWebDir

    Write-Host "==> 5/5 Compressing $PackageDir contents into $ZipPath ..."
    Compress-Archive -Path (Join-Path $PackageDir "*") -DestinationPath $ZipPath -Force
    Assert-ReleaseZip -ZipPath $ZipPath

    $zipInfo = Get-Item $ZipPath
    $hash = Get-FileHash -LiteralPath $ZipPath -Algorithm SHA256
    Write-Host "Done! Created $($zipInfo.FullName) ($($zipInfo.Length) bytes)"
    Write-Host "SHA-256: $($hash.Hash)"
}
finally {
    Pop-Location
}
