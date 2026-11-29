. "$PSScriptRoot/common.ps1"
$ports = [ordered]@{Frontend=3000;PostgreSQL=5433;StableDiffusion=7860;Gateway=8095;Keycloak=8180;TextService=9091;ImageService=9092;Ollama=11434}
$result = & {
    foreach ($item in $ports.GetEnumerator()) {
        [PSCustomObject]@{Service=$item.Key;Port=$item.Value;Listening=(Test-Port $item.Value)}
    }
} | Format-Table -AutoSize | Out-String
$result += "FreeRAM_GB: " + [math]::Round((Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory / 1MB,2)
$result
