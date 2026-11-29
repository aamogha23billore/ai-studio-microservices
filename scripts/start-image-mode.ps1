param([string]$ModelRoot = "$HOME\Desktop\local-image-test")
. "$PSScriptRoot\common.ps1"
Stop-Tracked
Assert-PortsFree
$exe = Join-Path $ModelRoot 'stable-diffusion-cpp\sd-server.exe'
$model = Join-Path $ModelRoot 'models\sd-v1-5-Q4_0.gguf'
if (-not (Test-Path $exe) -or -not (Test-Path $model)) { throw 'Stable Diffusion executable or model missing.' }
if (Test-Port 11434) { & ollama stop llama3.2:1b; if ($LASTEXITCODE -ne 0) { throw 'Could not unload Ollama model.' } }
Start-Infrastructure
Start-Tracked 'stable-diffusion' $exe @('-m',('"{0}"' -f $model),'--listen-ip','127.0.0.1','--listen-port','7860','--weight-residency-ttl','60','--weight-staging-ttl','30','--max-pending-jobs','1','-W','256','-H','256','--steps','10') $ModelRoot
Wait-Ready { Test-Port 7860 } 'Stable Diffusion'
Start-Java 'image-service' 256 9092
Start-Java 'api-gateway' 256 8095
Start-Frontend
Write-Host 'Image mode ready: http://localhost:3000 (Chat and Recipe Lab are offline).'
