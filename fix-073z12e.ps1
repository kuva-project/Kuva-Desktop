# 073z12e: repair the 073z12/c/d diag line. PREVIOUS BUGS (all mine):
# z12 injected an unquoted path -> PS parser error -> whole spawn died;
# z12c anchors lacked the Kotlin \$ escapes -> not found; z12d used bash
# quoting ('"'"') which is invalid PowerShell. THIS script uses correct PS
# '' escaping only, replaces the span between 'catch { \$v6 = 0;' and the
# '# 073z12' marker with a pipe-capture catch, and extends the FAILED log
# with swout so the reason is visible in the run console / xray.log.
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z12e: file not found" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)

if (-not $raw.Contains('073z12')) { throw "073z12e: no 073z12 diag present to repair" }

$start = 'catch { \$v6 = 0;'
$endMark = '# 073z12'
$i = $raw.IndexOf($start)
$j = $raw.IndexOf($endMark)
if ($i -lt 0 -or $j -lt 0 -or $j -lt $i) { throw "073z12e: anchors not found (i=$i j=$j)" }
# PS single-quoted literal: inner single quotes are doubled ('')
$clean = 'catch { \$v6 = 0; Write-Output (''V6ERR|'' + \$_.Exception.Message) } '
$raw = $raw.Remove($i, $j + $endMark.Length - $i).Insert($i, $clean)

$logOld = 'else "disable FAILED"}'
$logNew = 'else "disable FAILED [" + swout.take(200).trim() + "]"}'
if (-not $raw.Contains($logOld)) { throw "073z12e: log anchor not found" }
$raw = $raw.Replace($logOld, $logNew)

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z12e: catch repaired (pipe capture, PS-safe quoting)"
Write-Host "073z12e: rebuild - .\gradlew.bat :composeApp:run"
Write-Host "073z12e: connect, then:"
Write-Host '073z12e: Get-Content "$env:USERPROFILE\.kuva-vpn\cache\logs\xray.log" | Select-String "IPv6 on" | Select-Object -Last 2'
