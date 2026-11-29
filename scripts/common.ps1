$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$State = Join-Path $Root '.local-run'
$Compose = Join-Path $Root 'deployment\docker\compose.yaml'
New-Item -ItemType Directory -Force $State | Out-Null

function Invoke-Compose {
    & docker compose --project-directory (Split-Path $Compose) -f $Compose @args
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose failed.' }
}
function Test-Port([int]$Port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try { $client.Connect('127.0.0.1', $Port); return $true }
    catch { return $false }
    finally { $client.Dispose() }
}
function Wait-Ready([scriptblock]$Check, [string]$Name, [int]$Seconds = 180) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    do {
        try { if (& $Check) { Write-Host "$Name ready"; return } } catch {}
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    throw "$Name did not become ready. Check logs in $State."
}
function Test-Http([string]$Url) {
    try { return (Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 3).StatusCode -eq 200 }
    catch { return $false }
}
function Start-Tracked([string]$Name, [string]$Exe, [string[]]$Arguments, [string]$Directory) {
    $p = Start-Process -FilePath $Exe -ArgumentList $Arguments -WorkingDirectory $Directory -PassThru -WindowStyle Hidden -RedirectStandardOutput (Join-Path $State "$Name.out.log") -RedirectStandardError (Join-Path $State "$Name.err.log")
    $p | ForEach-Object { @{ id=$_.Id; started=$_.StartTime.ToUniversalTime().Ticks.ToString() } | ConvertTo-Json | Set-Content (Join-Path $State "$Name.json") }
}
function Stop-Tracked {
    Get-ChildItem $State -Filter '*.json' | ForEach-Object {
        $record = Get-Content $_.FullName -Raw | ConvertFrom-Json
        $p = Get-Process -Id $record.id -ErrorAction SilentlyContinue
        if ($p -and $p.StartTime.ToUniversalTime().Ticks.ToString() -eq $record.started) {
            & taskkill.exe /PID $p.Id /T /F | Out-Host
            if ($LASTEXITCODE -ne 0 -and (Get-Process -Id $p.Id -ErrorAction SilentlyContinue)) { throw "Could not stop $($p.Id)" }
        }
        Remove-Item $_.FullName
    }
}
function Start-Infrastructure {
    if (-not (Test-Path (Join-Path (Split-Path $Compose) '.env'))) { throw 'Missing deployment/docker/.env' }
    & docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) {
        $desktop = Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe'
        if (-not (Test-Path $desktop)) { throw 'Start Docker Desktop manually.' }
        Start-Process $desktop
        Wait-Ready { & docker info --format '{{.ServerVersion}}' 2>$null | Out-Null; $LASTEXITCODE -eq 0 } 'Docker Desktop'
    }
    Invoke-Compose up -d
    Wait-Ready { Test-Http 'http://localhost:8180/realms/ai-studio/.well-known/openid-configuration' } 'Keycloak'
}
function Start-Java([string]$Name,[int]$Heap,[int]$Port) {
    $mvn = (Get-Command mvn.cmd -ErrorAction Stop).Source
    $dir = Join-Path $Root "backend\$Name"
    Start-Tracked $Name $env:ComSpec @('/d','/c',('""{0}" spring-boot:run "-Dspring-boot.run.jvmArguments=-Xms64m -Xmx{1}m -Duser.timezone=UTC""' -f $mvn,$Heap)) $dir
    Wait-Ready { Test-Port $Port } $Name
}
function Start-Frontend {
    if (-not (Test-Path (Join-Path $Root 'frontend\node_modules'))) { throw 'Run npm install in frontend first.' }
    $env:BROWSER='none'; $env:PORT='3000'
    Start-Tracked 'frontend' $env:ComSpec @('/d','/c','npm.cmd start') (Join-Path $Root 'frontend')
    Wait-Ready { Test-Http 'http://localhost:3000' } 'Frontend'
}
function Assert-PortsFree {
    foreach ($port in 3000,8095,9091,9092,7860) {
        if (Test-Port $port) { throw "Port $port already in use. Stop manually started services first." }
    }
}
