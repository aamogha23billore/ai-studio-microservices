$ErrorActionPreference='Stop'
. "$PSScriptRoot/common.ps1"
if (!(Test-DockerReady)) { throw 'Start Docker Desktop first.' }
$line=Get-Content (Join-Path $Compose '.env') | Where-Object { $_ -match '^IMAGE_DB_PASSWORD=' } | Select-Object -First 1
if (!$line -or !$line.Substring('IMAGE_DB_PASSWORD='.Length).Trim()) { throw 'Missing IMAGE_DB_PASSWORD.' }
$oldPassword=$env:IMAGE_TEST_DB_PASSWORD
$oldFlag=$env:AI_CACHE_INTEGRATION_TEST
Push-Location $Compose
try {
    & docker compose --profile messaging up -d --wait postgres valkey
    if ($LASTEXITCODE -ne 0) { throw 'Cache test infrastructure startup failed.' }
    & docker compose exec -T postgres sh /opt/ai-studio/ensure-image-db.sh
    if ($LASTEXITCODE -ne 0) { throw 'Image database setup failed.' }
    $env:IMAGE_TEST_DB_PASSWORD=$line.Substring('IMAGE_DB_PASSWORD='.Length).Trim()
    $env:AI_CACHE_INTEGRATION_TEST='true'
    Push-Location (Join-Path $Root 'backend/image-service')
    try {
        & mvn.cmd -B '-Dtest=ImageCacheIntegrationTest' test
        if ($LASTEXITCODE -ne 0) { throw 'Cache integration tests failed.' }
        $report=Get-Content 'target/surefire-reports/com.ai.SpringAiDemo.ImageCacheIntegrationTest.txt' -Raw
        if ($report -notmatch 'Tests run: 7, Failures: 0, Errors: 0, Skipped: 0') { throw 'Expected seven executed passing tests.' }
        Write-Host $report
        try { $report | Set-Clipboard } catch { Write-Warning 'Clipboard unavailable.' }
    } finally { Pop-Location }
} finally {
    $env:IMAGE_TEST_DB_PASSWORD=$oldPassword
    $env:AI_CACHE_INTEGRATION_TEST=$oldFlag
    Pop-Location
}
