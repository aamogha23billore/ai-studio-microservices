param([switch]$QuitDocker)
. "$PSScriptRoot/common.ps1"
foreach ($file in Get-ChildItem $State -Filter '*.json') {
    $record = Get-Content $file.FullName -Raw | ConvertFrom-Json
    $p = Get-Process -Id $record.Id -ErrorAction SilentlyContinue
    if ($p -and $p.StartTime.ToUniversalTime().Ticks.ToString() -eq $record.StartTicks) {
        & taskkill.exe /PID $p.Id /T /F
        if ($LASTEXITCODE -ne 0) { Write-Warning "Could not stop $($file.BaseName)"; continue }
    }
    Remove-Item $file.FullName
}
if ((Test-Port 11434) -and (Get-Command ollama -ErrorAction SilentlyContinue)) { & ollama stop llama3.2:1b }
if (Test-DockerReady) {
    & docker stop ai-studio-prometheus-1 ai-studio-grafana-1 2>$null | Out-Null
    Push-Location $Compose
    try { & docker compose -f compose.yaml -f compose.apps.yaml --profile messaging --profile chat-app --profile image-app stop; if ($LASTEXITCODE -ne 0) { throw 'Compose stop failed.' } }
    finally { Pop-Location }
}
if ($QuitDocker) {
    & docker desktop stop
    if ($LASTEXITCODE -ne 0) { Write-Warning 'Quit Docker Desktop manually from its tray icon.' }
}
Write-Host 'No volumes deleted. Manually launched services are not terminated.'
