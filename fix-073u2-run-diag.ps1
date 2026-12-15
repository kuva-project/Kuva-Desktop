# PATCH 073u2 - repairs 073u: diagf lives in main.go (func line() is there,
# not in run.go; both files are package main so run.go can call it). Logs in
# run.go unchanged from the 073u design.

$ErrorActionPreference = "Stop"

# ---- part 1: diagf + imports into main.go ----
$m = "urnet\main.go"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$mlines = [System.Collections.Generic.List[string]](Get-Content $m)
if (-not ($mlines -join "`n").Contains("PATCH 073u")) {

    $i0 = -1
    for ($i = 0; $i -lt $mlines.Count; $i++) {
        if ($mlines[$i].TrimStart().StartsWith("func line(")) { $i0 = $i; break }
    }
    if ($i0 -lt 0) { throw "DIAGNOSTIC: func line( still not found in main.go" }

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
    $mlines.InsertRange($i0, $helperLines)

    foreach ($name in @("path/filepath", "time", "encoding/json", "os", "fmt")) {
        $found = $false
        for ($i = 0; $i -lt $mlines.Count; $i++) {
            if ($mlines[$i].Contains('"' + $name + '"')) { $found = $true; break }
        }
        if ($found) { continue }
        $open = -1
        for ($i = 0; $i -lt $mlines.Count; $i++) {
            if ($mlines[$i].Trim() -eq "import (") { $open = $i; break }
        }
        if ($open -lt 0) { throw "DIAGNOSTIC: import block not found in main.go" }
        $mlines.Insert($open + 1, "`t`"$name`"")
    }

    Set-Content -Path $m -Value $mlines -Encoding UTF8
    Write-Host "073u2: diagf added to main.go"
} else {
    Write-Host "073u2: main.go already has diagf"
}

# ---- part 2: the two logs into run.go ----
$r = "urnet\run.go"
if (-not (Test-Path $r)) { throw "DIAGNOSTIC: $r missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $r)
if (($lines -join "`n").Contains("PATCH 073u")) {
    Write-Host "073u2: run.go logs already present"
    return
}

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

$i2 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Trim() -eq "device.SetConnectLocation(loc)") { $i2 = $i; break }
}
if ($i2 -lt 0) {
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
Write-Host "073u2: run.go logs wired"
