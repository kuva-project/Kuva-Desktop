# PATCH 073i - DNS upstream must ride 443 through the URnet relay
# Symptom: Connected + curl --socks5-hostname 10848 = 204, but system DNS
# (127.0.0.1) times out -> browser dead. Evidence: xray_error.log flooded
# with "failed to read response length > io: read/write on closed pipe"
# on the tcp://1.1.1.1:53 upstream - URnet exits block/close port 53.
# DoH (https://1.1.1.1/dns-query) rides 443, which provably crosses the
# relay. Only the relay-path dnsServers line (the LAST occurrence) changes.

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $path)

if (($lines -join "`n").Contains('PATCH 073i')) {
    Write-Host "073i: already applied - skipping"
    return
}

$marker = 'else "1.1.1.1"),'
$idx = -1
for ($i = $lines.Count - 1; $i -ge 0; $i--) {
    if ($lines[$i].Contains($marker) -and $lines[$i].Contains('dnsServers')) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: relay dnsServers line not found" }

$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value
$new = @(
    "$indent// PATCH 073i: port-53 upstream dies inside the relay (xray_error:",
    "$indent// ""failed to read response length"" on tcp://1.1.1.1:53 - URnet",
    "$indent// exits block 53). DoH rides 443 which crosses the relay (curl 204).",
    "$indent" + 'dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "https://1.1.1.1/dns-query"),'
)
$lines.RemoveAt($idx)
$lines.InsertRange($idx, [System.Collections.Generic.List[string]]$new)

Set-Content -Path $path -Value $lines -Encoding UTF8
Write-Host "073i: relay DNS upstream -> DoH 1.1.1.1 over 443"
