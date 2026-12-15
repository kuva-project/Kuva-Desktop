# PATCH 073m - wire the exit-country picker through to the core
# Two broken links found: (1) UrnetCoreManager.start passed the location
# JSON to the WRONG flag (-country is the mobile network code; the SDK
# wants -location, which main.go already parses at line 97/140).
# (2) KuvaVpnService.startUrnetsRelayVpn called urnet.start() without any
# location - the settings value urnet_country ("TR" etc) was stored by the
# UI but never sent. locationForCountry() (already present) resolves the
# country code to the -location JSON from the countries.json cache.

$ErrorActionPreference = "Stop"

# ---- edit 1: manager flag name ----
$m = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $m)
if (($lines -join "`n").Contains('PATCH 073m')) {
    Write-Host "073m: manager already patched"
} else {
    $idx = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains('"-country"') -and $lines[$i].Contains('locationJson')) { $idx = $i; break }
    }
    if ($idx -lt 0) { throw "DIAGNOSTIC: manager -country line not found" }
    $indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value
    $new = @(
        "$indent// PATCH 073m: the location JSON rides the -location flag",
        "$indent// (-country is the MOBILE network code - the old wiring never worked).",
        "$indent" + 'if (!locationJson.isNullOrBlank()) args.addAll(listOf("-location", locationJson))'
    )
    $lines.RemoveAt($idx)
    $lines.InsertRange($idx, [System.Collections.Generic.List[string]]$new)
    Set-Content -Path $m -Value $lines -Encoding UTF8
    Write-Host "073m: manager flag -country -> -location"
}

# ---- edit 2: service passes the picked country ----
$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "DIAGNOSTIC: $s missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $s)
if (($lines -join "`n").Contains('PATCH 073m')) {
    Write-Host "073m: service already patched"
} else {
    $idx = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains('urnet.start(') -and $lines[$i].Contains('relayPort')) { $idx = $i; break }
    }
    if ($idx -lt 0) { throw "DIAGNOSTIC: urnet.start( relayPort ) line not found" }
    $indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value
    $new = @(
        "$indent// PATCH 073m: send the picked exit country (urnet_country) to the",
        "$indent// core via -location; null/blank = best available (UI default).",
        "$indent" + 'val locJson = urnet.locationForCountry(android.content.Context(), s.urnetCountry)',
        "$indent" + 'com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "[urnet] exit country: " + s.urnetCountry.ifBlank { "auto" })',
        "$indent" + 'if (!urnet.start(android.content.Context(), relayPort, locJson)) {'
    )
    $lines.RemoveAt($idx)
    $lines.InsertRange($idx, [System.Collections.Generic.List[string]]$new)
    Set-Content -Path $s -Value $lines -Encoding UTF8
    Write-Host "073m: service passes urnetCountry location JSON"
}
