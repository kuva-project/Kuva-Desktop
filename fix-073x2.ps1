# 073x2: two fixes
#  (1) KuvaVpnService.kt - the 073x green-gate was written as ONE physical
#      line starting with "//" -> the ENTIRE gate (launch + setState
#      (Connected)) is a comment -> NOTHING ever sets Connected -> the app
#      sits on "Connecting" forever. Rewrite that one dead line as real code.
#  (2) DashboardScreen.kt - mojibake em-dash / middle-dot characters
#      (written as UTF-8, read back as Windows-1252 by an earlier patch)
#      show up in the providers StageLine label. Replace by char code,
#      ASCII-only script so this patch cannot re-corrupt anything.

$ErrorActionPreference = "Stop"

# ---------- part 1: KuvaVpnService.kt ----------
$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "073x2: KuvaVpnService.kt not found - run from project root" }
$lines = [System.IO.File]::ReadAllLines((Resolve-Path $s).Path)
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("PATCH 073x: the button goes green")) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: 073x marker not found in KuvaVpnService.kt" }

if (-not $lines[$idx].Contains("setState(ConnectionState.Connected")) {
    Write-Host "073x2: service gate already multi-line - skip"
} else {
    $block = @'
        // PATCH 073x: the button goes green when the FIRST provider actually
        // connects (urnet.provConnected >= 1), not when the relay socket is
        // ready. 60 s fallback keeps the UI honest without locking it -
        // traffic already crosses the relay while providers come up.
        serviceScope.launch {
            val deadline = System.currentTimeMillis() + 60_000L
            while (urnet.provConnected < 1 && System.currentTimeMillis() < deadline) {
                kotlinx.coroutines.delay(250)
            }
            if (controller != null) {
                connectionRepo.setState(ConnectionState.Connected(profile.name, profile.id))
                notifier.notifyConnected(profile.name)
            }
        }
'@
    $newLines = $block -split "`r?`n"
    if ($newLines.Count -lt 10) { throw "DIAGNOSTIC: service block split failed" }
    $out = New-Object System.Collections.Generic.List[string]
    for ($i = 0; $i -lt $idx; $i++) { $out.Add($lines[$i]) }
    foreach ($l in $newLines) { $out.Add($l) }
    for ($i = $idx + 1; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }
    [System.IO.File]::WriteAllLines((Resolve-Path $s).Path, $out)
    Write-Host "073x2: service gate FIXED (1 dead commented line -> $($newLines.Count) live lines)"
}

# ---------- part 2: DashboardScreen.kt mojibake ----------
$d = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\ui\dashboard\DashboardScreen.kt"
if (-not (Test-Path $d)) { throw "073x2: DashboardScreen.kt not found" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $d).Path)

# mojibake sequences, built from char codes so this .ps1 stays pure ASCII
$emDash  = [string][char]0x00E2 + [string][char]0x20AC + [string][char]0x201C  # was an em-dash
$midDot  = [string][char]0x00C2 + [string][char]0x00B7                          # was a middle dot
$c1 = ([regex]::Matches($raw, [regex]::Escape($emDash))).Count
$c2 = ([regex]::Matches($raw, [regex]::Escape($midDot))).Count
if ($c1 -gt 0 -or $c2 -gt 0) {
    $raw = $raw.Replace($emDash, "-").Replace($midDot, "-")
    [System.IO.File]::WriteAllText((Resolve-Path $d).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
}
Write-Host "073x2: DashboardScreen mojibake cleaned (em-dash x$c1, middle-dot x$c2)"

Write-Host "073x2: ALL DONE - rebuild with .\gradlew.bat :composeApp:run"
Write-Host "073x2: expect green button within 60 s of TUN UP (dots stay at 8 until the core emits stats - run.go pending)"
