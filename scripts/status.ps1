. "$PSScriptRoot\common.ps1"
$ports = [ordered]@{Frontend=3000;Gateway=8095;Text=9091;Image=9092;Postgres=5433;Keycloak=8180;Ollama=11434;StableDiffusion=7860}
foreach ($name in $ports.Keys) {
    [PSCustomObject]@{Service=$name;Port=$ports[$name];Listening=(Test-Port $ports[$name])}
}
Write-Host ('FreeRAM_GB: ' + [math]::Round((Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory / 1MB,2))
