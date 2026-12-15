# Kuva-Desktop PATCH 063: fix death-loop introduced by 062 sampling change
# User fact: after 062 ("speed got good") NO traffic passes at all -
# WhatsApp/Telegram never connect. Root cause: 062's parallel server-IP
# sampling joined threads at 400ms, but a real DNS resolve often takes
# longer -> pool EMPTY -> NO host routes for the server -> xray's own
# traffic enters the TUN -> death loop -> total blackout (053-h lesson).
# Fix: generous join (4s per sampler) + one blocking sequential fallback
# resolve + safe ABORT if still empty (never build TUN without host routes).
$ErrorActionPreference = 'Stop'
$root = Get-Location
$tunFile = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $tunFile)) { throw "DesktopTunManager.kt not found: $tunFile" }
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$enc = New-Object System.Text.UTF8Encoding($false)
Copy-Item $tunFile "$tunFile.bak-063-$ts" -Force
$text = [System.IO.File]::ReadAllText($tunFile).Replace("`r`n", "`n")

$old = @'
        // PATCH 062: 6 sequential resolves + 5x300ms sleeps cost seconds on
        // every connect; the samples now run in PARALLEL (total cost = one
        // resolve). Missed rotation IPs self-heal via the 3s route monitor.
        val pool = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val samplers = (1..6).map {
            Thread {
                try { pool.addAll(resolveServerIps(profile.address)) } catch (_: Exception) {}
            }.apply { isDaemon = true }
        }
        samplers.forEach { it.start() }
        samplers.forEach { it.join(400) }
        val ips = LinkedHashSet<String>(pool)
'@

$new = @'
        // PATCH 062: 6 sequential resolves + 5x300ms sleeps cost seconds on
        // every connect; the samples now run in PARALLEL (total cost = one
        // resolve). Missed rotation IPs self-heal via the 3s route monitor.
        // PATCH 063: 062 joined at 400ms but a real resolve often takes
        // longer -> pool EMPTY -> NO host routes -> xray's own traffic
        // entered the TUN (death loop, total blackout). Join generously
        // (4s each) and ALWAYS fall back to one blocking resolve before
        // giving up; if still empty, ABORT - never raise TUN without
        // server host routes.
        val pool = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val samplers = (1..6).map {
            Thread {
                try { pool.addAll(resolveServerIps(profile.address)) } catch (_: Exception) {}
            }.apply { isDaemon = true }
        }
        samplers.forEach { it.start() }
        samplers.forEach { it.join(4_000) }
        if (pool.isEmpty()) pool.addAll(resolveServerIps(profile.address))
        val ips = LinkedHashSet<String>(pool)
        if (ips.isEmpty()) {
            log(ctx, "ABORT (063): could not resolve server host - TUN would death-loop")
            stop(ctx); return false
        }
'@

$c = ([regex]::Matches($text, [regex]::Escape($old))).Count
if ($c -ne 1) {
    Write-Host "DIAGNOSTIC: lines containing 'PATCH 062' in the target:"
    ($text -split "`n") | Select-String -SimpleMatch "PATCH 062" | Select-Object -First 8 |
        ForEach-Object { Write-Host ("  L" + $_.LineNumber + ": " + $_.Line.Trim()) }
    throw "anchor found $c times, expected 1 - see DIAGNOSTIC above"
}
$text = $text.Replace($old, $new)
[System.IO.File]::WriteAllText($tunFile, $text, $enc)
Write-Host "PATCH 063 applied: sampling join 400ms -> 4000ms + blocking fallback + safe abort"
Write-Host "backup: DesktopTunManager.kt.bak-063-$ts"
Write-Host "--- verify ---"
Select-String -Path $tunFile -SimpleMatch "PATCH 063" | ForEach-Object { "{0}: {1}" -f $_.LineNumber, $_.Line.Trim() }
