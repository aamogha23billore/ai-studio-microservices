$ErrorActionPreference='Stop'
. "$PSScriptRoot/common.ps1"
Get-Command kubectl,ollama -ErrorAction Stop | Out-Null
Assert-Clean
$context=& kubectl config current-context
if ($LASTEXITCODE -ne 0 -or $context -ne 'docker-desktop') { throw 'Select the local docker-desktop context first.' }
if (Test-Port 8180) { throw 'Port 8180 is occupied. Stop Compose before Kubernetes startup.' }
$manifest=Join-Path $Root 'deployment/kubernetes/chat'
$k=@('--context','docker-desktop','-n','ai-studio-chat')
function Invoke-Kube {
    & kubectl @k @args
    if ($LASTEXITCODE -ne 0) { throw 'Kubernetes operation failed. Inspect pod status and events.' }
}
Invoke-Kube apply -f (Join-Path $manifest 'namespace.yaml')
$existing=& kubectl @k get secret ai-studio-secrets --ignore-not-found -o name
if ($LASTEXITCODE -ne 0) { throw 'Secret lookup failed.' }
if (!$existing) {
    $pvc=& kubectl @k get pvc postgres-data --ignore-not-found -o name
    if ($LASTEXITCODE -ne 0) { throw 'PVC lookup failed.' }
    if ($pvc) { throw 'Existing database PVC without its credentials. Restore the original secret; do not generate new credentials.' }
    $secretFile=Join-Path $State 'kubernetes-chat.env'
    if (!(Test-Path $secretFile)) {
        $lines=@('POSTGRES_PASSWORD','KEYCLOAK_DB_PASSWORD','CHAT_DB_PASSWORD','KEYCLOAK_ADMIN_PASSWORD') | ForEach-Object { $_+'='+[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N') }
        [System.IO.File]::WriteAllLines($secretFile,[string[]]$lines,[System.Text.Encoding]::ASCII)
    }
    Invoke-Kube create secret generic ai-studio-secrets "--from-env-file=$secretFile"
}
if (!(Test-Port 11434)) { Start-Owned 'ollama' $Root 'ollama serve' }
Wait-Http 'http://localhost:11434/api/tags'
Invoke-Kube apply -k $manifest
Invoke-Kube rollout status statefulset/postgres --timeout=300s
foreach ($name in @('keycloak','api-gateway','ai-text-service','frontend')) {
    Invoke-Kube rollout status "deployment/$name" --timeout=300s
}
$phase=& kubectl @k get pvc postgres-data -o 'jsonpath={.status.phase}'
if ($LASTEXITCODE -ne 0 -or $phase -ne 'Bound') { throw 'PostgreSQL PVC is not Bound.' }
& kubectl @k exec postgres-0 -- psql -U ai_admin -d ai_chat -tAc "SELECT extname FROM pg_extension WHERE extname='vector'"
if ($LASTEXITCODE -ne 0) { throw 'Database extension query failed.' }
& kubectl @k exec deploy/frontend -- node -e "Promise.all([fetch('http://api-gateway:8095/actuator/health'),fetch('http://keycloak:8080/realms/ai-studio/.well-known/openid-configuration'),fetch('http://host.docker.internal:11434/api/tags')]).then(rs=>{if(rs.some(r=>!r.ok))process.exit(1);console.log('PASS: gateway, Keycloak and Ollama connectivity')}).catch(()=>process.exit(1))"
if ($LASTEXITCODE -ne 0) { throw 'Internal connectivity or authentication check failed.' }
& kubectl @k exec deploy/frontend -- node -e "fetch('http://api-gateway:8095/api/conversations').then(r=>{if(r.status!==401)process.exit(1);console.log('PASS: anonymous requests rejected')}).catch(()=>process.exit(1))"
if ($LASTEXITCODE -ne 0) { throw 'Internal connectivity or authentication check failed.' }
Start-Owned 'k8s-keycloak-forward' $Root 'kubectl --context docker-desktop -n ai-studio-chat port-forward svc/keycloak 8180:8080 --address 127.0.0.1'
Wait-Http 'http://localhost:8180/realms/ai-studio/.well-known/openid-configuration' -Name 'k8s-keycloak-forward'
Start-Owned 'k8s-frontend-forward' $Root 'kubectl --context docker-desktop -n ai-studio-chat port-forward svc/frontend 3000:3000 --address 127.0.0.1'
Wait-Http 'http://localhost:3000' -Name 'k8s-frontend-forward'
Invoke-Kube get 'pods,pvc,svc'
Write-Host 'PASS: Kubernetes Chat Mode startup, bound storage, pod readiness and internal connectivity. Open http://localhost:3000.'
