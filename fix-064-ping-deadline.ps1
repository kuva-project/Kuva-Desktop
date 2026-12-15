# Kuva-Desktop PATCH 064: bound the ping fallback chain
# ConfigTester.relayPingBounded tries TLS -> plain-80 -> alt-port TLS, each
# with a 16s wall cap. A broken relay (port open, relay dead) burns up to
# 3x16s = 48s and pins its whole 6-wide parallel chunk. Healthy relays
# answer in <1s, so an 8s deadline on the CHAIN never touches them.
# Single edit, ASCII-only anchors (no comment lines - file has UTF-8
# em-dashes that PS console rendering mangles).
$ErrorActionPreference = 'Stop'
$root = Get-Location
$f = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\diagnostics\ConfigTester.kt"
if (-not (Test-Path $f)) { throw "ConfigTester.kt not found: $f" }
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$enc = New-Object System.Text.UTF8Encoding($false)
Copy-Item $f "$f.bak-064-$ts" -Force
$text = [System.IO.File]::ReadAllText($f).Replace("`r`n", "`n")

$old = @'
        relayPingOnce(p, port, tls = true).let { if (it != -1) return it }
        relayPingOnce(p, port, tls = false).let { if (it != -1) return it }
        return relayPingOnce(p, port + 8, tls = true)
'@

$new = @'
        // PATCH 064: bound the WHOLE fallback chain. A broken relay used to
        // burn up to 3 attempts x 16s (48s) and pin its entire parallel
        // chunk. Once 8s is spent, remaining fallbacks are skipped (-1);
        // healthy relays answer in under 1s and are never affected.
        val t0 = System.currentTimeMillis()
        relayPingOnce(p, port, tls = true).let { if (it != -1) return it }
        if (System.currentTimeMillis() - t0 < 8_000)
            relayPingOnce(p, port, tls = false).let { if (it != -1) return it }
        if (System.currentTimeMillis() - t0 < 8_000)
            return relayPingOnce(p, port + 8, tls = true)
        return -1
'@

$c = ([regex]::Matches($text, [regex]::Escape($old))).Count
if ($c -ne 1) {
    Write-Host "DIAGNOSTIC: lines containing 'relayPingOnce':"
    ($text -split "`n") | Select-String -SimpleMatch "relayPingOnce" |
        ForEach-Object { Write-Host ("  L" + $_.LineNumber + ": " + $_.Line.Trim()) }
    throw "anchor found $c times, expected 1 - see DIAGNOSTIC above"
}
$text = $text.Replace($old, $new)
[System.IO.File]::WriteAllText($f, $text, $enc)
Write-Host "PATCH 064 applied: ping fallback chain bounded to 8s (was up to 48s per broken relay)"
Write-Host "backup: ConfigTester.kt.bak-064-$ts"
Write-Host "--- verify ---"
Select-String -Path $f -SimpleMatch "PATCH 064" | ForEach-Object { "{0}: {1}" -f $_.LineNumber, $_.Line.Trim() }
