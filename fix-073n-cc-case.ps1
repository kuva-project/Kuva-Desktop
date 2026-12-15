# PATCH 073n - exit-country match was case-sensitive: UI stores "TR",
# the -locations cache stores "tr" (locations.go lowercases) ->
# locationForCountry never matched -> locJson null -> best-available
# (US). Compare lowercased + trimmed.

$ErrorActionPreference = "Stop"

$m = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $m)

if (($lines -join "`n").Contains('PATCH 073n')) {
    Write-Host "073n: already applied - skipping"
    return
}

$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains('fun locationForCountry') -and $lines[$i].Contains('=')) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: locationForCountry one-liner not found" }
$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value

$new = @(
    "$indent// PATCH 073n: UI stores ""TR"" (ISO-2 upper) but the -locations cache",
    "$indent// stores ""tr"" (lowercased in locations.go) - the exact == never matched,",
    "$indent// locJson stayed null and the core always fell back to best-available (US).",
    "$indent" + 'fun locationForCountry(context: Context, cc: String): String? {',
    "$indent    val want = cc.trim().lowercase()",
    "$indent    if (want.isBlank()) return null",
    "$indent    val hit = cachedCountries(context)?.firstOrNull { it.cc == want }",
    "$indent    return hit?.loc",
    "$indent}"
)
$lines.RemoveAt($idx)
$lines.InsertRange($idx, [System.Collections.Generic.List[string]]$new)
Set-Content -Path $m -Value $lines -Encoding UTF8
Write-Host "073n: country match is now case-insensitive (TR/tr)"
