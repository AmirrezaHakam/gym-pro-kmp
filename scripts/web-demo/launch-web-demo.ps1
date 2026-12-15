param([switch]$SetupOnly)

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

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

        if ([string]::IsNullOrWhiteSpace($settings['GYM_BACKUP_ENCRYPTION_KEY'])) {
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

            Write-Host ''
            Write-Host '=====================================================================' -ForegroundColor Yellow
            Write-Host '  BACKUP KEY CREATED IN .env. SAVE A COPY IN A SAFE PLACE NOW.' -ForegroundColor Yellow
            Write-Host '  Encrypted backups cannot be restored without the original key.' -ForegroundColor Yellow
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

$java = Join-Path $PSScriptRoot 'runtime\bin\java.exe'
if (-not (Test-Path -LiteralPath $java -PathType Leaf)) {
    $java = (Get-Command java.exe -ErrorAction Stop).Source
}

$url = "http://127.0.0.1:$([int]$env:GYM_PORT)"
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
    & $java -jar (Join-Path $PSScriptRoot 'gympro-server-all.jar')
    exit $LASTEXITCODE
} finally {
    Remove-Job -Job $openBrowser -Force
}
