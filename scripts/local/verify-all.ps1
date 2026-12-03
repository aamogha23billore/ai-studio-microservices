param([ValidateSet('Image','Chat')][string]$Mode='Image')
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $root
$results=New-Object 'System.Collections.Generic.List[object]'
function Check([string]$Name,[scriptblock]$Action) {
    try {
        $detail=& $Action
        $results.Add([pscustomobject]@{Check=$Name;Result='PASS';Detail=($detail -join ' ')})
    } catch {
        $results.Add([pscustomobject]@{Check=$Name;Result='FAIL';Detail=$_.Exception.Message})
    }
}
function Sql([string]$Query) {
    $value=& docker exec ai-studio-postgres-1 psql -U ai_admin -d ai_image -v ON_ERROR_STOP=1 -Atc $Query
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL query failed' }
    return $value
}
function Expect-Http([string]$Url,[int]$Code) {
    try { $actual=[int](Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 10).StatusCode }
    catch { if (!$_.Exception.Response) { throw }; $actual=[int]$_.Exception.Response.StatusCode }
    if ($actual -ne $Code) { throw "Expected HTTP $Code, got $actual" }
    return "HTTP $actual"
}
try {
    Check 'Frontend' { Expect-Http 'http://localhost:3000/' 200 }
    Check 'Gateway health' {
        $health=Invoke-RestMethod http://localhost:8095/actuator/health -TimeoutSec 10
        if ($health.status -ne 'UP') { throw 'Gateway not UP' }; 'UP'
    }
    Check 'Keycloak discovery' { Expect-Http 'http://localhost:8180/realms/ai-studio/.well-known/openid-configuration' 200 }
    Check 'Authentication required via frontend proxy' { Expect-Http 'http://localhost:3000/api/images/jobs/active' 401 }
    if ($Mode -eq 'Image') {
        Check 'Native inference API' { Expect-Http 'http://127.0.0.1:7860/sdcpp/v1/capabilities' 200 }
        Check 'Memory guard' {
            if (!(Select-String -Path '.local-run/image-service.log' -Pattern 'Image memory guard enabled=true' -Quiet)) { throw 'Enabled memory guard not found in log' }; 'Enabled'
        }
        Check 'Job and outbox integrity' {
            $missing=Sql "SELECT count(*) FROM image_jobs j LEFT JOIN image_job_outbox o ON o.job_id=j.id WHERE o.job_id IS NULL"
            if ([int]$missing -ne 0) { throw "$missing jobs missing outbox" }; 'No missing outbox rows'
        }
        Check 'Retry lineage integrity' {
            $bad=Sql "SELECT count(*) FROM image_jobs c JOIN image_jobs p ON p.id=c.retry_of WHERE c.owner_id<>p.owner_id OR p.status<>'failed' OR c.retry_depth<>p.retry_depth+1"
            if ([int]$bad -ne 0) { throw "$bad inconsistent retries" }; 'Valid retry lineage'
        }
        Check 'Single active job' {
            $n=Sql "SELECT count(*) FROM image_jobs WHERE status IN ('queued','generating')"
            if ([int]$n -gt 1) { throw "$n active jobs" }; "$n active"
        }
        Check 'Valkey cache' {
            $pong=& docker exec ai-studio-valkey-1 valkey-cli ping
            if ($LASTEXITCODE -ne 0 -or ($pong -join '').Trim() -ne 'PONG') { throw 'Optional cache unavailable; database fallback remains available' }
            'PONG'
        }
        Check 'RabbitMQ consumer' {
            $lines=& docker exec ai-studio-rabbitmq-1 rabbitmqctl -q list_queues -p ai_studio name messages_ready messages_unacknowledged consumers
            if ($LASTEXITCODE -ne 0) { throw 'RabbitMQ query failed' }
            $line=$lines | Where-Object { $_ -match '^ai\.image\.generate\s+' } | Select-Object -First 1
            if (!$line -or ($line -split '\s+')[-1] -ne '1') { throw 'Expected one generation consumer' }
            $line
        }
        Write-Host ('Saved images: '+(Sql 'SELECT count(*) FROM generated_images'))
        Write-Host ('Job counts: '+((Sql 'SELECT status,count(*) FROM image_jobs GROUP BY status ORDER BY status') -join ', '))
    } else {
        Check 'Ollama API' { Expect-Http 'http://localhost:11434/api/tags' 200 }
        Check 'Text service listening' {
            if (!(Get-NetTCPConnection -LocalPort 9091 -State Listen -ErrorAction SilentlyContinue)) { throw 'Text service port not listening' }; '9091'
        }
    }
    $memory=Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory
    $report= "AI Studio local verification ($Mode)`n"+($results | Format-Table -AutoSize | Out-String)+
        "Available RAM: $($memory.AvailableMBytes) MiB; Commit: $($memory.PercentCommittedBytesInUse)%`n"+
        "Passed: $(@($results | Where-Object Result -eq 'PASS').Count)/$($results.Count)`n"+
        "Read-only checks; authenticated UI behavior and duplicate retry API calls are not tested."
    Write-Host $report
    try { $report | Set-Clipboard } catch { Write-Warning 'Clipboard unavailable; copy the report above.' }
    if (@($results | Where-Object Result -eq 'FAIL').Count -gt 0) { exit 1 }
} finally { Pop-Location }
