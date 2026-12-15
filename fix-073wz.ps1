# 073wz: repair the 073wx2 SheetRow leading-flag block on DashboardScreen.kt
# Same disease as the chip and the 073x service gate: the replacement was
# written as ONE physical line starting with "//" -> the ENTIRE flag block
# (if (leadingCc.isNotBlank()) FlagBadge(...) else Text(leading...)) is a
# comment -> country-sheet rows render no flag and fall back to the bare
# two-letter code. Rewrite that one dead line as real multi-line code.
# Pure ASCII script; touches only that one line.

$ErrorActionPreference = "Stop"
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073wz: DashboardScreen.kt not found - run from project root" }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("PATCH 073w: drawn flag when the caller passes") -and
        $lines[$i].Contains("leadingCc.isNotBlank()")) { $idx = $i; break }
}
if ($idx -lt 0) {
    # already split by a previous run? the comment would be on its own line
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].TrimStart().StartsWith("// PATCH 073w: drawn flag when the caller passes")) {
            Write-Host "073wz: SheetRow flag block already split - nothing to do"; exit 0
        }
    }
    throw "DIAGNOSTIC: dead one-line SheetRow flag block not found"
}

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
if ($newLines.Count -lt 8) { throw "DIAGNOSTIC: replacement block split failed" }

$out = New-Object System.Collections.Generic.List[string]
for ($i = 0; $i -lt $idx; $i++) { $out.Add($lines[$i]) }
foreach ($l in $newLines) { $out.Add($l) }
for ($i = $idx + 1; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }

$joined = [string]::Join("`n", $out)
if (([regex]::Matches($joined, [regex]::Escape("FlagBadge(leadingCc, 18.dp)"))).Count -ne 1) {
    throw "DIAGNOSTIC: post-check failed - file untouched"
}

[System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $out, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073wz: dead SheetRow flag line $idx replaced with $($newLines.Count) live lines"
Write-Host "073wz: country-sheet rows now render FlagBadge per row"
Write-Host "073wz: ALL DONE - rebuild with .\gradlew.bat :composeApp:run"
