# 073z10r: REVERT the 073z10 diagnostic - restore the ms_tcpip6 disable
# inside the 062 spawn. The v6-ON test DISPROVED the IPv6 hypothesis
# (providers 5-10, WORSE; plus intermittent "no providers" and dead
# traffic = the exact v6 unpin symptoms 073s documented). 053-q stays.
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z10r: file not found" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)

if (-not $raw.Contains('073z10')) {
    Write-Host "073z10r: 073z10 not present - nothing to revert"
    exit 0
}

$skip    = '$v6 = 1; # 073z10 DIAG: ms_tcpip6 disable SKIPPED for provider test'
$disable = 'try { Disable-NetAdapterBinding -Name \$alias -ComponentID ms_tcpip6 -ErrorAction Stop; \$v6 = 1 } catch { \$v6 = 0 }'
if (-not $raw.Contains($skip)) { throw "073z10r: skip line not found - shape changed" }
$raw = $raw.Replace($skip, $disable)

$logNew = '"073z10 DIAG: v6 left ON (not disabled)"'
$logOld = '"disabled for session (053-q, 062)"'
if (-not $raw.Contains($logNew)) { throw "073z10r: diag log string not found" }
$raw = $raw.Replace($logNew, $logOld)

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z10r: IPv6 disable RESTORED (053-q back in force)"
Write-Host "073z10r: rebuild - .\gradlew.bat :composeApp:run"
