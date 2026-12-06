$ErrorActionPreference='Stop'
$name='ai-studio-lru-test-'+[guid]::NewGuid().ToString('N')
function Invoke-Valkey {
    $output=& docker exec $name valkey-cli --raw @args
    if ($LASTEXITCODE -ne 0) { throw 'Valkey command failed.' }
    $output
}
try {
    & docker run -d --name $name --network none --memory 128m --cpus 0.5 valkey:8.1-alpine valkey-server --appendonly no --maxmemory 8mb --maxmemory-policy allkeys-lru
    if ($LASTEXITCODE -ne 0) { throw 'Isolated Valkey startup failed.' }
    $ready=$false
    for ($i=0;$i -lt 30;$i++) {
        $pong=& docker exec $name valkey-cli ping 2>$null
        if ($LASTEXITCODE -eq 0 -and $pong -eq 'PONG') { $ready=$true; break }
        Start-Sleep -Seconds 1
    }
    if (!$ready) { throw 'Valkey readiness timeout.' }
    $policy=Invoke-Valkey CONFIG GET maxmemory-policy
    if ($policy[-1] -ne 'allkeys-lru') { throw 'Unexpected eviction policy.' }
    # Use individual SET commands instead of a single Lua script: eviction
    # occurs between commands, not reliably within one script.
    $payload='x'*32768
    $commands=1..600 | ForEach-Object { "SET lru-test:$_ $payload" }
    $commands | & docker exec -i $name valkey-cli | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Cache population failed.' }
    $stats=Invoke-Valkey INFO stats
    $line=$stats | Where-Object { $_ -match '^evicted_keys:' } | Select-Object -First 1
    $evicted=[long](($line -split ':')[1].Trim())
    $remaining=[long](Invoke-Valkey DBSIZE)
    if ($evicted -le 0 -or $remaining -le 0 -or $remaining -ge 600) { throw 'Expected memory-pressure eviction was not observed.' }
    $report="PASS: allkeys-lru policy; inserted=600; evicted=$evicted; remaining=$remaining; isolated container; no application cache modified."
    Write-Host $report
    try { $report | Set-Clipboard } catch { Write-Warning 'Clipboard unavailable.' }
} finally {
    & docker rm -f $name 2>$null | Out-Null
}
