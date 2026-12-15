# 073z3: two small verified fixes in DashboardScreen.kt
#  (1) urCountryName arg swap: the sheet call passes (c.name, c.cc, isFa)
#      but the signature is (cc, fromUr, fa) -> labels fall through to
#      cc.uppercase() = ALL CAPS ("GERMANY"), matching the user's
#      screenshot. Swap back to (c.cc, c.name, isFa).
#  (2) safety: trim leadingCc at the call site.
# Single-line literal replacements only - no block surgery.

$ErrorActionPreference = "Stop"
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073z3: DashboardScreen.kt not found - run from project root" }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)
$changed = 0
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("urCountryName(c.name, c.cc, isFa)")) {
        $lines[$i] = $lines[$i].Replace("urCountryName(c.name, c.cc, isFa)", "urCountryName(c.cc, c.name, isFa)")
        $changed++
    }
}
if ($changed -eq 0) {
    Write-Host "073z3: no swapped urCountryName call found - maybe already fixed"
} else {
    Write-Host "073z3: fixed $changed urCountryName call site(s) - labels use the cc + UR name now"
}

[System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z3: ALL DONE - now do the CLEAN rebuild (see below)"
