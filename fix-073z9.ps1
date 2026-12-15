# 073z9: real exit latency for the Ping card in urnet mode.
# The card reads stats.livePingMs ?: stats.pingMs; in urnet mode there is
# no real profile so the tester always times out. This adds a 10 s loop in
# the urnet connect path: TCP-connect to 1.1.1.1:443 THROUGH the relay
# SOCKS (relayPort, already in scope) using java.net SOCKS Proxy; the
# connect RTT is the real exit latency. Anchored before the 073x3 marker.
# Idempotent; pure ASCII.
$ErrorActionPreference = "Stop"
$s = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $s)) { throw "073z9: KuvaVpnService.kt not found - run from project root" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $s).Path)
if ($raw.Contains("PATCH 073z9")) { Write-Host "073z9: already present - nothing to do"; exit 0 }

$lines = [System.IO.File]::ReadAllLines((Resolve-Path $s).Path)
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("PATCH 073x3: live Download/Upload cards")) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: 073x3 marker not found - apply kuva_patch_073x3.zip first" }

$block = @'
        // PATCH 073z9: real exit latency for the Ping card - urnet has no
        // profile for the config tester, so measure the actual round trip:
        // a SOCKS TCP-connect to 1.1.1.1:443 through the relay every 10 s.
        serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            while (controller == null) { kotlinx.coroutines.delay(500) }
            val pingProxy = java.net.Proxy(
                java.net.Proxy.Type.SOCKS,
                java.net.InetSocketAddress("127.0.0.1", relayPort),
            )
            while (kotlinx.coroutines.isActive) {
                kotlinx.coroutines.delay(10_000)
                if (connectionRepo.state.value !is ConnectionState.Connected) break
                val t0 = System.currentTimeMillis()
                val ms = runCatching {
                    val sock = java.net.Socket(pingProxy)
                    sock.connect(java.net.InetSocketAddress("1.1.1.1", 443), 5000)
                    sock.close()
                    (System.currentTimeMillis() - t0).toInt()
                }.getOrDefault(-1)
                if (ms in 1..4999) {
                    connectionRepo.updateStats { it.copy(livePingMs = ms) }
                }
            }
        }
'@
$newLines = $block -split "`r?`n"
if ($newLines.Count -lt 10) { throw "DIAGNOSTIC: block split failed" }

$out = New-Object System.Collections.Generic.List[string]
for ($i = 0; $i -lt $idx; $i++) { $out.Add($lines[$i]) }
foreach ($l in $newLines) { $out.Add($l) }
for ($i = $idx; $i -lt $lines.Count; $i++) { $out.Add($lines[$i]) }

[System.IO.File]::WriteAllLines((Resolve-Path $s).Path, $out, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z9: real-RTT ping loop inserted before the 073x3 feeder (line $($idx + 1))"
Write-Host "073z9: ALL DONE - rebuild: .\gradlew.bat :composeApp:run"
