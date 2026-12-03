$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$line=Get-Content (Join-Path $root 'deployment/docker/.env') | Where-Object { $_ -match '^IMAGE_DB_PASSWORD=' } | Select-Object -First 1
if (!$line -or !$line.Substring('IMAGE_DB_PASSWORD='.Length).Trim()) { throw 'Missing local Image Service database password.' }
$previousPassword=$env:IMAGE_TEST_DB_PASSWORD
$previousFlag=$env:AI_IMAGE_INTEGRATION_TEST
Push-Location (Join-Path $root 'backend/image-service')
try {
    $env:IMAGE_TEST_DB_PASSWORD=$line.Substring('IMAGE_DB_PASSWORD='.Length).Trim()
    $env:AI_IMAGE_INTEGRATION_TEST='true'
    & mvn.cmd -B '-Dtest=ImageRepositoryIntegrationTest' test
    if ($LASTEXITCODE -ne 0) { throw 'Image repository integration tests failed.' }
    $report=Get-Content 'target/surefire-reports/com.ai.SpringAiDemo.ImageRepositoryIntegrationTest.txt' -Raw
    Write-Host $report
    try { $report | Set-Clipboard } catch { Write-Warning 'Clipboard unavailable; copy the report above.' }
} finally {
    $env:IMAGE_TEST_DB_PASSWORD=$previousPassword
    $env:AI_IMAGE_INTEGRATION_TEST=$previousFlag
    Remove-Variable line,previousPassword -ErrorAction SilentlyContinue
    Pop-Location
}
