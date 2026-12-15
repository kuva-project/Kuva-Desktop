# 073z6: the UR country picker now uses the SAME bundled CountryFlag the
# exit-ip card uses (res/drawable flag_XX.png, verified beautiful on this
# machine). FlagBadge (drawn/emoji experiments) is dropped from both call
# sites - plain literal replacements, idempotent, no block surgery.
$ErrorActionPreference = "Stop"
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073z6: DashboardScreen.kt not found - run from project root" }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)
$changed = 0
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("FlagBadge(leadingCc, 18.dp)")) {
        $lines[$i] = $lines[$i].Replace("FlagBadge(leadingCc, 18.dp)",
            "com.kuva.vpn.ui.common.CountryFlag(iso = leadingCc, width = 21.dp, height = 15.dp)")
        $changed++
    }
    if ($lines[$i].Contains("FlagBadge(country, 16.dp)")) {
        $lines[$i] = $lines[$i].Replace("FlagBadge(country, 16.dp)",
            "com.kuva.vpn.ui.common.CountryFlag(iso = country, width = 21.dp, height = 15.dp)")
        $changed++
    }
}
if ($changed -eq 0) {
    if (([regex]::Matches(([string]::Join("`n", $lines)), "CountryFlag\(iso = leadingCc")).Count -gt 0) {
        Write-Host "073z6: already applied - nothing to do"; exit 0
    }
    throw "DIAGNOSTIC: neither FlagBadge call site found - send Select-String 'FlagBadge\(' output"
}
[System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z6: $changed call site(s) switched to the bundled CountryFlag (same as exit-ip card)"
Write-Host "073z6: ALL DONE - rebuild: .\gradlew.bat --stop ; .\gradlew.bat :composeApp:run"
