# 073y: rebuild the providers StageLine label lines with clean ASCII text.
# The em-dash / middle-dot separators were DOUBLE-mojibaked in the file
# (UTF-8 -> cp1252 -> again), so pattern matching failed. This script does
# not pattern-match the mojibake at all: it finds the lines by their ASCII
# anchor "ur_stage_provs) + " and rewrites each line from scratch.
# Pure ASCII script - cannot re-corrupt anything.

$ErrorActionPreference = "Stop"
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073y: DashboardScreen.kt not found - run from project root" }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)
$hits = 0
for ($i = 0; $i -lt $lines.Count; $i++) {
    if (-not $lines[$i].Contains("ur_stage_provs) + ")) { continue }
    $hits++
    # keep the original leading whitespace
    $indent = ""
    foreach ($ch in $lines[$i].ToCharArray()) {
        if ($ch -eq ' ' -or $ch -eq "`t") { $indent += $ch } else { break }
    }
    if ($lines[$i].Contains("evalTxt")) {
        $lines[$i] = $indent + 'stringResource(R.string.ur_stage_provs) + " - $evalTxt + $connTxt"'
    } elseif ($lines[$i].Contains("connTxt")) {
        $lines[$i] = $indent + 'stringResource(R.string.ur_stage_provs) + " - $connTxt"'
    } else {
        throw "DIAGNOSTIC: line $($i+1) matched anchor but neither evalTxt nor connTxt - file untouched"
    }
}
if ($hits -eq 0) { Write-Host "073y: no provider-label lines found - maybe already clean"; exit 0 }

[System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073y: rewrote $hits provider-label line(s) with ASCII separators"
Write-Host "073y: ALL DONE - rebuild with .\gradlew.bat :composeApp:run"
