$ErrorActionPreference='Stop'
. "$PSScriptRoot/common.ps1"
if (!(Test-DockerReady)) { throw 'Start Docker Desktop before building.' }
Push-Location $Compose
$previous=$env:AI_STUDIO_MODE
try {
    $env:AI_STUDIO_MODE='chat'
    $argsBase=@('compose','-f','compose.yaml','-f','compose.apps.yaml','--profile','chat-app','--profile','image-app','--profile','messaging')
    & docker @argsBase config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Compose configuration validation failed.' }
    foreach ($service in @('api-gateway','ai-text-service','image-service','frontend')) {
        Write-Host "Building $service (sequentially to limit memory pressure)..."
        & docker @argsBase build $service
        if ($LASTEXITCODE -ne 0) { throw "Build failed: $service" }
    }
    $report="PASS: Compose validation and all four application container builds. No application containers started."
    Write-Host $report
    try { $report | Set-Clipboard } catch { Write-Warning 'Clipboard unavailable.' }
} finally { $env:AI_STUDIO_MODE=$previous; Pop-Location }
