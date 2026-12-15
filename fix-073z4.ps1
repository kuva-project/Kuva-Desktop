# 073z4: two evidence-based fixes, single-line literal replacements only.
# (1) UR country sheet rows: use the PROVEN flag renderer - plain flagOf()
#     emoji in a Text, exactly like the psiphon sheet rows (line 221) and
#     the exit-country card (line 1642), both verified rendering on this
#     machine. FlagBadge is dropped from the row call.
# (2) KuvaVpnService: statsCollector.start() is only called in the XRAY
#     path; the urnet path never starts it -> live speed stays 0 B/s while
#     the 073x3 feeder fills totals. Start it in the urnet path too.
# Idempotent; pure ASCII.

$ErrorActionPreference = "Stop"

# ---------- part 1: DashboardScreen.kt ----------
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073z4: DashboardScreen.kt not found - run from project root" }
$lines = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)

$hasNew = $false; $oldIdx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("leading = flagOf(c.cc)")) { $hasNew = $true; break }
    if ($lines[$i].Contains('leading = "", leadingCc = c.cc,')) { $oldIdx = $i }
}
if ($hasNew) {
    Write-Host "073z4: UR sheet rows already use flagOf - skip"
} elseif ($oldIdx -ge 0) {
    $lines[$oldIdx] = $lines[$oldIdx].Replace('leading = "", leadingCc = c.cc,', "leading = flagOf(c.cc),")
    Write-Host "073z4: UR sheet row $($oldIdx + 1) now renders the same flagOf emoji as the exit card"
} else {
    throw "DIAGNOSTIC: neither old nor new leading line found - send Select-String 'leadingCc' output"
}
[System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))

# ---------- part 2: KuvaVpnService.kt ----------
$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "073z4: KuvaVpnService.kt not found" }
$slines = [System.IO.File]::ReadAllLines((Resolve-Path $s).Path)

$count = 0; $marker = -1
for ($i = 0; $i -lt $slines.Count; $i++) {
    if ($slines[$i].Contains("statsCollector.start()")) { $count++ }
    if ($slines[$i].Contains("PATCH 073x3: live Download/Upload cards")) { $marker = $i }
}
if ($count -ge 2) {
    Write-Host "073z4: statsCollector.start() already present in the urnet path - skip"
} elseif ($marker -ge 0) {
    $out = New-Object System.Collections.Generic.List[string]
    for ($i = 0; $i -lt $marker; $i++) { $out.Add($slines[$i]) }
    $out.Add("        // PATCH 073z4: the urnet path never started the stats collector -")
    $out.Add("        // xray's path did, urnet's did not -> live B/s stayed zero while")
    $out.Add("        // the 073x3 feeder filled totals. Same call as the xray path.")
    $out.Add("        statsCollector.start()")
    for ($i = $marker; $i -lt $slines.Count; $i++) { $out.Add($slines[$i]) }
    [System.IO.File]::WriteAllLines((Resolve-Path $s).Path, $out, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "073z4: statsCollector.start() inserted into the urnet connect path (before line $($marker + 1))"
} else {
    throw "DIAGNOSTIC: 073x3 marker not found in KuvaVpnService.kt - apply kuva_patch_073x3.zip first, then rerun"
}

Write-Host "073z4: ALL DONE - one rebuild covers 073diag + 073x3 + 073z4:"
Write-Host "073z4: .\gradlew.bat --stop ; .\gradlew.bat :composeApp:run"
