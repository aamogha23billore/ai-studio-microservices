param([switch]$QuitDocker)
. "$PSScriptRoot\common.ps1"
Stop-Tracked
if (Test-Port 11434) { & ollama stop llama3.2:1b }
& docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
if ($LASTEXITCODE -eq 0) {
    Invoke-Compose stop
    if ($QuitDocker) { & docker desktop stop; if ($LASTEXITCODE -ne 0) { Write-Warning 'Quit Docker Desktop manually.' } }
}
Write-Host 'Tracked services stopped. Database volumes retained.'
