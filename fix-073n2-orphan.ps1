# PATCH 073n2 - remove the orphaned body line left by 073n.
# 073n matched only the FIRST line of the two-line expression body
# ("fun locationForCountry(...) =") and removed just that one; the second
# line ("cachedCountries(context)?.firstOrNull { it.cc == cc }?.loc")
# stayed in the file, now floating outside any function (syntax error at
# UrnetCoreManager.kt:213). This patch deletes that orphan line.

$ErrorActionPreference = "Stop"

$m = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $m)

$orphan = 'cachedCountries(context)?.firstOrNull { it.cc == cc }?.loc'
$found = 0
for ($i = $lines.Count - 1; $i -ge 0; $i--) {
    if ($lines[$i].Trim() -eq $orphan) {
        # the NEW body uses "== want" - only the old "== cc" line is the orphan
        $lines.RemoveAt($i)
        $found++
    }
}
if ($found -eq 0) { throw "DIAGNOSTIC: orphan body line not found (already clean?)" }

Set-Content -Path $m -Value $lines -Encoding UTF8
Write-Host "073n2: removed $found orphan body line(s) - compile should pass"
