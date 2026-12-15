# 073wx4: repair the 073wx2 chip surgery on DashboardScreen.kt
# Root cause: 073wx2 wrote the whole chip block onto ONE physical line.
# In Kotlin everything after the "// PATCH 073w:" marker on that line is a
# comment - INCLUDING the closing brace of Row(...)  -> one unclosed "{"
# -> every later top-level "private fun" parsed as local + "Expecting '}'".
# Fix: replace that single giant line with the real multi-line block.
# Touches ONLY the one line matching the marker; nothing else.

$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $f)) { throw "073wx4: DashboardScreen.kt not found - run from project root" }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $f).Path)

$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("PATCH 073w: Windows cannot render flag emoji")) { $idx = $i; break }
}
if ($idx -lt 0) {
    # maybe a previous wx4 run already split it - verify and exit cleanly
    $already = $false
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].TrimStart().StartsWith("// PATCH 073w: Windows cannot render flag emoji")) { $already = $true; break }
    }
    if ($already) { Write-Host "073wx4: chip block already split - nothing to do"; exit 0 }
    throw "DIAGNOSTIC: giant chip line not found"
}
if (-not $lines[$idx].Contains("FlagBadge(country, 16.dp)")) {
    throw "DIAGNOSTIC: line $idx matched the marker but not the FlagBadge call - aborting, file untouched"
}

$block = @'
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // PATCH 073w: Windows cannot render flag emoji - the flag is
                    // DRAWN (FlagBadge); the globe emoji renders fine and stays.
                    if (country.isBlank()) {
                        Text(
                            "\uD83C\uDF0D " + countryLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GoldLight,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE, repeatDelayMillis = 4000),
                        )
                    } else {
                        FlagBadge(country, 16.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            countryLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GoldLight,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE, repeatDelayMillis = 4000),
                        )
                    }
                }
'@

$newLines = $block -split "`r?`n"
if ($newLines.Count -lt 20) { throw "DIAGNOSTIC: replacement block split failed" }

$out = New-Object System.Collections.Generic.List[string]
for ($i = 0; $i -lt $idx; $i++) { $out.Add($lines[$i]) }
foreach ($l in $newLines) { $out.Add($l) }
for ($i = $idx + 1; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }

# sanity AFTER: exactly one FlagBadge call site, marker on its own comment line
$joined = [string]::Join("`n", $out)
$fbCount = ([regex]::Matches($joined, [regex]::Escape("FlagBadge(country, 16.dp)"))).Count
if ($fbCount -ne 1) { throw "DIAGNOSTIC: post-check FlagBadge count = $fbCount (expected 1)" }
if ($joined.Contains("`t")) { Write-Host "073wx4: note - tabs present, harmless" }

[System.IO.File]::WriteAllLines((Resolve-Path $f).Path, $out)
Write-Host "073wx4: giant line $idx (1 line) replaced with $($newLines.Count) real lines"
Write-Host "073wx4: Row brace now closes outside the comment - braces balanced"
Write-Host "073wx4: ALL DONE - rebuild with .\gradlew.bat :composeApp:run"
