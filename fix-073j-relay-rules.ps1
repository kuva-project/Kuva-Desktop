# PATCH 073j - relay mode: rule tags "proxy" point at the dead placeholder
# Symptom: DoH via relay works with curl (200), but xray's OWN dns-module
# queries die with "Post https://1.1.1.1/dns-query: io: read/write on
# closed pipe". In relay mode the "proxy" outbound is the placeholder
# profile (SOCKS 127.0.0.1:9 - discard). The dns-module routing rule (and
# the telegram/whatsapp escape rule) still target "proxy" -> every DNS
# query dials port 9 and dies, while plain traffic (default = first
# outbound = relay) works. Fix: when relaySocksPort > 0, re-point every
# rule tagged "proxy" at the live "relay" outbound.

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\config\XrayConfigBuilder.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $path)

if (($lines -join "`n").Contains('PATCH 073j')) {
    Write-Host "073j: already applied - skipping"
    return
}

# insert right before the AsIs routing block (unique bare line)
$anchor = 'root.put("routing", JSONObject()'
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Trim() -eq $anchor) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: AsIs routing anchor not found" }

$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value
$insert = @(
    "$indent// PATCH 073j: in URnet relay mode the ""proxy"" outbound is the",
    "$indent// placeholder profile (SOCKS 127.0.0.1:9). Rules still aimed at",
    "$indent// ""proxy"" (dns-module upstream, telegram/whatsapp escape) dial a",
    "$indent// dead port -> ""io: read/write on closed pipe"" on EVERY DoH query",
    "$indent// (xray_error) while plain relay traffic (curl 204) works. Re-point",
    "$indent// those rules at the live relay outbound.",
    "$indent" + 'if (opts.relaySocksPort > 0) {',
    "$indent    for (i in 0 until rules.length()) {",
    "$indent        val r = rules.getJSONObject(i)",
    "$indent        if (r.optString(""outboundTag"") == ""proxy"") r.put(""outboundTag"", ""relay"")",
    "$indent    }",
    "$indent}"
)
$lines.InsertRange($idx, [System.Collections.Generic.List[string]]$insert)

Set-Content -Path $path -Value $lines -Encoding UTF8
Write-Host "073j: relay-mode rules re-pointed proxy -> relay"
