$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Get-Command kubectl -ErrorAction Stop | Out-Null
$manifest=Join-Path $root 'deployment/kubernetes/chat'
$rendered=& kubectl kustomize $manifest
if ($LASTEXITCODE -ne 0 -or !$rendered) { throw 'Kustomize render failed.' }
$expected=@('Namespace','ConfigMap','PersistentVolumeClaim','StatefulSet','Deployment','Service')
foreach ($kind in $expected) {
    if (!($rendered -match "^kind: $kind$")) { throw "Missing rendered resource kind: $kind" }
}
$report="PASS: Local Chat Mode Kustomize rendering. Resource kinds: $($expected -join ', '). No cluster changes made."
Write-Host $report
try { $report | Set-Clipboard } catch { Write-Warning 'Clipboard unavailable; copy the report above.' }
