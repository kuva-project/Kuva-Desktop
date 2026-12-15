# PATCH 073g2 - revert the double tcp:// prefix from 073g
# 073g passed "tcp://1.1.1.1" in dnsServers, but the builder ALREADY forces
# TCP upstreams: servers.put(if (v.contains("://")) v else "tcp://" + v).
# Result: "tcp://tcp://1.1.1.1" -> xray rejected the config at boot -> the
# URnet core exited with it ("[urnet] core exited", "core failed").
# The plain values are correct: the builder prefixes them itself.

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$m = Get-Content $path -Raw

$bad = @'
                // PATCH 073g: TCP DNS - the relay SOCKS path (and the Go
                // core's listener) carries TCP CONNECT only, no UDP
                // ASSOCIATE; plain-UDP 53 queries died here and the browser
                // had no DNS while curl (remote-resolved) worked.
                dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) "tcp://" + s.customDns else "tcp://1.1.1.1"),
'@
$good = @'
                // PATCH 073g2: plain values - the builder prefixes tcp://
                // itself (073g's explicit prefix produced tcp://tcp://... and
                // xray rejected the config). TCP upstream through the relay
                // is exactly what the builder's own forcing delivers.
                dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "1.1.1.1"),
'@
if (-not $m.Contains($bad)) {
    if ($m.Contains($good)) { Write-Host "073g2: already reverted - skipping"; return }
    throw "DIAGNOSTIC: 073g dnsServers block not found"
}
$m = $m.Replace($bad, $good)
Set-Content -Path $path -Value $m -NoNewline -Encoding UTF8
Write-Host "073g2: reverted - builder adds tcp:// itself"
