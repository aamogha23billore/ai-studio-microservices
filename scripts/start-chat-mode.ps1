. "$PSScriptRoot\common.ps1"
Stop-Tracked
Assert-PortsFree
Start-Infrastructure
if (-not (Test-Port 11434)) {
    $ollama = (Get-Command ollama.exe -ErrorAction Stop).Source
    Start-Tracked 'ollama' $ollama @('serve') $Root
    Wait-Ready { Test-Http 'http://localhost:11434/api/tags' } 'Ollama'
}
$line = Get-Content (Join-Path $Root 'deployment\docker\.env') | Where-Object { $_ -match '^CHAT_DB_PASSWORD=' } | Select-Object -First 1
if (-not $line) { throw 'CHAT_DB_PASSWORD missing from .env' }
$env:CHAT_DB_PASSWORD = $line -replace '^CHAT_DB_PASSWORD=', ''
try { Start-Java 'ai-text-service' 512 9091 } finally { Remove-Item Env:CHAT_DB_PASSWORD -ErrorAction SilentlyContinue }
Start-Java 'api-gateway' 256 8095
Start-Frontend
Write-Host 'Chat mode ready: http://localhost:3000 (Image Studio is offline).'
