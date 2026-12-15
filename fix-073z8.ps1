# 073z8: two fixes
# (1) TrafficStatsCollector: in urnet mode skip the KuvaTun adapter sampler
#     and compute live speed from the totals deltas the 073x3 feeder fills
#     from the core's own 1 Hz stats - the proven SOCKS-delta path.
# (2) urnet/run-073w6.go provider window: 16 -> 24 (desktop memory target
#     128 MB allows it; Android reaches 26).
$ErrorActionPreference = "Stop"

# ---------- part 1: TrafficStatsCollector.kt ----------
$c = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\stats\TrafficStatsCollector.kt"
if (-not (Test-Path $c)) { throw "073z8: TrafficStatsCollector.kt not found - run from project root" }
$lines = [System.IO.File]::ReadAllLines((Resolve-Path $c).Path)
$m1 = -1; $m2 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("if (!settingsRepo.current.desktopTun) return")) {
        if ($lines[$i].Contains("073z8")) { Write-Host "073z8: collector already patched - skip"; $m1 = -2; break }
        $m1 = $i
    }
    if ($lines[$i].Contains("} else if (!settingsRepo.current.desktopTun) {")) { $m2 = $i }
}
if ($m1 -eq -1) { throw "DIAGNOSTIC: sampler guard line not found" }
if ($m1 -ge 0) {
    $out = New-Object System.Collections.Generic.List[string]
    for ($i = 0; $i -lt $m1; $i++) { $out.Add($lines[$i]) }
    $out.Add("                if (!settingsRepo.current.desktopTun) return")
    $out.Add("                // PATCH 073z8: urnet mode - the KuvaTun adapter sampler is")
    $out.Add("                // unreliable here; speed comes from the totals the 073x3")
    $out.Add("                // feeder fills from the core's own 1 Hz stats instead.")
    $out.Add('                if (settingsRepo.current.engineMode == "urnet") return')
    for ($i = $m1 + 1; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }
    $lines = $out.ToArray()
    # re-find the else-if AFTER the insertion shifted indexes
    $m2 = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i].Contains("} else if (!settingsRepo.current.desktopTun) {")) { $m2 = $i; break }
    }
    if ($m2 -lt 0) { throw "DIAGNOSTIC: totals-delta branch line not found" }
    $lines[$m2] = '} else if (!settingsRepo.current.desktopTun || settingsRepo.current.engineMode == "urnet") {'
    [System.IO.File]::WriteAllLines((Resolve-Path $c).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "073z8: collector - urnet mode now rides the totals-delta speed path (sampler skipped)"
}

# ---------- part 2: run-073w6.go window 16 -> 24 ----------
$g = "run-073w6.go"
if (Test-Path $g) {
    $gl = [System.IO.File]::ReadAllLines((Resolve-Path $g).Path)
    $done = $false
    for ($i = 0; $i -lt $gl.Count; $i++) {
        if ($gl[$i].Contains("const providerWindowTarget = 16")) {
            $gl[$i] = "const providerWindowTarget = 24"
            $done = $true
        }
    }
    if ($done) {
        [System.IO.File]::WriteAllLines((Resolve-Path $g).Path, $gl, (New-Object System.Text.UTF8Encoding($false)))
        Write-Host "073z8: provider window target 16 -> 24 in run-073w6.go - REBUILD the core:"
        Write-Host "073z8:   Copy-Item run-073w6.go urnet\run.go -Force ; cd urnet ; .\build-win.ps1"
        Write-Host "073z8:   Copy-Item kuva-urnet-win.exe ..\composeApp\src\jvmMain\resources\engines\urnet\ -Force ; cd .."
    } else {
        Write-Host "073z8: run-073w6.go - target already 24 or file changed; nothing done"
    }
} else {
    Write-Host "073z8: run-073w6.go not found in project root - window stays 16 (skip)"
}

Write-Host "073z8: ALL DONE - rebuild app: .\gradlew.bat --stop ; .\gradlew.bat :composeApp:run"
