# 073x3: live Download/Upload cards for the urnet engine.
# Chain verified from the user's real files: run.go emits [ur] ev
# {"t":"stats","up":N,"down":N} every second (patch 395 ticker),
# UrnetCoreManager parses it into upBytes/downBytes - but NOTHING ever
# writes those into connectionRepo.stats. The xray path feeds the cards
# through startCounterProxy/pipe(); the urnet path never started any
# feeder, so the cards sat at 0 B/s forever.
# Fix: in the urnet connect path, poll the manager's counters every
# second and push the per-second deltas into the repository - the same
# updateStats copy() call the xray pipe() uses.
# Anchor: the 073x green-gate marker inside the urnet connect path.
# Pure ASCII; idempotent.

$ErrorActionPreference = "Stop"
$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "073x3: KuvaVpnService.kt not found - run from project root" }

$raw = [System.IO.File]::ReadAllText((Resolve-Path $s).Path)
if ($raw.Contains("PATCH 073x3")) {
    Write-Host "073x3: stats feeder already present - nothing to do"; exit 0
}

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $s).Path)
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("PATCH 073x: the button goes green")) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: 073x marker not found - send Select-String output for '073x'" }

$block = @'
        // PATCH 073x3: live Download/Upload cards for the urnet engine -
        // the core emits cumulative byte stats every second
        // ([ur] ev {"t":"stats","up":..,"down":..}), the manager holds
        // them in upBytes/downBytes; diff them into the repository so the
        // dashboard cards move like the xray counter-proxy path.
        serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var lastUp = urnet.upBytes
            var lastDown = urnet.downBytes
            while (controller == null) { kotlinx.coroutines.delay(500) }
            while (isActive) {
                kotlinx.coroutines.delay(1000)
                if (connectionRepo.state.value !is ConnectionState.Connected) break
                val up = urnet.upBytes
                val down = urnet.downBytes
                if (up > lastUp || down > lastDown) {
                    val dUp = up - lastUp
                    val dDown = down - lastDown
                    connectionRepo.updateStats {
                        it.copy(
                            totalUpBytes = it.totalUpBytes + dUp,
                            totalDownBytes = it.totalDownBytes + dDown,
                        )
                    }
                }
                lastUp = up
                lastDown = down
            }
        }
'@
$newLines = $block -split "`r?`n"
if ($newLines.Count -lt 10) { throw "DIAGNOSTIC: block split failed" }

$out = New-Object System.Collections.Generic.List[string]
for ($i = 0; $i -lt $idx; $i++) { $out.Add($lines[$i]) }
foreach ($l in $newLines) { $out.Add($l) }
for ($i = $idx; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }

$joined = [string]::Join("`n", $out)
if (([regex]::Matches($joined, [regex]::Escape("PATCH 073x3"))).Count -ne 1) {
    throw "DIAGNOSTIC: post-check failed - file untouched"
}

[System.IO.File]::WriteAllLines((Resolve-Path $s).Path, $out, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073x3: urnet stats feeder inserted before the 073x gate (line $($idx + 1))"
Write-Host "073x3: Download/Upload cards now ride the core's 1 Hz stats events"
Write-Host "073x3: ALL DONE - rebuild with .\gradlew.bat :composeApp:run"
