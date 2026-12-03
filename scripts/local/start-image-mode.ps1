param([string]$ImageRoot = (Join-Path $HOME 'Desktop/local-image-test'), [switch]$LowMemory)
. "$PSScriptRoot/common.ps1"
Assert-Clean
Get-Command java.exe,mvn.cmd,npm.cmd,node.exe,docker -ErrorAction Stop | Out-Null
$server = Join-Path $ImageRoot 'stable-diffusion-cpp/sd-server.exe'
$model = Join-Path $ImageRoot 'models/sd-v1-5-Q8_0.gguf'
if (!(Test-Path $server) -or !(Test-Path $model)) { throw 'Stable Diffusion executable or model not found. Specify -ImageRoot.' }
if (Test-Port 11434) {
    Get-Command ollama -ErrorAction Stop | Out-Null
    & ollama stop llama3.2:1b
    if ($LASTEXITCODE -ne 0) { throw 'Could not unload Ollama model.' }
}
$passwordLine = Get-Content (Join-Path $Compose '.env') | Where-Object { $_ -match '^IMAGE_DB_PASSWORD=' } | Select-Object -First 1
if (!$passwordLine -or !($passwordLine.Substring('IMAGE_DB_PASSWORD='.Length).Trim())) { throw 'Configure IMAGE_DB_PASSWORD in deployment/docker/.env first.' }
$rabbitLine = Get-Content (Join-Path $Compose '.env') | Where-Object { $_ -match '^RABBITMQ_PASSWORD=' } | Select-Object -First 1
if (!$rabbitLine -or !($rabbitLine.Substring('RABBITMQ_PASSWORD='.Length).Trim())) { throw 'Configure RABBITMQ_PASSWORD in deployment/docker/.env first.' }
Build-Java 'api-gateway'
Build-Java 'image-service'
$previousFrontendMode = $env:VITE_AI_STUDIO_MODE
$env:VITE_AI_STUDIO_MODE = 'image'
try { Build-Frontend } finally { $env:VITE_AI_STUDIO_MODE = $previousFrontendMode }
Start-Infra
Push-Location $Compose
try {
    & docker compose --profile messaging up -d --wait rabbitmq
    if ($LASTEXITCODE -ne 0) { throw 'RabbitMQ startup failed.' }
    & docker compose --profile messaging up -d --wait valkey
    if ($LASTEXITCODE -ne 0) { Write-Warning 'Optional Valkey unavailable; image reads fall back to PostgreSQL.' }
    & docker compose exec -T postgres sh /opt/ai-studio/ensure-image-db.sh
    if ($LASTEXITCODE -ne 0) { throw 'Image database provisioning failed.' }
} finally { Pop-Location }
$tiling = if ($LowMemory) { ' --vae-tiling' } else { '' }
Start-Owned 'stable-diffusion' (Split-Path $server) ('"{0}" -m "{1}" --listen-ip 127.0.0.1 --listen-port 7860 --weight-residency-ttl -1 --weight-staging-ttl -1 --max-pending-jobs 1 -W 512 -H 512 --steps 20 --backend diffusion=vulkan0,te=cpu,vae=cpu --sampling-method euler_a --seed -1{2}' -f $server,$model,$tiling)
Wait-Http 'http://127.0.0.1:7860/sdcpp/v1/capabilities' -Name 'stable-diffusion'
Start-Java 'api-gateway' 8095 256
Start-Frontend
$env:IMAGE_DB_PASSWORD = $passwordLine.Substring('IMAGE_DB_PASSWORD='.Length).Trim()
$env:RABBITMQ_PASSWORD = $rabbitLine.Substring('RABBITMQ_PASSWORD='.Length).Trim()
$previousCache = $env:AI_IMAGE_CACHE_ENABLED
$env:AI_IMAGE_CACHE_ENABLED = 'true'
$previousMemoryGuard = $env:AI_IMAGE_MEMORY_GUARD
$env:AI_IMAGE_MEMORY_GUARD = 'true'
try { Start-Java 'image-service' 9092 256 }
finally { $env:AI_IMAGE_CACHE_ENABLED = $previousCache; $env:AI_IMAGE_MEMORY_GUARD = $previousMemoryGuard; Remove-Item Env:IMAGE_DB_PASSWORD -ErrorAction SilentlyContinue; Remove-Item Env:RABBITMQ_PASSWORD -ErrorAction SilentlyContinue; Remove-Variable passwordLine,rabbitLine -ErrorAction SilentlyContinue }
