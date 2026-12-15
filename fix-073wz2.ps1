# 073wz2: definitive SheetRow flag repair.
# Previous run printed "already split - nothing to do" because its
# already-split check matched the DEAD one-liner too (a dead line also
# starts with "// PATCH 073w: drawn flag..."). This version classifies
# every "FlagBadge(leadingCc" occurrence as LIVE or DEAD by whether the
# line's trimmed text starts with "//", and fixes what it finds.
# Pure ASCII script.

$ErrorActionPreference = "Stop"
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073wz2: DashboardScreen.kt not found - run from project root" }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)

# --- classify FlagBadge(leadingCc occurrences ---
$deadIdx = -1
$liveCount = 0
for ($i = 0; $i -lt $lines.Count; $i++) {
    if (-not $lines[$i].Contains("FlagBadge(leadingCc")) { continue }
    $trim = $lines[$i].TrimStart()
    if ($trim.StartsWith("//")) { if ($deadIdx -lt 0) { $deadIdx = $i } }
    else { $liveCount++ }
}

if ($liveCount -gt 0) {
    Write-Host "073wz2: SheetRow flag block is LIVE code ($liveCount occurrence(s)) - nothing to fix"
} elseif ($deadIdx -ge 0) {
    Write-Host "073wz2: found DEAD one-liner at line $($deadIdx + 1) - rewriting"
    $block = @'
        // PATCH 073w: drawn flag when the caller passes a country code
        if (leadingCc.isNotBlank()) {
            FlagBadge(leadingCc, 18.dp)
        } else {
            Text(
                leading,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) gold else Color.White.copy(alpha = 0.8f),
            )
        }
'@
    $newLines = $block -split "`r?`n"
    if ($newLines.Count -lt 8) { throw "DIAGNOSTIC: block split failed" }
    $out = New-Object System.Collections.Generic.List[string]
    for ($i = 0; $i -lt $deadIdx; $i++) { $out.Add($lines[$i]) }
    foreach ($l in $newLines) { $out.Add($l) }
    for ($i = $deadIdx + 1; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }
    [System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $out, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "073wz2: dead line $($deadIdx + 1) -> $($newLines.Count) live lines (File written)"
} else {
    Write-Host "073wz2: NO FlagBadge(leadingCc anywhere - the block was never inserted"
    Write-Host "073wz2: DIAGNOSTIC NEEDED - send this excerpt:"
    Write-Host '   Select-String -Path "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt" -Pattern "private fun SheetRow" -Context 0,14'
    exit 1
}

# --- verify the country rows actually pass leadingCc (call sites) ---
$check = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)
$callSites = 0
for ($i = 0; $i -lt $check.Count; $i++) {
    if ($check[$i] -match "leadingCc\s*=" -and -not $check[$i].Contains("leadingCc: String")) { $callSites++ }
}
if ($callSites -gt 0) {
    Write-Host "073wz2: call sites pass leadingCc: $callSites - flags will render in the list"
} else {
    Write-Host "073wz2: WARNING - no call site passes leadingCc; rows have no country to draw"
    Write-Host "073wz2: DIAGNOSTIC NEEDED - send every 'SheetRow(' call site:"
    Write-Host '   Select-String -Path "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt" -Pattern "SheetRow\(" -Context 1,6'
    exit 1
}

Write-Host "073wz2: ALL DONE - rebuild with .\gradlew.bat :composeApp:run"
