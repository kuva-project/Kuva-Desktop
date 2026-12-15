# 073z12c: repair the 073z12 diag capture. The injected Out-File path
# ($env:USERPROFILE\.kuva-vpn\...) reached PowerShell UNQUOTED -> PS 5.1
# parser error -> the WHOLE 062 spawn died (log: "DNS swap skipped rc=1").
# Fix: index-based replace of everything between the catch head and the
# 073z12 marker with a Join-Path form (no quotes, no backslash games).
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z12c: file not found" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)

if (-not $raw.Contains('073z12')) { throw "073z12c: 073z12 diag not present" }

$i = $raw.IndexOf('catch { $v6 = 0; $_.Exception.Message | Out-File')
$j = $raw.IndexOf('# 073z12')
if ($i -lt 0 -or $j -lt 0 -or $j -lt $i) { throw "073z12c: anchors not found (i=$i j=$j)" }

# NOTE: single-quoted PS literal -> doubled '' for the inner single quotes;
# backslashes are doubled because the TARGET is a Kotlin string literal.
$new = 'catch { $v6 = 0; try { $_.Exception.Message | Out-File (Join-Path $env:USERPROFILE ''.kuva-vpn\\cache\\logs\\v6err.txt'') -Append } catch { } } # 073z12c'
$raw = $raw.Remove($i, $j - $i).Insert($i, $new)

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z12c: capture rewritten with Join-Path (spawn-safe)"
Write-Host "073z12c: rebuild - .\gradlew.bat :composeApp:run"
Write-Host "073z12c: connect, wait for the disable attempt, then:"
Write-Host '073z12c: Get-Content "$env:USERPROFILE\.kuva-vpn\cache\logs\v6err.txt"'
