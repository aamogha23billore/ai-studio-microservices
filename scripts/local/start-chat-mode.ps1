. "$PSScriptRoot/common.ps1"
Assert-Clean
Get-Command java.exe,mvn.cmd,npm.cmd,node.exe,ollama,docker -ErrorAction Stop | Out-Null
$line = Get-Content (Join-Path $Compose '.env') | Where-Object { $_ -match '^CHAT_DB_PASSWORD=' } | Select-Object -First 1
if (!$line) { throw 'CHAT_DB_PASSWORD missing from deployment/docker/.env' }
Build-Java 'api-gateway'
Build-Java 'ai-text-service'
$previousFrontendMode = $env:VITE_AI_STUDIO_MODE
$env:VITE_AI_STUDIO_MODE = 'chat'
try { Build-Frontend } finally { $env:VITE_AI_STUDIO_MODE = $previousFrontendMode }
Start-Infra
if (!(Test-Port 11434)) {
    Start-Owned 'ollama' $Root 'ollama serve'
    Wait-Http 'http://localhost:11434/api/tags' -Name 'ollama'
}
Start-Java 'api-gateway' 8095 256
$env:CHAT_DB_PASSWORD = $line.Substring('CHAT_DB_PASSWORD='.Length)
try { Start-Java 'ai-text-service' 9091 512 }
finally { Remove-Item Env:CHAT_DB_PASSWORD -ErrorAction SilentlyContinue }
Start-Frontend
