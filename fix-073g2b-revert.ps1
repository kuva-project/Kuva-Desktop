# PATCH 073g2b - revert the double tcp:// prefix from 073g (CRLF-safe)
# 073g2 matched the whole 073g block with -Raw .Contains, but the service
# file carries CRLF line endings while the patch script carries LF -> the
# anchor never matched. This version matches line-by-line instead:
# replaces the one dnsServers line and strips the comment lines above it
# (up to 4, regardless of their text).

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $path)

$dnsMarker = '"tcp://" + s.customDns else "tcp://1.1.1.1"'
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains($dnsMarker)) { $idx = $i; break }
}
if ($idx -lt 0) {
    if (($lines -join "`n").Contains('PATCH 073g2')) {
        Write-Host "073g2b: already reverted - skipping"
        return
    }
    throw "DIAGNOSTIC: 073g dnsServers line not found"
}

$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value
$newDns = @(
    "$indent// PATCH 073g2: plain values - the builder prefixes tcp:// itself",
    "$indent// (073g's explicit prefix produced tcp://tcp://... and xray",
    "$indent// rejected the config at boot, killing the healthy URnet core).",
    "$indent" + 'dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "1.1.1.1"),'
)

# strip the up-to-4 comment lines directly above the dnsServers line
$top = $idx
$commentBudget = 4
while ($top -gt 0 -and $commentBudget -gt 0 -and $lines[$top - 1].TrimStart().StartsWith("//")) {
    $top--; $commentBudget--
}
$lines.RemoveRange($top, $idx - $top + 1)
$lines.InsertRange($top, [System.Collections.Generic.List[string]]$newDns)

Set-Content -Path $path -Value $lines -Encoding UTF8
Write-Host "073g2b: reverted - builder adds tcp:// itself"
