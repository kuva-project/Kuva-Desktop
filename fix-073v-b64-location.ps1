# PATCH 073v - base64 location transport. VERDICT from 073u log: the raw
# flag arrives WITHOUT quotes ({connect_location_id:{location_id:...}}) -
# Java ProcessBuilder on Windows mangles arguments containing quotes (the
# child C runtime eats them), json.Unmarshal fails, parseLocation silently
# falls back to best-available, and the strict wrapper never activates.
# Fix: the app sends the location JSON base64-encoded via the new
# -location-b64 flag (no quotes/special chars survive any quoting), the core
# decodes it before parseLocation. -location stays for manual tests.

$ErrorActionPreference = "Stop"

# ---------- Go side: urnet/main.go ----------
$m = "urnet\main.go"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $m)
if (($lines -join "`n").Contains("PATCH 073v")) {
    Write-Host "073v: main.go already patched"
} else {
    $open = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Trim() -eq "import (") { $open = $i; break }
    }
    if ($open -lt 0) { throw "DIAGNOSTIC: import block not found in main.go" }
    $hasB64 = $false
    foreach ($l in $lines) { if ($l.Contains("encoding/base64")) { $hasB64 = $true } }
    if (-not $hasB64) { $lines.Insert($open + 1, "`t`"encoding/base64`"") }

    $i1 = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains('location := flag.String("location"')) { $i1 = $i; break }
    }
    if ($i1 -lt 0) { throw "DIAGNOSTIC: -location flag not found" }
    $indent1 = [regex]::Match($lines[$i1], "^(\s*)").Groups[1].Value
    $flagInsert = [System.Collections.Generic.List[string]]@(
        "$indent1" + 'locationB64 := flag.String("location-b64", "",',
        "$indent1`t`"base64-encoded location JSON (patch 073v: survives Windows arg quoting)`")"
    )
    $lines.InsertRange($i1 + 1, $flagInsert)

    $i2 = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Trim() -eq "flag.Parse()") { $i2 = $i; break }
    }
    if ($i2 -lt 0) { throw "DIAGNOSTIC: flag.Parse() not found" }
    $indent2 = [regex]::Match($lines[$i2], "^(\s*)").Groups[1].Value
    $decodeInsert = [System.Collections.Generic.List[string]]@(
        "$indent2" + "// PATCH 073v: the app sends the location JSON base64-encoded -",
        "$indent2" + "// ProcessBuilder on Windows mangles quoted args, so raw JSON",
        "$indent2" + "// arrives unquoted and parseLocation silently best-avoids.",
        "$indent2" + "locArg := *location",
        "$indent2" + 'if *locationB64 != "" {',
        "$indent2`t" + "if b, berr := base64.StdEncoding.DecodeString(*locationB64); berr == nil {",
        "$indent2`t`t" + "locArg = string(b)",
        "$indent2`t} else {",
        "$indent2`t`t" + 'line("location-b64 decode error: %v", berr)',
        "$indent2}"
    )
    $lines.InsertRange($i2 + 1, $decodeInsert)

    $i3 = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains("location: *location,")) { $i3 = $i; break }
    }
    if ($i3 -lt 0) { throw "DIAGNOSTIC: 'location: *location,' not found" }
    $lines[$i3] = $lines[$i3].Replace("location: *location,", "location: locArg,")

    Set-Content -Path $m -Value $lines -Encoding UTF8
    Write-Host "073v: main.go -location-b64 added"
}

# ---------- Kotlin side: UrnetCoreManager.kt ----------
$k = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $k)) { throw "DIAGNOSTIC: $k missing" }
$kl = [System.Collections.Generic.List[string]](Get-Content $k)
if (($kl -join "`n").Contains("PATCH 073v")) {
    Write-Host "073v: manager already patched"
    return
}
$ik = -1
for ($i = 0; $i -lt $kl.Count; $i++) {
    if ($kl[$i].Contains('"-location"') -and $kl[$i].Contains("locationJson")) { $ik = $i; break }
}
if ($ik -lt 0) { throw "DIAGNOSTIC: '-location' args line not found in manager" }

# replace ONLY the list args substring - the isNullOrBlank guard and its
# smart cast stay untouched
$old = $kl[$ik]
$oldArgs = 'listOf("-location", locationJson)'
$newArgs = 'listOf("-location-b64", java.util.Base64.getEncoder().encodeToString(locationJson.toByteArray(Charsets.UTF_8)))'
if (-not $old.Contains($oldArgs)) { throw "DIAGNOSTIC: expected 'listOf(`"-location`", locationJson)' not found on line: $old" }
$kl[$ik] = $old.Replace($oldArgs, $newArgs)
$indentK = [regex]::Match($old, "^(\s*)").Groups[1].Value
$kl.Insert($ik, "$indentK// PATCH 073v: base64 transport - ProcessBuilder on Windows eats the quotes of a raw JSON arg; the core decodes -location-b64")
Set-Content -Path $k -Value $kl -Encoding UTF8
Write-Host "073v: UrnetCoreManager now sends -location-b64"
