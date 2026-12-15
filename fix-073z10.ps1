# 073z10 DIAG: leave IPv6 ON for one session (skip ms_tcpip6 disable) to
# test whether v6-capable providers are why desktop connects fewer providers
# than the phone. Fully reversible: same script applied twice = no-op, and
# the restore path (Enable-NetAdapterBinding) stays untouched - enabling an
# already-enabled binding is a harmless no-op.
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z10: file not found: $f" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)

if ($raw.Contains('073z10')) {
    Write-Host "073z10: already applied - nothing to do"
    Write-Host "073z10: to REVERT, git checkout this file (or re-apply 062 patch source)"
    exit 0
}

# 1) skip the actual disable: replace the try/catch around
#    Disable-NetAdapterBinding with a plain "$v6 = 1"
$disable = 'try { Disable-NetAdapterBinding -Name \$alias -ComponentID ms_tcpip6 -ErrorAction Stop; \$v6 = 1 } catch { \$v6 = 0 }'
$skip    = '\$v6 = 1; # 073z10 DIAG: ms_tcpip6 disable SKIPPED for provider test'
if (-not $raw.Contains($disable)) { throw "073z10: disable expression not found - line shape changed" }
$raw = $raw.Replace($disable, $skip)

# 2) make the session log say the truth
$logOld = '"disabled for session (053-q, 062)"'
$logNew = '"073z10 DIAG: v6 left ON (not disabled)"'
if (-not $raw.Contains($logOld)) { throw "073z10: log string not found" }
$raw = $raw.Replace($logOld, $logNew)

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z10: IPv6 disable SKIPPED for this build (DIAG)"
Write-Host "073z10: rebuild app only - .\gradlew.bat :composeApp:run"
Write-Host "073z10: connect AUTO, wait 4 min, then:"
Write-Host '073z10: Get-Content "$env:USERPROFILE\.kuva-vpn\cache\logs\xray.log" | Select-String prov | Select-Object -Last 12'
