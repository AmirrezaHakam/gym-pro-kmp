param([switch]$SetupOnly)

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$jarPath = Join-Path $PSScriptRoot 'gympro-server-all.jar'
if (-not (Test-Path -LiteralPath $jarPath -PathType Leaf)) {
    Write-Host ''
    Write-Host 'ERROR: gympro-server-all.jar was not found next to this launcher.' -ForegroundColor Red
    Write-Host "Launcher folder: $PSScriptRoot" -ForegroundColor Yellow
    Write-Host 'Build the package first, then run the packaged launcher:' -ForegroundColor Yellow
    Write-Host '  powershell -ExecutionPolicy Bypass -File scripts\build-web-demo.ps1' -ForegroundColor Yellow
    Write-Host '  build\web-demo-package\start-web-demo.bat' -ForegroundColor Yellow
    exit 2
}

function Import-BackupSettings {
    $envPath = Join-Path $PSScriptRoot '.env'
    $lockPath = "$envPath.setup.lock"
    $lock = [IO.FileStream]::new(
        $lockPath, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::Write,
        [IO.FileShare]::None, 4096, [IO.FileOptions]::DeleteOnClose
    )
    try {
        $settings = @{}
        $lines = @()
        if ([IO.File]::Exists($envPath)) {
            $lines = [IO.File]::ReadAllLines($envPath)
        }
        foreach ($line in $lines) {
            if ($line -match '^\s*(GYM_[A-Z0-9_]+)\s*=(.*)$') {
                $name = $Matches[1]
                $value = $Matches[2].Trim()
                if ($value -match '^"(.*)"$' -or $value -match "^'(.*)'$") {
                    $value = $Matches[1]
                }
                $settings[$name] = $value
            }
        }

        $envDirty = $false
        $firstTimeSetup = $false

        if ([string]::IsNullOrWhiteSpace($settings['GYM_BACKUP_ENCRYPTION_KEY'])) {
            $firstTimeSetup = $true
            $backupDirs = @('./demo-data/backups', $settings['GYM_BACKUP_DIR'], $settings['GYM_BACKUP_OFFSITE_DIR'],
                $env:GYM_BACKUP_DIR, $env:GYM_BACKUP_OFFSITE_DIR)
            foreach ($dir in $backupDirs) {
                if ($dir -and (Test-Path -LiteralPath $dir -PathType Container) -and
                    (Get-ChildItem -LiteralPath $dir -Filter 'gym-pro-backup-*.db.enc' -File -Force | Select-Object -First 1)) {
                    throw 'Encrypted backups already exist. Restore the original GYM_BACKUP_ENCRYPTION_KEY in .env before starting.'
                }
            }

            $keyBytes = [byte[]]::new(32)
            $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
            try {
                $rng.GetBytes($keyBytes)
                $settings['GYM_BACKUP_ENCRYPTION_KEY'] = [Convert]::ToBase64String($keyBytes)
            } finally {
                $rng.Dispose()
                [Array]::Clear($keyBytes, 0, $keyBytes.Length)
            }

            $lines = @($lines | Where-Object { $_ -notmatch '^\s*GYM_BACKUP_ENCRYPTION_KEY\s*=' })
            $lines += "GYM_BACKUP_ENCRYPTION_KEY=$($settings['GYM_BACKUP_ENCRYPTION_KEY'])"
            if (-not $settings.ContainsKey('GYM_BACKUP_SCHEDULER')) {
                $settings['GYM_BACKUP_SCHEDULER'] = 'true'
                $lines += 'GYM_BACKUP_SCHEDULER=true'
            }
            if (-not $settings.ContainsKey('GYM_BACKUP_OFFSITE_DIR')) {
                $settings['GYM_BACKUP_OFFSITE_DIR'] = ''
                $lines += 'GYM_BACKUP_OFFSITE_DIR='
            }
            $envDirty = $true
        }

        $offsiteWarning = $false
        $offsiteConfigured = $null
        $offsiteError = $null
        if ([string]::IsNullOrWhiteSpace($settings['GYM_BACKUP_OFFSITE_DIR'])) {
            if (-not $settings.ContainsKey('GYM_BACKUP_OFFSITE_DIR')) {
                $settings['GYM_BACKUP_OFFSITE_DIR'] = ''
                $lines += 'GYM_BACKUP_OFFSITE_DIR='
                $envDirty = $true
            }

            $isInteractive = $false
            try {
                $isInteractive = [Environment]::UserInteractive -and -not [Console]::IsInputRedirected
            } catch {
                $isInteractive = $false
            }

            if ($isInteractive -and ($SetupOnly -or $firstTimeSetup)) {
                $rawOffsite = $null
                try {
                    $rawOffsite = Read-Host 'Enter optional offsite backup folder (for example E:\GymPro\Backups or a synced folder), or press Enter to skip'
                } catch {
                    $rawOffsite = $null
                }

                $normalizedOffsite = $null
                if (-not [string]::IsNullOrWhiteSpace($rawOffsite)) {
                    try {
                        $candidate = $rawOffsite.Trim()
                        if ($candidate.Length -ge 2) {
                            $firstChar = $candidate[0]
                            $lastChar = $candidate[$candidate.Length - 1]
                            if (($firstChar -eq '"' -and $lastChar -eq '"') -or
                                ($firstChar -eq "'" -and $lastChar -eq "'")) {
                                $candidate = $candidate.Substring(1, $candidate.Length - 2).Trim()
                            }
                        }
                        if (-not [string]::IsNullOrWhiteSpace($candidate)) {
                            $candidate = [Environment]::ExpandEnvironmentVariables($candidate)
                            if ($candidate -eq '~') {
                                $candidate = $HOME
                            } elseif ($candidate.StartsWith('~\') -or $candidate.StartsWith('~/')) {
                                $candidate = Join-Path $HOME $candidate.Substring(2)
                            }
                            if (-not [IO.Path]::IsPathRooted($candidate)) {
                                $candidate = Join-Path $PSScriptRoot $candidate
                            }
                            $normalizedOffsite = [IO.Path]::GetFullPath($candidate)
                            $pathRoot = [IO.Path]::GetPathRoot($normalizedOffsite)
                            if ($pathRoot -and $normalizedOffsite.Length -gt $pathRoot.Length) {
                                $normalizedOffsite = $normalizedOffsite.TrimEnd([char[]]@('\', '/'))
                            }
                            if (-not [IO.Directory]::Exists($normalizedOffsite)) {
                                [IO.Directory]::CreateDirectory($normalizedOffsite) | Out-Null
                            }
                            if (-not [IO.Directory]::Exists($normalizedOffsite)) {
                                throw "The directory was not created: $normalizedOffsite"
                            }
                        }
                    } catch {
                        $offsiteError = $_.Exception.Message
                        $normalizedOffsite = $null
                    }
                }

                if ($normalizedOffsite) {
                    $settings['GYM_BACKUP_OFFSITE_DIR'] = $normalizedOffsite
                    $lines = @($lines | Where-Object { $_ -notmatch '^\s*GYM_BACKUP_OFFSITE_DIR\s*=' })
                    $lines += "GYM_BACKUP_OFFSITE_DIR=$normalizedOffsite"
                    $envDirty = $true
                    $offsiteConfigured = $normalizedOffsite
                } else {
                    $settings['GYM_BACKUP_OFFSITE_DIR'] = ''
                    $offsiteWarning = $true
                }
            } else {
                $offsiteWarning = $true
            }
        }

        if ($envDirty) {
            $tempPath = "$envPath.$([Guid]::NewGuid()).tmp"
            try {
                [IO.File]::WriteAllLines($tempPath, [string[]]$lines, [Text.UTF8Encoding]::new($false))
                if ([IO.File]::Exists($envPath)) {
                    [IO.File]::Replace($tempPath, $envPath, [NullString]::Value)
                } else {
                    [IO.File]::Move($tempPath, $envPath)
                }
            } finally {
                [IO.File]::Delete($tempPath)
            }
        }

        if ($firstTimeSetup) {
            Write-Host ''
            Write-Host '=====================================================================' -ForegroundColor Yellow
            Write-Host '  BACKUP KEY CREATED IN .env. SAVE A COPY IN A SAFE PLACE NOW.' -ForegroundColor Yellow
            Write-Host '  Encrypted backups cannot be restored without the original key.' -ForegroundColor Yellow
            Write-Host '=====================================================================' -ForegroundColor Yellow
            Write-Host ''
        }

        if ($offsiteConfigured) {
            Write-Host "Offsite backup directory configured: $offsiteConfigured" -ForegroundColor Green
        } elseif ($offsiteWarning) {
            Write-Host ''
            Write-Host '=====================================================================' -ForegroundColor Yellow
            Write-Host '  WARNING: Backups are currently LOCAL-ONLY (no offsite second copy).' -ForegroundColor Yellow
            Write-Host '  GYM_BACKUP_OFFSITE_DIR is not configured.' -ForegroundColor Yellow
            Write-Host '  Set it in .env to a second drive or synced folder, for example:' -ForegroundColor Yellow
            Write-Host '    GYM_BACKUP_OFFSITE_DIR=E:\GymPro\Backups' -ForegroundColor Yellow
            if ($offsiteError) {
                Write-Host "  Could not create the entered folder: $offsiteError" -ForegroundColor Yellow
            }
            Write-Host '=====================================================================' -ForegroundColor Yellow
            Write-Host ''
        }

        foreach ($name in $settings.Keys) {
            [Environment]::SetEnvironmentVariable($name, $settings[$name], 'Process')
        }
    } finally {
        $lock.Dispose()
    }
}

Import-BackupSettings
if ($SetupOnly) { exit 0 }

$defaults = @{
    GYM_HOST = '127.0.0.1'
    GYM_WEB_DIR = 'web'
    GYM_PORT = '8080'
    GYM_DB_URL = 'jdbc:sqlite:./demo-data/gym-demo.db'
    GYM_BACKUP_DIR = './demo-data/backups'
    GYM_LOG_DIR = './demo-data/logs'
}
foreach ($name in $defaults.Keys) {
    if (-not [Environment]::GetEnvironmentVariable($name, 'Process')) {
        [Environment]::SetEnvironmentVariable($name, $defaults[$name], 'Process')
    }
}
if (-not $env:GYM_DEMO_SEED -and $env:GYM_ENV -ne 'production') {
    $env:GYM_DEMO_SEED = 'true'
}

$port = 0
if (-not [int]::TryParse($env:GYM_PORT, [ref]$port) -or $port -lt 1 -or $port -gt 65535) {
    Write-Host "ERROR: GYM_PORT '$env:GYM_PORT' is not a valid TCP port." -ForegroundColor Red
    exit 2
}

function Get-PortOwnerProcessId {
    param([int]$Port)
    try {
        $connection = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if ($connection) { return [int]$connection.OwningProcess }
    } catch {
    }
    $netstatLine = netstat -ano -p tcp 2>$null |
        Select-String -Pattern ":$Port\s+\S+\s+LISTENING\s+(\d+)" |
        Select-Object -First 1
    if ($netstatLine -and $netstatLine.Matches.Count -gt 0) {
        return [int]$netstatLine.Matches[0].Groups[1].Value
    }
    return $null
}

$ownerPid = Get-PortOwnerProcessId -Port $port
if ($ownerPid) {
    $ownerName = 'unknown'
    $ownerPath = $null
    try {
        $owner = Get-Process -Id $ownerPid -ErrorAction Stop
        $ownerName = $owner.ProcessName
        $ownerPath = $owner.Path
    } catch {
    }
    Write-Host ''
    Write-Host "ERROR: Port $port is already in use by PID $ownerPid ($ownerName)." -ForegroundColor Red
    if ($ownerPath) {
        Write-Host "  Executable: $ownerPath" -ForegroundColor DarkYellow
    }
    Write-Host 'Stop the conflicting process and try again:' -ForegroundColor Yellow
    Write-Host "  taskkill /PID $ownerPid /F" -ForegroundColor Yellow
    Write-Host 'Or start the demo on a free port:' -ForegroundColor Yellow
    Write-Host "  `$env:GYM_PORT = '$($port + 1)'; .\start-web-demo.bat" -ForegroundColor Yellow
    exit 1
}

$java = Join-Path $PSScriptRoot 'runtime\bin\java.exe'
if (-not (Test-Path -LiteralPath $java -PathType Leaf)) {
    $java = (Get-Command java.exe -ErrorAction Stop).Source
}

$url = "http://127.0.0.1:$port"
Write-Host "GymPro Admin Web Demo"
Write-Host "Open $url. Press Ctrl+C to stop the server."

$openBrowser = Start-Job -ArgumentList $url -ScriptBlock {
    param($url)
    for ($i = 0; $i -lt 60; $i++) {
        try {
            $response = Invoke-WebRequest -Uri "$url/health" -UseBasicParsing -TimeoutSec 2
            if ($response.StatusCode -eq 200) {
                Start-Process $url
                break
            }
        } catch { }
        Start-Sleep -Milliseconds 500
    }
}
try {
    & $java -jar $jarPath
    exit $LASTEXITCODE
} finally {
    Remove-Job -Job $openBrowser -Force
}
