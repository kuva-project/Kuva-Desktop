# PATCH 073v2 - repairs 073v: the decode block landed after a flag.Parse()
# in a scope that does not see the switch (build errors: locationB64 declared
# and not used, locArg undefined). Strategy: remove any previously inserted
# decode block (anchored by its comment, fixed 10-line shape), then insert
# the decode DIRECTLY ABOVE the runDevice(runOptions{ call - guaranteed same
# scope as the struct literal that consumes locArg. Prints the resulting
# structure so any remaining issue is visible at a glance.

$ErrorActionPreference = "Stop"

$m = "urnet\main.go"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $m)

# ---- STEP 1: remove every previously inserted 073v decode block ----
while ($true) {
    $da = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains("PATCH 073v: the app sends the location JSON")) { $da = $i; break }
    }
    if ($da -lt 0) { break }
    if (-not $lines[$da + 3].Contains("locArg := *location")) {
        throw "DIAGNOSTIC: decode block shape unexpected at main.go line $($da + 1)"
    }
    if ($lines[$da + 9].Trim() -ne "}") {
        throw "DIAGNOSTIC: decode block end unexpected at main.go line $($da + 10)"
    }
    Write-Host "073v2: removed misplaced decode block that started at main.go line $($da + 1)"
    $lines.RemoveRange($da, 10)
}

# ---- STEP 2: ensure the -location-b64 flag exists ----
$fa = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("locationB64 := flag.String")) { $fa = $i; break }
}
if ($fa -lt 0) {
    $la = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains('location := flag.String("location"')) { $la = $i; break }
    }
    if ($la -lt 0) { throw "DIAGNOSTIC: -location flag declaration not found" }
    $ind = [regex]::Match($lines[$la], "^(\s*)").Groups[1].Value
    $fl = [System.Collections.Generic.List[string]]@(
        $ind + 'locationB64 := flag.String("location-b64", "",',
        $ind + "`t" + '"base64-encoded location JSON (patch 073v: survives Windows arg quoting)")'
    )
    $lines.InsertRange($la + 1, $fl)
    Write-Host "073v2: -location-b64 flag added"
} else {
    Write-Host "073v2: -location-b64 flag already present at main.go line $($fa + 1)"
}

# ---- STEP 3: runDevice call site - decode in the SAME scope ----
$rd = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("runDevice(runOptions{")) { $rd = $i; break }
}
if ($rd -lt 0) { throw "DIAGNOSTIC: runDevice(runOptions{ not found" }
# guard against multiple call sites
$dup = $false
for ($i = $rd + 1; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("runDevice(runOptions{")) { $dup = $true }
}
if ($dup) { throw "DIAGNOSTIC: multiple runDevice(runOptions{ call sites - aborting" }
$ri = [regex]::Match($lines[$rd], "^(\s*)").Groups[1].Value

# the struct literal's location line must use locArg
$locUse = -1
$lim = [Math]::Min($rd + 15, $lines.Count)
for ($i = $rd; $i -lt $lim; $i++) {
    if ($lines[$i].Contains("location:")) { $locUse = $i; break }
}
if ($locUse -lt 0) { throw "DIAGNOSTIC: location: line not found near runDevice call" }
$lines[$locUse] = $lines[$locUse] -replace "location:\s*\*location,", "location: locArg,"
if (-not $lines[$locUse].Contains("location: locArg,")) {
    throw "DIAGNOSTIC: could not normalize the location line: $($lines[$locUse])"
}

$block = [System.Collections.Generic.List[string]]@(
    $ri + "// PATCH 073v(b64): decode the app's base64 location HERE - same",
    $ri + "// scope as the runDevice call, so locArg is visible below.",
    $ri + "locArg := *location",
    $ri + 'if *locationB64 != "" {',
    $ri + "`t" + "if b, berr := base64.StdEncoding.DecodeString(*locationB64); berr == nil {",
    $ri + "`t`t" + "locArg = string(b)",
    $ri + "`t} else {",
    $ri + "`t`t" + 'line("location-b64 decode error: %v", berr)',
    $ri + "}"
)
$lines.InsertRange($rd, $block)

# ---- STEP 4: safety scan - no literal backslash-t may survive ----
$bad = 0
foreach ($l in $lines) { if ($l.StartsWith("\t")) { $bad++ } }
if ($bad -gt 0) { throw "DIAGNOSTIC: $bad literal-\t lines present - run fix-073u3 again" }

Set-Content -Path $m -Value $lines -Encoding UTF8

# ---- STEP 5: dump the resulting structure so failures are self-evident ----
Write-Host "073v2: main.go repaired - structure:"
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("locationB64 := flag.String") -or
        $lines[$i].Contains("locArg := *location") -or
        $lines[$i].Contains("runDevice(runOptions{") -or
        $lines[$i].Contains("location: locArg,") -or
        $lines[$i].Contains("flag.Parse()")) {
        Write-Host ("  main.go:{0}: {1}" -f ($i + 1), $lines[$i].Trim())
    }
}
Write-Host "073v2: rebuild now - copy the exe ONLY after BUILD SUCCESSFUL"
