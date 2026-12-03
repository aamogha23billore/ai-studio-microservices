param([switch]$Monitoring)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/common.ps1"
Assert-Clean
Get-Command docker,ollama -ErrorAction Stop | Out-Null
if (!(Test-DockerReady)) { throw 'Start Docker Desktop first.' }
$previous=$env:AI_STUDIO_MODE
$env:AI_STUDIO_MODE='chat'
Push-Location $Compose
try {
    $composeArgs=@('compose','-f','compose.yaml','-f','compose.apps.yaml','--profile','chat-app')
    if ($Monitoring) {
        if (!(Test-Path (Join-Path $State 'monitoring-password'))) {
            [System.IO.File]::WriteAllText((Join-Path $State 'monitoring-password'),([guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')))
        }
        $env:MONITORING_PASSWORD=[System.IO.File]::ReadAllText((Join-Path $State 'monitoring-password')).Trim()
        if (!(Test-Path (Join-Path $State 'grafana-password'))) {
            [System.IO.File]::WriteAllText((Join-Path $State 'grafana-password'),([guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')))
        }
        $env:GRAFANA_ADMIN_PASSWORD=[System.IO.File]::ReadAllText((Join-Path $State 'grafana-password')).Trim()
        $composeArgs=@('compose','-f','compose.yaml','-f','compose.apps.yaml','-f','compose.monitoring.yaml','--profile','chat-app','--profile','monitoring')
    }
    & docker @composeArgs config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Compose validation failed.' }
    # Build first, before loading inference models or starting application containers.
    foreach ($service in @('api-gateway','ai-text-service','frontend')) {
        & docker @composeArgs build $service
        if ($LASTEXITCODE -ne 0) { throw "Build failed: $service" }
    }
    if (!(Test-Port 11434)) { Start-Owned 'ollama' $Root 'ollama serve' }
    Wait-Http 'http://localhost:11434/api/tags'
    & docker @composeArgs up -d --wait postgres keycloak
    if ($LASTEXITCODE -ne 0) { throw 'Infrastructure startup failed.' }
    Wait-Http 'http://localhost:8180/realms/ai-studio/.well-known/openid-configuration'
    & docker @composeArgs up -d --wait --no-build api-gateway ai-text-service frontend
    if ($LASTEXITCODE -ne 0) { throw 'Container startup failed. Inspect compose ps and logs locally.' }
    if (!$Monitoring) { Wait-Http 'http://localhost:8095/actuator/health' }
    Wait-Http 'http://localhost:3000'
    & docker @composeArgs exec -T frontend node -e "fetch('http://host.docker.internal:11434/api/tags',{signal:AbortSignal.timeout(5000)}).then(r=>{if(!r.ok)process.exit(1);console.log('Ollama reachable from Docker')}).catch(()=>process.exit(1))"
    if ($LASTEXITCODE -ne 0) { throw 'Ollama is not reachable from Docker. Do not expose its unauthenticated API to the LAN; use native Chat Mode until connectivity is resolved.' }
    if ($Monitoring) {
        & docker @composeArgs up -d prometheus grafana
        if ($LASTEXITCODE -ne 0) { throw 'Monitoring startup failed.' }
        Wait-Http 'http://localhost:9090/-/ready'
        Wait-Http 'http://localhost:3001/api/health'
        $deadline=(Get-Date).AddSeconds(120)
        do {
            $targets=(Invoke-RestMethod 'http://localhost:9090/api/v1/targets' -TimeoutSec 5).data.activeTargets
            $chat=@($targets | Where-Object { $_.labels.job -in @('ai-studio-gateway','ai-studio-text') -and $_.health -eq 'up' })
            if ($chat.Count -eq 2) { break }
            Start-Sleep -Seconds 5
        } while ((Get-Date) -lt $deadline)
        if ($chat.Count -ne 2) { throw 'Expected both Chat Mode scrape targets UP. Inspect Prometheus targets; image target is intentionally offline.' }
        Write-Host 'PASS: gateway and text metrics scraping. Grafana: http://localhost:3001 (admin; password in .local-run/grafana-password).'
    }
    Write-Host 'Container Chat Mode ready: http://localhost:3000'
} finally { $env:AI_STUDIO_MODE=$previous; if ($Monitoring) { Remove-Item Env:MONITORING_PASSWORD,Env:GRAFANA_ADMIN_PASSWORD -ErrorAction SilentlyContinue }; Pop-Location }
