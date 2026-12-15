# 073z12d: repair the 073z12/c diag. TWO fixes:
# (1) 073z12c anchors omitted the backslashes - in the Kotlin file every
#     dollar is \$ (escaped), so 'catch { $v6 = 0;' never matched. This
#     script uses the CORRECT \$ anchors and does an index-based replace
#     between 'catch { \$v6 = 0;' and the '# 073z12' marker.
# (2) the real exception now travels OUT THROUGH THE EXISTING PIPE: the
#     catch emits 'V6ERR|<message>' as an extra output line, and the
#     Kotlin-side "disable FAILED" log is extended with swout - no file
#     paths, no new escaping games.
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z12d: file not found" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)

if (-not $raw.Contains('073z12')) { throw "073z12d: no 073z12 diag present to repair" }

# --- (1) replace the broken injected catch block ---
$start = 'catch { \$v6 = 0;'
$endMark = '# 073z12'
$i = $raw.IndexOf($start)
$j = $raw.IndexOf($endMark)
if ($i -lt 0 -or $j -lt 0 -or $j -lt $i) { throw "073z12d: anchors not found (i=$i j=$j)" }
# the replacement span covers start..end of marker (incl. marker length)
$clean = 'catch { \$v6 = 0; Write-Output ('"'"'V6ERR|'"'"' + \$_.Exception.Message) } '
$raw = $raw.Remove($i, $j + $endMark.Length - $i).Insert($i, $clean)

# --- (2) surface swout in the failure log ---
$logOld = 'else "disable FAILED"}'
$logNew = 'else "disable FAILED [" + swout.take(200).trim() + "]"}'
if (-not $raw.Contains($logOld)) { throw "073z12d: log anchor not found" }
$raw = $raw.Replace($logOld, $logNew)

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z12d: catch repaired (pipe capture, no file paths)"
Write-Host "073z12d: rebuild - .\gradlew.bat :composeApp:run"
Write-Host "073z12d: connect, then send the IPv6 line from the run console"
Write-Host "073z12d: (it will read: IPv6 on 'Wi-Fi' disable FAILED [V6ERR|...reason...])"
