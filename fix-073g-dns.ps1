# PATCH 073g - URnet mode: DNS must ride the relay over TCP
# Symptom: curl --socks5-hostname 127.0.0.1:10848 -> 302 (core + relay fine),
# but the browser opens nothing. curl passes the hostname to the core (no
# local DNS); the browser resolves through Windows DNS -> 127.0.0.1 ->
# xray dns module -> 1.1.1.1 over UDP -> default outbound = the relay SOCKS
# -> the relay (and the Go core's SOCKS listener) only speaks TCP CONNECT,
# no UDP ASSOCIATE -> every DNS query dies -> browser dead.
# Fix: in the URnet engine path, point xray's DNS at tcp://1.1.1.1 (TCP DNS
# rides the relay fine). Custom DNS gets the tcp:// prefix too.

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $path)

if (($lines -join "`n") -like '*PATCH 073g*') {
    Write-Host "073g: already patched - skipping"
    return
}

$marker = 'private fun startUrnetsRelayVpn'
$startIdx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains($marker)) { $startIdx = $i; break }
}
if ($startIdx -lt 0) { throw "DIAGNOSTIC: $marker not found" }

$dnsLine = '                dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "1.1.1.1"),'
$found = -1
for ($i = $startIdx; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -eq $dnsLine) { $found = $i; break }
}
if ($found -lt 0) { throw "DIAGNOSTIC: dnsServers line not found inside startUrnetsRelayVpn" }

# PATCH 073g: TCP DNS - the relay SOCKS path carries TCP only
$newLine = @'
                // PATCH 073g: TCP DNS - the relay SOCKS path (and the Go
                // core's listener) carries TCP CONNECT only, no UDP
                // ASSOCIATE; plain-UDP 53 queries died here and the browser
                // had no DNS while curl (remote-resolved) worked.
                dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) "tcp://" + s.customDns else "tcp://1.1.1.1"),
'@
$parts = $newLine -split "`r?`n"
$lines.RemoveAt($found)
$lines.InsertRange($found, [System.Collections.Generic.List[string]]$parts)

Set-Content -Path $path -Value $lines -Encoding UTF8
Write-Host "073g: URnet path now resolves DNS over TCP through the relay - done"
