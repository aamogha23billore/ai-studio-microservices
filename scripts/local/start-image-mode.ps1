param([string]$ImageRoot = (Join-Path $HOME 'Desktop/local-image-test'), [switch]$LowMemory)
. "$PSScriptRoot/common.ps1"
Assert-Clean
Get-Command mvn.cmd,npm.cmd,docker -ErrorAction Stop | Out-Null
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
Start-Infra
Push-Location $Compose
try {
    & docker compose exec -T postgres sh /opt/ai-studio/ensure-image-db.sh
    if ($LASTEXITCODE -ne 0) { throw 'Image database provisioning failed.' }
} finally { Pop-Location }
$tiling = if ($LowMemory) { ' --vae-tiling' } else { '' }
Start-Owned 'stable-diffusion' (Split-Path $server) ('"{0}" -m "{1}" --listen-ip 127.0.0.1 --listen-port 7860 --weight-residency-ttl 60 --weight-staging-ttl 30 --max-pending-jobs 1 -W 512 -H 512 --steps 20 --backend diffusion=vulkan0,te=cpu,vae=cpu --sampling-method euler_a --seed -1{2}' -f $server,$model,$tiling)
Wait-Port 7860
Start-Java 'api-gateway' 8095 256
$env:IMAGE_DB_PASSWORD = $passwordLine.Substring('IMAGE_DB_PASSWORD='.Length).Trim()
try { Start-Java 'image-service' 9092 256 }
finally { Remove-Item Env:IMAGE_DB_PASSWORD -ErrorAction SilentlyContinue; Remove-Variable passwordLine -ErrorAction SilentlyContinue }
Start-Frontend
