# PATCH 073k - relay mode: block QUIC (udp 443) so browsers fall back to TCP
# instantly. The xray socks outbound carries TCP CONNECT only; udp 443 dials
# die silently -> every browser burns ~700ms per request trying HTTP/3 and
# stalling before falling back to TCP. Blocking udp/443 makes the fallback
# immediate. Classic-xray mode untouched (relaySocksPort == 0).

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\config\XrayConfigBuilder.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $path)

if (($lines -join "`n").Contains('PATCH 073k')) {
    Write-Host "073k: already applied - skipping"
    return
}

# the blocked outbound tag must actually be "block"
$src = $lines -join "`n"
if (-not $src.Contains('fun blockedOutbound()')) { throw "DIAGNOSTIC: blockedOutbound() not found" }
$zone = $src.Substring($src.IndexOf('fun blockedOutbound()'), 400)
if (-not $zone.Contains('"block"')) { throw "DIAGNOSTIC: blockedOutbound tag is not 'block' - check manually" }

# insert right before the final routing block (same bare anchor as 073j)
$anchor = 'root.put("routing", JSONObject()'
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Trim() -eq $anchor) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: routing anchor not found" }

$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value
$insert = @(
    "$indent// PATCH 073k: relay mode carries TCP only - QUIC (udp/443) dials die",
    "$indent// silently and browsers stall ~700ms per request before falling back",
    "$indent// to TCP. Block udp/443 so the fallback is instant (Android URnet has",
    "$indent// native TUN+UDP; until a Windows handTun exists this is the fix).",
    "$indent" + 'if (opts.relaySocksPort > 0) {',
    "$indent    rules.put(JSONObject()",
    "$indent        .put(""type"", ""field"")",
    "$indent        .put(""network"", ""udp"")",
    "$indent        .put(""port"", ""443"")",
    "$indent        .put(""outboundTag"", ""block""))",
    "$indent}"
)
$lines.InsertRange($idx, [System.Collections.Generic.List[string]]$insert)

Set-Content -Path $path -Value $lines -Encoding UTF8
Write-Host "073k: relay-mode QUIC block added"
