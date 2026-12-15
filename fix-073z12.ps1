# 073z12 DIAG: the 062 spawn's Disable-NetAdapterBinding fails silently
# (catch swallows the reason, $v6=0). The SAME command from the user's
# admin terminal returns DISABLE OK, and the same child successfully sets
# DNS - so the child IS elevated. Capture the real exception text into
# v6err.txt so we can see why only this one cmdlet fails in-spawn.
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z12: file not found" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)

if ($raw.Contains('073z12')) {
    Write-Host "073z12: already applied - nothing to do"
    exit 0
}

$old = 'catch { \$v6 = 0 }'
$new = 'catch { \$v6 = 0; \$_.Exception.Message | Out-File (\"\$env:USERPROFILE\.kuva-vpn\cache\logs\v6err.txt\") -Append } # 073z12'
if (-not $raw.Contains($old)) { throw "073z12: catch fragment not found - line shape changed" }
$raw = $raw.Replace($old, $new)

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z12: disable-failure reason now captured to v6err.txt"
Write-Host "073z12: rebuild - .\gradlew.bat :composeApp:run"
Write-Host "073z12: after connecting, send:"
Write-Host '073z12: Get-Content "$env:USERPROFILE\.kuva-vpn\cache\logs\v6err.txt"'
