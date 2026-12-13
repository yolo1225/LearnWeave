param(
    [ValidateSet('all', 'redis', 'spring', 'python', 'chroma', 'frontend')]
    [string]$Service = 'all'
)

# Each service gets a visible, persistent console. No credentials are printed.
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$python = Join-Path $env:LOCALAPPDATA 'LearnWeave\ai-service-venv\Scripts\python.exe'
$redis = 'D:\develop\redis\Redis-8.6.1-Windows-x64-msys2\redis-server.exe'

function Require-Path([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path)) { throw "Required path not found: $Path" }
}

try {
    if ($Service -eq 'all') {
        Write-Host 'Launching Redis -> Spring -> Python -> ChromaDB -> frontend.'
        Write-Host 'Launch order only; services may take time to become ready.'
        Write-Host 'MySQL must already be running. Errors stay in each service window.'
        foreach ($name in @('redis', 'spring', 'python', 'chroma', 'frontend')) {
            # -NoExit retains both native command errors and PowerShell exceptions.
            $arguments = '-NoExit -ExecutionPolicy Bypass -File "{0}" -Service {1}' -f $PSCommandPath, $name
            Start-Process -FilePath 'powershell.exe' -ArgumentList $arguments -WorkingDirectory $root -WindowStyle Normal | Out-Null
            Start-Sleep -Milliseconds 700
        }
        Write-Host 'Five consoles opened. Stop services with Ctrl+C in their consoles.'
        return
    }

    $Host.UI.RawUI.WindowTitle = "LearnWeave - $Service"
    Write-Host "Starting $Service. This window will stay open if startup fails."
    Set-Location -LiteralPath $root
    $port = switch ($Service) {
        'redis' { 6379 }
        'spring' { 8080 }
        'frontend' { 5173 }
    }
    if ($Service -in @('python', 'chroma')) {
        Require-Path $python
        Set-Location -LiteralPath (Join-Path $root 'ai-service')
        Require-Path 'config/application-local.yaml'
        # Read only the configured port; never print the protected YAML.
        $section = if ($Service -eq 'python') { 'server' } else { 'chroma' }
        $port = & $python -c "import yaml; from pathlib import Path; print(yaml.safe_load(Path('config/application-local.yaml').read_text(encoding='utf-8'))['$section']['port'])"
        if ($LASTEXITCODE -ne 0) { throw 'Unable to read service port; see error above.' }
        $port = [int]$port
    }
    if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) {
        throw "Port $port is already in use. Check the existing service before starting another instance."
    }

    switch ($Service) {
        'redis' {
            Require-Path $redis
            Set-Location -LiteralPath (Split-Path -Parent $redis)
            & $redis
        }
        'spring' {
            Set-Location -LiteralPath (Join-Path $root 'business-backend')
            & .\mvnw.cmd spring-boot:run
        }
        'python' { & $python -m app.main --config config/application-local.yaml }
        'chroma' { & $python -m app.indexing.chroma_client start --config config/application-local.yaml }
        'frontend' {
            Set-Location -LiteralPath (Join-Path $root 'frontend')
            $node = Get-Command node.exe -ErrorAction SilentlyContinue
            if (-not $node -or $node.Source -like '*Author Software*') {
                $env:PATH = 'D:\develop\nvm\v22.22.0;' + $env:PATH
            }
            Require-Path 'node_modules'
            & npm.cmd run dev -- --port 5173 --strictPort
        }
    }
    Write-Host "Service stopped. Exit code: $LASTEXITCODE"
} catch {
    Write-Host "[ERROR] $($_.Exception.Message)" -ForegroundColor Red
    Write-Host 'Fix the error above, then restart this service. This console remains open.'
}
