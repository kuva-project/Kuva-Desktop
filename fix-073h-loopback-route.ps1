# PATCH 073h - never add a host route for a loopback server address
# Root cause of the broken machine: the UR engine's placeholder profile
# dials 127.0.0.1, so resolveServerIps("127.0.0.1") returned 127.0.0.1 and
# the connect path added a 127.0.0.1/32 host route -> the whole loopback
# stack broke (ping 127.0.0.1 -> General failure, Gradle daemon unreachable,
# browser dead). Loopback needs NO loop-prevention route at all - xray's
# own dial to 127.0.0.1 never enters the TUN. Three guards:
#   1) filter 127.x out of the sampled server-IP pool
#   2) loopback-only server => skip the ABORT and continue with no routes
#   3) the 3s route monitor never adds 127.x rows either

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $path)

if (($lines -join "`n") -like '*PATCH 073h*') {
    Write-Host "073h: already patched - skipping"
    return
}

# ---- site 1: filter the sampled pool ----
$a1 = '        val ips = LinkedHashSet<String>(pool)'
$i1 = $idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -eq $a1) { $i1 = $i; break }
}
if ($i1 -lt 0) { throw "DIAGNOSTIC: site 1 anchor (val ips) not found" }
$insert1 = @(
    '        // PATCH 073h: loopback server addresses never get host routes -',
    '        // a 127/32 row once broke the machine''s whole loopback stack.',
    '        ips.RemoveAll({ it.StartsWith("127.") })'
) -replace 'StartsWith', 'startsWith' -replace 'RemoveAll', 'removeAll' -replace "machine''s", "machine's"
$lines.InsertRange($i1 + 1, [System.Collections.Generic.List[string]]$insert1)
Write-Host "073h: site 1 (pool filter) inserted"

# ---- site 2: loopback-aware abort ----
$a2 = @'
        if (ips.isEmpty()) {
            log(ctx, "ABORT (063): could not resolve server host - TUN would death-loop")
'@
$i2 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -eq '        if (ips.isEmpty()) {' -and $i + 1 -lt $lines.Count -and
        $lines[$i + 1].Contains('ABORT (063)')) { $i2 = $i; break }
}
if ($i2 -lt 0) { throw "DIAGNOSTIC: site 2 anchor (ABORT block) not found" }
$replace2 = @(
    '        // PATCH 073h: a loopback-only server (UR placeholder dials',
    '        // 127.0.0.1) legitimately has an empty route pool - continue.',
    '        val loopbackServer = pool.isNotEmpty() && ips.isEmpty()',
    '        if (ips.isEmpty() && !loopbackServer) {',
    '            log(ctx, "ABORT (063): could not resolve server host - TUN would death-loop")'
)
$lines.RemoveRange($i2, 2)
$lines.InsertRange($i2, [System.Collections.Generic.List[string]]$replace2)
Write-Host "073h: site 2 (loopback-aware abort) patched"

# ---- site 3: route monitor guard ----
$i3 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains('for (ip in resolveServerIps(serverHost)) {') -and
        $i + 1 -lt $lines.Count -and $lines[$i + 1].Contains('if (!tunActive) break')) { $i3 = $i + 1; break }
}
if ($i3 -lt 0) { throw "DIAGNOSTIC: site 3 anchor (monitor loop) not found" }
$lines.Insert($i3 + 1, '                    if (ip.startsWith("127.")) continue   // PATCH 073h: never route loopback')
Write-Host "073h: site 3 (monitor guard) inserted"

Set-Content -Path $path -Value $lines -Encoding UTF8
Write-Host "073h: done - loopback can never be routed again"
