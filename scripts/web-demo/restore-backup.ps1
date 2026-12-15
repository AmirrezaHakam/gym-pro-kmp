$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$restoreArgs = @($args)
$interactive = $restoreArgs -cnotcontains '--backup'
$exitCode = 2
try {
    $envPath = Join-Path $PSScriptRoot '.env'
    if (Test-Path -LiteralPath $envPath -PathType Leaf) {
        foreach ($line in [IO.File]::ReadAllLines($envPath)) {
            if ($line -match '^\s*(GYM_BACKUP_ENCRYPTION_KEY|GYM_DB_URL)\s*=(.*)$') {
                $name = $Matches[1]
                $value = $Matches[2].Trim()
                if ($value -match '^"(.*)"$' -or $value -match "^'(.*)'$") {
                    $value = $Matches[1]
                }
                [Environment]::SetEnvironmentVariable($name, $value, 'Process')
            }
        }
    }
    if ([string]::IsNullOrWhiteSpace($env:GYM_DB_URL)) {
        $env:GYM_DB_URL = 'jdbc:sqlite:./demo-data/gym-demo.db'
    }

    if ($interactive) {
        Write-Host 'Stop the GymPro server with Ctrl+C in the start-web-demo.bat window before restoring.' -ForegroundColor Yellow
        if (Test-Path -LiteralPath 'demo-data\backups' -PathType Container) {
            Get-ChildItem -LiteralPath 'demo-data\backups' -File |
                Where-Object { $_.Name -match '\.db(\.enc)?$' } |
                Sort-Object LastWriteTime -Descending |
                ForEach-Object { Write-Host $_.FullName }
        }

        $backupPath = (Read-Host 'Enter the path to the backup file').Trim().Trim('"')
        if ([string]::IsNullOrWhiteSpace($backupPath)) {
            Write-Host 'Restore cancelled.'
            exit 1
        }
        $restoreArgs = @('--backup', $backupPath) + $restoreArgs
    }

    $java = Join-Path $PSScriptRoot 'runtime\bin\java.exe'
    if (-not (Test-Path -LiteralPath $java -PathType Leaf)) {
        $java = (Get-Command java.exe -ErrorAction Stop).Source
    }
    & $java -jar (Join-Path $PSScriptRoot 'gympro-server-all.jar') restore @restoreArgs
    $exitCode = $LASTEXITCODE
} catch {
    Write-Error -ErrorAction Continue $_.Exception.Message
} finally {
    if ($interactive) {
        [void](Read-Host 'Press Enter to close')
    }
}
exit $exitCode
