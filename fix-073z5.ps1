# 073z5: two repairs, both single-purpose and verifiable.
# (1) UrnetCoreManager: the 073diag line is a COMMENT (my repair put the
#     append after "//" -> dead). Replace that whole line with a live,
#     unconditional append so every [ur] ev line reaches the log. This
#     also revives stage logging (073q was a dead merged line all along).
# (2) DashboardScreen: urCountryName(c.name, c.cc, isFa) arg swap
#     (= 073z3, never applied) -> labels come out ALL-CAPS.
$ErrorActionPreference = "Stop"

# ---------- part 1 ----------
$m = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $m)) { throw "073z5: UrnetCoreManager.kt not found" }
$lines = [System.IO.File]::ReadAllLines((Resolve-Path $m).Path)
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("073diag: every ev logged")) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: 073diag line not found in manager" }
# is the append LIVE on this line or inside the comment?
$trim = $lines[$idx].TrimStart()
if ($trim.StartsWith("//")) {
    $out = New-Object System.Collections.Generic.List[string]
    for ($i = 0; $i -lt $idx; $i++) { $out.Add($lines[$i]) }
    $out.Add("                                // 073diag v2: every [ur] ev line logged, unconditionally")
    $out.Add('                                CoreLogStore.append(context, "[ur] " + body)')
    for ($i = $idx + 1; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }
    [System.IO.File]::WriteAllLines((Resolve-Path $m).Path, $out, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "073z5: manager ev logging revived (append was inside a comment - my fault)"
} else {
    Write-Host "073z5: ev append already LIVE - skip"
}

# ---------- part 2 ----------
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073z5: DashboardScreen.kt not found" }
$dl = [System.IO.File]::ReadAllLines((Resolve-Path $d).Path)
$swapped = 0
for ($i = 0; $i -lt $dl.Count; $i++) {
    if ($dl[$i].Contains("urCountryName(c.name, c.cc, isFa)")) {
        $dl[$i] = $dl[$i].Replace("urCountryName(c.name, c.cc, isFa)", "urCountryName(c.cc, c.name, isFa)")
        $swapped++
    }
}
if ($swapped -gt 0) {
    [System.IO.File]::WriteAllLines((Resolve-Path $d).Path, $dl, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "073z5: urCountryName swap fixed at $swapped call site(s) - country names leave ALL-CAPS"
} else {
    Write-Host "073z5: urCountryName already correct - skip"
}

Write-Host "073z5: ALL DONE - rebuild and connect, then send:"
Write-Host '  Get-Content "$env:USERPROFILE\.kuva-vpn\cache\logs\xray.log" | Select-String "ur\] ev" | Select-Object -Last 40'
