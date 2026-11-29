param([string]$ImageRoot = (Join-Path $HOME 'Desktop/local-image-test'))
. "$PSScriptRoot/common.ps1"
Assert-Clean
Get-Command mvn.cmd,npm.cmd,docker -ErrorAction Stop | Out-Null
$server = Join-Path $ImageRoot 'stable-diffusion-cpp/sd-server.exe'
$model = Join-Path $ImageRoot 'models/sd-v1-5-Q4_0.gguf'
if (!(Test-Path $server) -or !(Test-Path $model)) { throw 'Stable Diffusion executable or model not found. Specify -ImageRoot.' }
if (Test-Port 11434) {
    Get-Command ollama -ErrorAction Stop | Out-Null
    & ollama stop llama3.2:1b
    if ($LASTEXITCODE -ne 0) { throw 'Could not unload Ollama model.' }
}
Start-Infra
Start-Owned 'stable-diffusion' (Split-Path $server) ('""{0}" -m "{1}" --listen-ip 127.0.0.1 --listen-port 7860 --weight-residency-ttl 60 --weight-staging-ttl 30 --max-pending-jobs 1 -W 256 -H 256 --steps 10"' -f $server,$model)
Wait-Port 7860
Start-Java 'api-gateway' 8095 256
Start-Java 'image-service' 9092 256
Start-Frontend
