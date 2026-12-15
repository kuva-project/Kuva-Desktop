# PATCH 067 - free-config discovery: dynamic tunnel ports + console report
# Root cause: engine hard-coded SOCKS 127.0.0.1:10808 as "the tunnel".
# Plain-SOCKS sessions bind 10808, but TUN sessions (patch 055+) bind
# 10838 (socks-in) + 10839 (http-in). During TUN the 10808 probe failed,
# pickClient() fell back to DIRECT, raw.githubusercontent is firewalled,
# every source returned 0 configs and nothing was imported (db proved it:
# FREE scope = 0 rows). Fix: probe 10808/10838 (SOCKS) + 10839 (HTTP) per
# fetch, remember the live one. Plus console diagnostics for every source
# and the final dedupe/import counts (UI shows no discovery report).
$ErrorActionPreference = "Stop"
$root = "D:\My Project\Kuva-Desktop"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

function Read-Norm([string]$full) {
  $t = [System.IO.File]::ReadAllText($full, [System.Text.Encoding]::UTF8)
  return $t -replace "`r`n", "`n"
}
function Write-Norm([string]$full, [string]$text) {
  [System.IO.File]::WriteAllText($full, $text, $utf8NoBom)
}

# ---------- edit 1+2: ConfigDiscoveryEngine.kt ----------
$eng = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\discovery\ConfigDiscoveryEngine.kt"
if (-not (Test-Path $eng)) { throw "missing: $eng" }
Copy-Item $eng "$eng.bak-067-$stamp"
$t = Read-Norm $eng

$startA = @'
    private val tunnelClient = OkHttpClient.Builder()
        .proxy(java.net.Proxy(java.net.Proxy.Type.SOCKS,
            java.net.InetSocketAddress("127.0.0.1", 10808)))
'@

$endA = @'
    /** Tunnel client when the core is running, direct otherwise. */
    private fun pickClient(): OkHttpClient =
        if (tunnelAlive()) tunnelClient else client
'@

$newBlock = @'
    // PATCH 067: tunnel ports are NOT fixed at 10808. Plain-SOCKS sessions
    // bind 10808, TUN sessions (patch 055+) bind 10838 socks-in and 10839
    // http-in. The hard-coded 10808 probe failed during TUN, pickClient()
    // fell back to DIRECT, raw.githubusercontent is firewalled and every
    // source returned 0 configs. Probe all candidate ports per fetch.
    private class TunnelPort(val port: Int, val type: java.net.Proxy.Type)

    private val tunnelPorts = listOf(
        TunnelPort(10808, java.net.Proxy.Type.SOCKS),   // plain-SOCKS sessions
        TunnelPort(10838, java.net.Proxy.Type.SOCKS),   // TUN socks-in (patch 055+)
        TunnelPort(10839, java.net.Proxy.Type.HTTP),    // TUN http-in
    )

    @Volatile private var aliveTunnel: TunnelPort? = null

    private val tunnelClients: Map<TunnelPort, OkHttpClient> =
        tunnelPorts.associateWith { tp ->
            OkHttpClient.Builder()
                .proxy(java.net.Proxy(tp.type,
                    java.net.InetSocketAddress("127.0.0.1", tp.port)))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

    /** true when any local core port accepts loopback connections. */
    private fun tunnelAlive(): Boolean {
        for (tp in tunnelPorts) {
            val ok = runCatching {
                java.net.Socket().use { s ->
                    s.connect(java.net.InetSocketAddress("127.0.0.1", tp.port), 400)
                    true
                }
            }.getOrDefault(false)
            if (ok) { aliveTunnel = tp; return true }
        }
        aliveTunnel = null
        return false
    }

    /** Tunnel client when the core is running, direct otherwise. */
    private fun pickClient(): OkHttpClient {
        if (!tunnelAlive()) return client
        println("[KUVA-DESKTOP][067] discovery rides tunnel port ${aliveTunnel?.port}")
        return aliveTunnel?.let { tunnelClients[it] } ?: client
    }
'@

$sIdx = $t.IndexOf($startA, [System.StringComparison]::Ordinal)
if ($sIdx -lt 0) { throw "ANCHOR NOT FOUND (engine start block)" }
$eIdx = $t.IndexOf($endA, [System.StringComparison]::Ordinal)
if ($eIdx -lt 0 -or $eIdx -lt $sIdx) { throw "ANCHOR NOT FOUND (engine end block)" }
$t = $t.Substring(0, $sIdx) + $newBlock + $t.Substring($eIdx + $endA.Length)
Write-Host "OK edit 1: tunnel client block -> multi-port"

$fetchA = @'
            val raw = try {
                source.fetch(pickClient())
            } catch (e: Exception) {
                if (!tunnelAlive()) throw e
                source.fetch(client)
'@

$fetchR = @'
            val raw = try {
                source.fetch(pickClient())
            } catch (e: Exception) {
                println("[KUVA-DESKTOP][067] tunnel fetch failed (${e.message}); retrying direct")
                if (!tunnelAlive()) throw e
                source.fetch(client)
'@

if ($t.IndexOf($fetchA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (fetch catch)" }
$t = $t.Replace($fetchA, $fetchR)
Write-Host "OK edit 2: fetch-failure console log"

Write-Norm $eng $t

# ---------- edit 3+4: FreeConfigUseCase.kt ----------
$uc = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\domain\usecase\FreeConfigUseCase.kt"
if (-not (Test-Path $uc)) { throw "missing: $uc" }
Copy-Item $uc "$uc.bak-067-$stamp"
$u = Read-Norm $uc

$sumA = @'
            _progress.value = _progress.value.copy(
                running = false, finished = true, cancelling = false,
                valid = results.sumOf { it.valid },
                errors = results.mapNotNull { r -> r.error?.let { "${r.source}: $it" } },
            )
'@

$sumR = @'
            // PATCH 067: the desktop UI shows no discovery report - print
            // the per-source outcome to the console so an empty search is
            // never silent (errors used to vanish inside progress.errors).
            results.forEach { r ->
                println("[KUVA-DESKTOP][067] ${r.source}: found=${r.found} valid=${r.valid} skippedDead=${r.skippedDead} err=${r.error ?: "-"}")
            }
            println("[KUVA-DESKTOP][067] search done: pool=${collected.size}")
            _progress.value = _progress.value.copy(
                running = false, finished = true, cancelling = false,
                valid = results.sumOf { it.valid },
                errors = results.mapNotNull { r -> r.error?.let { "${r.source}: $it" } },
            )
'@

if ($u.IndexOf($sumA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (usecase summary)" }
$u = $u.Replace($sumA, $sumR)
Write-Host "OK edit 3: per-source console report"

$impA = @'
            val added = if (toAdd.isEmpty()) 0 else repo.upsertAll(toAdd)
'@

$impR = @'
            val added = if (toAdd.isEmpty()) 0 else repo.upsertAll(toAdd)
            println("[KUVA-DESKTOP][067] dedupe: unique=${uniq.size} twinsSkipped=${uniq.size - toAdd.size} imported=$added")
'@

if ($u.IndexOf($impA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (usecase import)" }
$u = $u.Replace($impA, $impR)
Write-Host "OK edit 4: dedupe/import console report"

Write-Norm $uc $u

Write-Host ""
Write-Host "PATCH 067 applied."
Write-Host "backups: *.bak-067-$stamp"
Write-Host "--- test ---"
Write-Host "  1) connect the VPN (TUN mode)"
Write-Host "  2) .\gradlew.bat :composeApp:run"
Write-Host "  3) run the free-config search, watch the console for [067] lines"
