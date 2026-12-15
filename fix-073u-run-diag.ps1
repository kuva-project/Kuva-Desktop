# PATCH 073u - file diagnostics in run.go: why is the strict wrapper never
# called? Two candidate points, both now logged to the same
# %USERPROFILE%\.kuva-vpn\cache\logs\strict-discovery.log the wrapper uses:
#   1. right after parseLocation: the parsed loc marshaled back to JSON -
#      if it shows "best_available":true the pin NEVER parsed (that is the
#      bug, not the SDK) and the strict branch is correctly not taken
#   2. after device creation + SetConnectLocation: device.GetConnectLocation()
#      marshaled - if it shows best_available:true while #1 showed a real id,
#      the device rewrote the pin
# A package-level diagf() writer is added (the wrapper's logf stays as is).

$ErrorActionPreference = "Stop"

$r = "urnet\run.go"
if (-not (Test-Path $r)) { throw "DIAGNOSTIC: $r missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $r)
if (($lines -join "`n").Contains("PATCH 073u")) {
    Write-Host "073u: already applied - skipping"
    return
}

# ---- helper: add missing imports into the existing import block ----
function Add-Import([System.Collections.Generic.List[string]]$ls, [string]$name) {
    $found = $false
    for ($i = 0; $i -lt $ls.Count; $i++) {
        if ($ls[$i].Contains('"' + $name + '"')) { $found = $true; break }
    }
    if ($found) { return }
    # insert after the first import line inside the ( ... ) block
    $open = -1
    for ($i = 0; $i -lt $ls.Count; $i++) {
        if ($ls[$i].Trim() -eq "import (") { $open = $i; break }
    }
    if ($open -lt 0) { throw "DIAGNOSTIC: import block not found" }
    # keep stdlib block tidy: insert right after "import ("
    $ls.Insert($open + 1, "`t`"$name`"")
}

# ---- package-level diagf, anchored before func line() ----
$a0 = "func line(format string, a ...any) {"
$i0 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].TrimStart().StartsWith($a0)) { $i0 = $i; break }
}
if ($i0 -lt 0) { throw "DIAGNOSTIC: func line() not found" }

$helper = @'
// PATCH 073u: file diagnostics shared with the strict wrapper's log.
func diagf(format string, a ...any) {
	home, herr := os.UserHomeDir()
	if herr != nil {
		return
	}
	path := filepath.Join(home, ".kuva-vpn", "cache", "logs", "strict-discovery.log")
	f, oerr := os.OpenFile(path, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0644)
	if oerr != nil {
		return
	}
	defer f.Close()
	fmt.Fprintf(f, "%s [run] %s\n", time.Now().Format("15:04:05.000"), fmt.Sprintf(format, a...))
}

'@
$helperLines = [System.Collections.Generic.List[string]]($helper -split "`r?`n")
$lines.InsertRange($i0, $helperLines)

Add-Import $lines "os"
Add-Import $lines "path/filepath"
Add-Import $lines "time"
Add-Import $lines "fmt"
Add-Import $lines "encoding/json"

# ---- log 1: the parsed loc, right where 073r inserted it ----
$a1 = "loc := parseLocation(o.location)"
$i1 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Trim() -eq $a1) { $i1 = $i; break }
}
if ($i1 -lt 0) { throw "DIAGNOSTIC: 073r 'loc := parseLocation' line not found - is 073r applied?" }

$log1 = @(
"\t\t// PATCH 073u: what did the pin really parse to?",
"\t\tif b, jerr := json.Marshal(loc); jerr == nil {",
"\t\t\tdiagf(`"parsed loc: %s (raw flag head: %s)`", string(b), o.location)",
"\t\t} else {",
"\t\t\tdiagf(`"parsed loc marshal error: %v`", jerr)",
"\t\t}"
)
$lines.InsertRange($i1 + 1, [System.Collections.Generic.List[string]]$log1)

# ---- log 2: what the device actually holds, after SetConnectLocation(loc) ----
$a2 = "device.SetConnectLocation(loc)"
$i2 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Trim() -eq $a2) { $i2 = $i; break }
}
if ($i2 -lt 0) {
    # fall back: the replaced line from 073r may still read parseLocation
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains("device.SetConnectLocation(")) { $i2 = $i; break }
    }
}
if ($i2 -lt 0) { throw "DIAGNOSTIC: SetConnectLocation line not found" }

$log2 = @(
"\t// PATCH 073u: what the device holds after the set",
"\tif b, jerr := json.Marshal(device.GetConnectLocation()); jerr == nil {",
"\t\tdiagf(`"device connect location: %s`", string(b))",
"\t}"
)
$lines.InsertRange($i2 + 1, [System.Collections.Generic.List[string]]$log2)

Set-Content -Path $r -Value $lines -Encoding UTF8
Write-Host "073u: run.go now logs parsed loc + device connect location to strict-discovery.log"
