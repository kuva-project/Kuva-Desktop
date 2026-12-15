# PATCH 073p - log the resolved location JSON.
# The admin-spawned core hides its CommandLine from a non-admin terminal,
# so we cannot see whether -location actually reached the spawn. The
# service log line from 073m prints only the country code; if
# locationForCountry returned null (cache/settings chain failure) the core
# silently goes best-available (US). Extend that line with the JSON head.

$ErrorActionPreference = "Stop"

$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "DIAGNOSTIC: $s missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $s)

if (($lines -join "`n").Contains('PATCH 073p')) {
    Write-Host "073p: already applied - skipping"
    return
}

$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains('exit country: "') -and $lines[$i].Contains('CoreLogStore')) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: 073m exit-country log line not found" }
$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value

$new = @(
    "$indent// PATCH 073p: the admin-spawned core hides its CommandLine from a",
    "$indent// non-admin terminal - log the resolved JSON head instead. NULL here",
    "$indent// means the cache/settings chain failed and the core silently goes",
    "$indent// best-available (US).",
    "$indent" + 'com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "[urnet] exit country: " + s.urnetCountry.ifBlank { "auto" } + " json=" + (locJson?.take(64) ?: "NULL"))'
)
$lines.RemoveAt($idx)
$lines.InsertRange($idx, [System.Collections.Generic.List[string]]$new)
Set-Content -Path $s -Value $lines -Encoding UTF8
Write-Host "073p: location JSON head now logged with the exit-country line"
