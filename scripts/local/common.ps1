$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$State = Join-Path $Root '.local-run'
$Compose = Join-Path $Root 'deployment/docker'
New-Item -ItemType Directory -Force $State | Out-Null

function Test-Port([int]$Port) {
    return [bool](Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue)
}
function Assert-OwnedAlive([string]$Name) {
    if (!$Name) { return }
    $record = Join-Path $State "$Name.json"
    if (!(Test-Path $record)) { throw "Missing launcher record for $Name." }
    $owner = Get-Content $record -Raw | ConvertFrom-Json
    $p = Get-Process -Id $owner.Id -ErrorAction SilentlyContinue
    if (!$p -or $p.StartTime.ToUniversalTime().Ticks.ToString() -ne $owner.StartTicks) {
        throw "$Name exited during startup. Inspect $(Join-Path $State "$Name.log") locally (redact secrets before sharing)."
    }
}
function Wait-Http([string]$Url, [int]$Seconds = 180, [string]$Name = '') {
    $deadline = (Get-Date).AddSeconds($Seconds)
    do {
        Assert-OwnedAlive $Name
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 3
            if ($response.StatusCode -eq 200) { return }
        } catch {}
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    throw "Service not ready: $Url. Check its terminal."
}
function Wait-Port([int]$Port, [int]$Seconds = 180, [string]$Name = '') {
    $deadline = (Get-Date).AddSeconds($Seconds)
    do {
        Assert-OwnedAlive $Name
        if (Test-Port $Port) { return }
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    throw "Port $Port did not open. Check logs in $State."
}
function Start-Owned([string]$Name,[string]$Directory,[string]$Command) {
    $record = Join-Path $State "$Name.json"
    if (Test-Path $record) {
        $old = Get-Content $record -Raw | ConvertFrom-Json
        $p = Get-Process -Id $old.Id -ErrorAction SilentlyContinue
        if ($p -and $p.StartTime.ToUniversalTime().Ticks.ToString() -eq $old.StartTicks) {
            throw "$Name is already managed. Run stop-all.ps1 first."
        }
        Remove-Item $record
    }
    $launcher = Join-Path $State "$Name.cmd"
    $log = Join-Path $State "$Name.log"
    # Use a batch file to avoid nested cmd.exe argument quoting.
    @('@echo off', "title AI Studio - $Name", "call $Command > `"$log`" 2>&1", 'exit /b %errorlevel%') | Set-Content $launcher -Encoding ASCII
    Write-Host "Starting $Name (log: $log)"
    $p = Start-Process -FilePath $env:ComSpec -ArgumentList ('/d /c ""' + $launcher + '""') -WorkingDirectory $Directory -PassThru
    @{Id=$p.Id;StartTicks=$p.StartTime.ToUniversalTime().Ticks.ToString()} | ConvertTo-Json | Set-Content $record
}
function Test-DockerReady {
    # Windows PowerShell may turn native stderr into a terminating error.
    $ErrorActionPreference = 'Continue'
    & docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
    return ($LASTEXITCODE -eq 0)
}
function Start-Infra {
    if (!(Test-DockerReady)) {
        $desktop = Join-Path $env:ProgramFiles 'Docker/Docker/Docker Desktop.exe'
        if (!(Test-Path $desktop)) { throw 'Start Docker Desktop manually first.' }
        Start-Process $desktop
        $deadline=(Get-Date).AddSeconds(180)
        do {
            Start-Sleep -Seconds 4
            if (Test-DockerReady) { break }
        } while ((Get-Date) -lt $deadline)
        if (!(Test-DockerReady)) { throw 'Docker did not become ready.' }
    }
    Write-Host 'Starting PostgreSQL and Keycloak...'
    Push-Location $Compose
    try { $ErrorActionPreference = 'Continue'; & docker compose up -d; if ($LASTEXITCODE -ne 0) { throw 'Compose startup failed.' } }
    finally { Pop-Location }
    Write-Host 'Waiting for Keycloak readiness...'
    Wait-Http 'http://localhost:8180/realms/ai-studio/.well-known/openid-configuration'
}
function Build-Java([string]$Name) {
    $directory = Join-Path $Root "backend/$Name"
    Write-Host "Packaging $Name before runtime startup..."
    Push-Location $directory
    try {
        & mvn.cmd -B -DskipTests clean package
        if ($LASTEXITCODE -ne 0) { throw "Packaging failed for $Name." }
    } finally { Pop-Location }
    $jar = Join-Path $directory "target/$Name-0.0.1-SNAPSHOT.jar"
    if (!(Test-Path $jar -PathType Leaf)) { throw "Executable JAR missing: $jar" }
}
function Start-Java([string]$Name,[int]$Port,[int]$Heap) {
    $directory = Join-Path $Root "backend/$Name"
    $jar = Join-Path $directory "target/$Name-0.0.1-SNAPSHOT.jar"
    if (!(Test-Path $jar -PathType Leaf)) { throw "Run Build-Java for $Name first." }
    Start-Owned $Name $directory ('java.exe -Xmx{0}m -Duser.timezone=UTC -jar "{1}"' -f $Heap,$jar)
    Wait-Port $Port -Name $Name
    if ($Name -eq 'api-gateway') { Wait-Http 'http://localhost:8095/actuator/health' -Name $Name }
}
function Build-Frontend {
    Write-Host 'Building production frontend...'
    Push-Location (Join-Path $Root 'frontend')
    try {
        & npm.cmd run build
        if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed. Run npm ci in frontend if dependencies are missing.' }
    } finally { Pop-Location }
}
function Start-Frontend {
    Start-Owned 'frontend' (Join-Path $Root 'frontend') 'node.exe server.mjs'
    Wait-Http 'http://localhost:3000' -Name 'frontend'
    Write-Host 'Open http://localhost:3000' -ForegroundColor Green
}
function Assert-Clean {
    foreach ($port in @(3000,8095,9091,9092,7860)) {
        if (Test-Port $port) { throw "Port $port already in use. Stop existing application services first." }
    }
}
