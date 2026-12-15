# PATCH 073s - v6 unpin: the desktop-only root cause of location-pin churn.
# Evidence chain: our own log line "[net]alt egress bind failed ... could not
# pin the socket (v4=11 v6=11): An invalid argument was supplied.; the socket
# would follow the route table and LOOP INTO THE TUNNEL" + connect source
# (egress.go SetEgressInterfaceIndex binds BOTH families; a failed pin sends
# the socket back to the route table).
# Our 053-q DISABLES IPv6 on the Wi-Fi adapter for the session (telegram/
# whatsapp fix), so pinning v6 to that adapter fails with invalid argument ->
# the CONTROL-PLANE alt sockets lose their pin and egress THROUGH the xray
# tunnel -> the platform sees the discovery request from the tunnel exit IP
# (US!) and answers US-flavored regardless of the -location pin. The phone
# works on the same network because it has no TUN and no broken v6 pin: its
# control-plane dials leave from Iran directly.
# Fix: pin IPv4 only (v6 index 0). v6 traffic dies anyway (053-q disables it),
# so unpinned-v6 sockets fail fast instead of looping, and the alt control
# sockets keep their IPv4 pin -> discovery leaves from Iran -> correct
# region answers.

$ErrorActionPreference = "Stop"

$m = "urnet\main.go"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $m)

if (($lines -join "`n").Contains('PATCH 073s')) {
    Write-Host "073s: already applied - skipping"
    return
}

$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains('SetEgressInterfaceIndex(uint32(idx), uint32(idx))')) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: SetEgressInterfaceIndex line not found" }
$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value

$new = @(
    "$indent// PATCH 073s: pin IPv4 ONLY. 053-q disables IPv6 on the adapter for the",
    "$indent// session, so a v6 pin fails with invalid argument and - per connect",
    "$indent// egress.go - the UNPINNED control-plane alt sockets then follow the",
    "$indent// route table and loop into the xray tunnel; the platform sees discovery",
    "$indent// from the tunnel exit (US) and answers US-flavored regardless of the",
    "$indent// -location pin. The phone works because nothing unpins there. v6",
    "$indent// traffic dies anyway with 053-q, so v6=0 costs nothing.",
    "$indent" + 'connect.SetEgressInterfaceIndex(uint32(idx), 0)'
)
$lines.RemoveAt($idx)
$lines.InsertRange($idx, [System.Collections.Generic.List[string]]$new)

Set-Content -Path $m -Value $lines -Encoding UTF8
Write-Host "073s: egress pin is now IPv4-only (v6=0)"
