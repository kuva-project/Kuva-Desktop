package com.kuva.vpn.core.tunnel

import android.content.Context
import com.kuva.vpn.core.engine.CoreLogStore
import com.kuva.vpn.domain.model.Profile
import java.io.File
import java.net.InetAddress
import javax.inject.Singleton

/**
 * PATCH 053 (2026-12-12): automated Windows TUN - the recipe proven
 * manually on the user's machine: wintun adapter via tun2socks.exe,
 * static IP 198.18.0.1, HOST ROUTE for the active config's server IPs
 * via the real gateway (prevents the xray->TUN->xray death loop), then
 * the two /1 split routes. Everything is undone on stop, and a dirty
 * leftover from a crashed session is cleaned at startup.
 *
 * Requires the app to run elevated (requireAdministrator manifest,
 * shipped in the installer) - route/netsh fail with "requires elevation"
 * otherwise.
 */
@Singleton
class DesktopTunManager @javax.inject.Inject constructor() {

    @Volatile var tunActive: Boolean = false
        private set

    private var tunProcess: Process? = null
    private val addedHostRoutes = mutableListOf<String>()
    /** PATCH 074c: Swift loop-prevention routes (dest to mask), undone on stop. */
    private val addedSwiftRoutes = mutableListOf<Pair<String, String>>()
    private var mainGateway: String? = null
    // PATCH 053-c: DNS of the physical adapter is saved and swapped to
    // tunnel-safe resolvers while TUN is up (ISP DNS poisons blocked
    // domains -> fake IPs). Restored on stop.
    private var savedDns: String? = null
    private var mainAlias: String? = null
    /** PATCH 053-q: physical adapter whose IPv6 binding we turned off. */
    private var ipv6DisabledAlias: String? = null
    /** PATCH 053-t: shutdown cleanup hook installed once per JVM. */
    private var shutdownHookInstalled = false

    // ---------- helpers ----------

    private fun log(ctx: Context, msg: String) {
        CoreLogStore.append(ctx, "[tun] $msg")
        println("[KuvaTun] $msg")
    }

    private fun run(cmd: List<String>, timeoutMs: Long = 15_000): Pair<Int, String> {
        return try {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = StringBuilder()
            val t = Thread {
                try { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } catch (_: Exception) {}
            }
            t.isDaemon = true; t.start()
            if (!p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                p.destroyForcibly(); return -1 to "timeout"
            }
            t.join(1000)
            p.exitValue() to out.toString().trim()
        } catch (e: Exception) {
            -1 to (e.message ?: "error")
        }
    }

        private fun tunBin(ctx: Context): File? {
        val cwd = File("").absoluteFile
        val home = File(System.getProperty("user.home"), ".kuva-vpn/engines/tun")
        val dirs = mutableListOf(
            File("engines/tun"), File(cwd, "engines/tun"),
            File(cwd.parentFile, "engines/tun"), home,
        )
        // PATCH 053-x: packaged build (MSI/folder) - bundled resources dir
        System.getProperty("compose.application.resources.dir")?.let { r ->
            File(r).takeIf { it.exists() }?.walk()?.maxDepth(4)
                ?.filter { it.isDirectory && it.name == "tun" }
                ?.forEach { dirs.add(it) }
        }
        return dirs.map { File(it, "tun2socks.exe") }.firstOrNull { it.exists() }
    }

    /** Real default gateway (main route) - host routes must point here. */
    private fun detectGateway(): String? {
        val (rc, out) = run(listOf("route", "print", "-4"))
        if (rc != 0) return null
        for (l in out.lines()) {
            val t = l.trim().split(Regex("\\s+"))
            if (t.size >= 5 && t[0] == "0.0.0.0" && t[1] == "0.0.0.0" &&
                t[2].matches(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+")) && t[2] != "On-link"
            ) return t[2]
        }
        return null
    }

    private fun resolveServerIps(server: String): List<String> = try {
        InetAddress.getAllByName(server).filter { it.address.size == 4 }
            .map { it.hostAddress ?: "" }.filter { it.isNotBlank() }.distinct()
    } catch (_: Exception) { emptyList() }

    /** KuvaTun interface index (for explicit IF binding of the /1 routes). */
    private fun tunIfIndex(device: String): Int? = try {
        val (rc, out) = run(listOf("powershell", "-NoProfile", "-Command",
            "(Get-NetAdapter -Name $device -ErrorAction SilentlyContinue).ifIndex"))
        if (rc == 0) out.trim().toIntOrNull() else null
    } catch (_: Exception) { null }

    /** Interface IP owning the default route (the physical adapter). */
    private fun mainInterfaceIp(): String? {
        val (rc, out) = run(listOf("route", "print", "-4"))
        if (rc != 0) return null
        for (l in out.lines()) {
            val t = l.trim().split(Regex("\\s+"))
            if (t.size >= 5 && t[0] == "0.0.0.0" && t[1] == "0.0.0.0" &&
                t[2] != "On-link" && t[2].matches(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+"))
            ) return t[3]
        }
        return null
    }

    /** Verify the /1 routes really bind to the TUN interface (the bug 053-c
     *  fixes: Windows bound them to the PHYSICAL adapter -> traffic bypassed
     *  the tunnel entirely). Interface column of the /1 rows must be 198.18.0.1. */
    private fun splitRouteRows(): List<List<String>> {
        val (rc, out) = run(listOf("route", "print", "-4"))
        if (rc != 0) return emptyList()
        return out.lines().map { it.trim().split(Regex("\\s+")) }.filter {
            it.size >= 5 && ((it[0] == "0.0.0.0" && it[1] == "128.0.0.0") ||
                (it[0] == "128.0.0.0" && it[1] == "128.0.0.0"))
        }
    }

    private fun verifySplitRoutes(tunIp: String): Boolean =
        splitRouteRows().count { it[3] == tunIp } == 2

    /** PATCH 053-g: wintun adapters PERSIST across reboots and
     *  Remove-NetAdapter is not available on every Windows build (observed:
     *  cmdlet missing). Instead of fighting zombies we use a UNIQUE device
     *  name + UNIQUE tunnel IP per session, so a stale adapter can never
     *  collide with the new one (no "The object already exists", no netsh
     *  against a wrong adapter name). The listing stays for diagnostics. */
    private fun listStaleAdapters(ctx: Context) {
        val (rc, out) = run(listOf("powershell", "-NoProfile", "-Command",
            "Get-NetAdapter -Name '$DEVICE*' -ErrorAction SilentlyContinue | ForEach-Object { Write-Output (\$_.Name + ' idx=' + \$_.ifIndex + ' status=' + \$_.Status) }"))
        val listed = if (rc == 0) out.trim() else "(lookup failed)"
        log(ctx, "existing adapters: ${listed.ifBlank { "(none)" }}")
    }

    private fun ps(cmd: String): Pair<Int, String> =
        run(listOf("powershell", "-NoProfile", "-Command", cmd))
    /** PATCH 055: pre-generate the TUN identity so the CORE CONFIG (built
     *  before xray starts) and this route manager agree on adapter name/IP. */
    private var plannedDevice: String? = null
    private var plannedIp: String? = null
    fun planTun(): Pair<String, String> {
        val device = "KuvaTun" + ((System.currentTimeMillis() / 1000) % 86400)
        val oct3 = 2 + ((System.currentTimeMillis() / 1000).toInt() % 250)
        val ip = "198.18.$oct3.1"
        plannedDevice = device; plannedIp = ip
        return device to ip
    }
    // PATCH 074f: psiphon-reverse carrier rescue - in reverse mode the
    // meek carrier dials ARBITRARY CDN fronts (not loopback, not the WARP
    // ranges); when the /1 routes grab everything those sockets loop into
    // the TUN (meek -> TUN -> xray -> relay -> aether -> meek again) and
    // the whole aether process dies seconds after "socks5 listening"
    // (observed 2026-12-16 in-app; the same command was green in spike
    // with no TUN). Host-route the carrier's ESTABLISHED remote IPs via
    // the gateway, before the /1 rows and every 3s in the monitor.
    private fun carrierIps(ctx: Context): List<String> = try {
        val (rc, out) = ps(
            "(Get-NetTCPConnection -State Established -ErrorAction SilentlyContinue | " +
            "Where-Object { \$_.OwningProcess -in (Get-Process 'psiphon-tunnel-core','lyrebird' -ErrorAction SilentlyContinue).Id -and " +
            "\$_.RemoteAddress -notmatch '^(127\\.|::1|0\\.0\\.0\\.0$|::)' } | " +
            "Select-Object -ExpandProperty RemoteAddress -Unique) -join [Environment]::NewLine")
        if (rc != 0) emptyList()
        else out.lines().map { it.trim() }
            .filter { it.matches(Regex("^[0-9.]+$")) && !it.startsWith("127.") && it != "0.0.0.0" }
            .distinct()
    } catch (_: Exception) { emptyList() }

    private fun addCarrierRoutes(ctx: Context, gw: String) {
        val ips = carrierIps(ctx)
        if (ips.isEmpty()) return
        synchronized(addedHostRoutes) {
            for (ip in ips) {
                if (ip in addedHostRoutes) continue
                val (rc, o) = run(baseRoutePub(ip, gw))
                if (rc == 0) { addedHostRoutes.add(ip); log(ctx, "carrier host route $ip -> $gw (no-if)") }
                else log(ctx, "carrier host route $ip FAILED: $o")
            }
        }
    }
    /** gateway-only host route (053-j proven manual form), shared shapes */
    private fun baseRoutePub(dest: String, gwAddr: String): List<String> =
        mutableListOf("route", "add", dest, "mask", "255.255.255.255", gwAddr, "metric", "1")

    private fun swapDnsToTunnel(ctx: Context) {
        val ip = mainInterfaceIp() ?: run { log(ctx, "DNS swap skipped: no main interface"); return }
        // PATCH 062: alias lookup + DNS save + DNS set + IPv6 disable were
        // FOUR PowerShell spawns (~1-2s each); ONE spawn now returns a
        // pipe-parseable result line: OK|alias|savedDns|ipv6Disabled
        val (swrc, swout) = ps("\$alias = ((Get-NetIPAddress -IPAddress $ip -AddressFamily IPv4 -ErrorAction SilentlyContinue) | Select-Object -First 1).InterfaceAlias; if (-not \$alias) { Write-Output 'ERR|noalias' } else { \$saved = ((Get-DnsClientServerAddress -InterfaceAlias \$alias -AddressFamily IPv4 -ErrorAction SilentlyContinue) | Select-Object -First 1).ServerAddresses -join ','; Set-DnsClientServerAddress -InterfaceAlias \$alias -ServerAddresses 127.0.0.1; \$v6 = 0; try { Disable-NetAdapterBinding -Name \$alias -ComponentID ms_tcpip6 -ErrorAction Stop; \$v6 = 1 } catch { \$v6 = 0 }; Write-Output ('OK|' + \$alias + '|' + \$saved + '|' + \$v6) }")
        val swParts = if (swrc == 0)
            swout.trim().lines().firstOrNull { it.startsWith("OK|") }?.split("|") ?: emptyList()
        else emptyList()
        if (swParts.size < 4) { log(ctx, "DNS swap skipped: rc=$swrc out=$swout"); return }
        mainAlias = swParts[1]
        savedDns = swParts[2].ifBlank { null }
        val alias = swParts[1]
        // PATCH 054 (Happ-style tunnel DNS): system DNS = 127.0.0.1, served by the
// core's local dns-in inbound (dokodemo on loopback:53). The core resolves
// upstream over TCP THROUGH the tunnel (dns-module -> proxy), so ISP/Shecan
// poisoning can NEVER touch any domain. The 053-s Shecan host routes are
// gone: nothing is resolved outside the tunnel anymore.
        log(ctx, "DNS: '$alias' saved=[${savedDns ?: "dhcp-default"}] -> 127.0.0.1 (062: single spawn)")
        run(listOf("ipconfig", "/flushdns"))
        // PATCH 053-q: the TUN only carries IPv4 (/1 routes are v4). Without
        // this, the physical adapter keeps its IPv6 default route and v6-aware
        // apps (WhatsApp, Telegram) dial DIRECT v6 -> filtered -> hang ("chat
        // list never loads", "WhatsApp never opens"). Disable IPv6 on the
        // physical adapter for the session; restore on stop.
        ipv6DisabledAlias = if (swParts[3] == "1") alias else null
        log(ctx, "IPv6 on '$alias' ${if (ipv6DisabledAlias != null) "disabled for session (053-q, 062)" else "disable FAILED"}")
    }

    private fun restoreDns(ctx: Context) {
        val alias = mainAlias ?: return
        // PATCH 062: DNS restore + IPv6 re-enable in ONE PowerShell spawn.
        val reenableV6 = ipv6DisabledAlias == alias
        val (rrc, rout) = if (savedDns.isNullOrBlank())
            ps("if ('$reenableV6' -eq 'True') { Enable-NetAdapterBinding -Name '$alias' -ComponentID ms_tcpip6 -ErrorAction SilentlyContinue }; Set-DnsClientServerAddress -InterfaceAlias '$alias' -ResetServerAddresses")
        else
            ps("if ('$reenableV6' -eq 'True') { Enable-NetAdapterBinding -Name '$alias' -ComponentID ms_tcpip6 -ErrorAction SilentlyContinue }; Set-DnsClientServerAddress -InterfaceAlias '$alias' -ServerAddresses ${savedDns}")
        log(ctx, "DNS restored on '$alias' rc=$rrc ${rout.take(120)}")
        if (reenableV6) log(ctx, "IPv6 on '$alias' re-enabled (053-q via 062)")
        ipv6DisabledAlias = null
        mainAlias = null; savedDns = null
        run(listOf("ipconfig", "/flushdns"))
    }

    // ---------- lifecycle ----------

    fun isDirty(ctx: Context): Boolean {
        val (rc, out) = run(listOf("route", "print", "-4"))
        if (rc != 0) return false
        return out.lines().any {
            val t = it.trim().split(Regex("\\s+"))
            t.size >= 5 && t[0] == "0.0.0.0" && t[1] == "128.0.0.0"
        }
    }

    // 077: why the last start() attempt failed - shown in the UI error state
    var lastFailReason: String = "unknown reason"

    fun start(ctx: Context, profile: Profile, swiftRoutes: Boolean = false, psiphonCarrier: Boolean = false): Boolean {
        if (tunActive) return true
        // PATCH 053-t: a killed session (app closed without disconnect, crash,
        // reboot-less kill) leaves /1 routes pointing into a DEAD TUN -> total
        // traffic blackout with the app closed ("no traffic passes"). Self-heal
        // before anything: kill orphan tun2socks, delete /1 routes, disable
        // stale KuvaTun adapters (unique naming makes this always safe here).
        cleanupOrphans(ctx)
        // PATCH 055: no tun2socks - xray's tun inbound owns the adapter.
        val gw = detectGateway() ?: run {
            log(ctx, "no default gateway detected"); lastFailReason = "no default gateway detected"; return false
        }
        mainGateway = gw
        log(ctx, "gateway=$gw")
        // PATCH 062: diagnostics-only adapter listing skipped on the hot
        // path (one PowerShell spawn, 1-2s, no functional value here).
        // PATCH 053-g: unique device name + unique tunnel IP per session -
        // zombie adapters from old sessions hold "KuvaTun"/198.18.0.1 and made
        // netsh fail with "The object already exists" on the wrong adapter.
        val device = plannedDevice ?: run { log(ctx, "planTun() missing"); lastFailReason = "internal error (planTun missing)"; return false }
        val tunIp = plannedIp ?: run { log(ctx, "planTun() missing"); lastFailReason = "internal error (planTun missing)"; return false }

                // PATCH 055: xray creates the adapter and sets its IP itself
        // (settings.address) - just wait for it to register.
        var adapterUp = false
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            val (arc, aout) = ps("(Get-NetAdapter -Name '$device' -ErrorAction SilentlyContinue).Status")
            if (arc == 0 && aout.trim().contains("Up")) { adapterUp = true; break }
            Thread.sleep(400)
        }
        if (!adapterUp) {
            log(ctx, "xray tun adapter never came up (is wintun.dll next to xray.exe?)")
            stop(ctx); return false
        }
        // PATCH 053-c: let the adapter fully register BEFORE adding routes,
        // then bind every route explicitly to the TUN interface. Without the
        // explicit IF, Windows bound the /1 routes to the PHYSICAL adapter
        // (observed: gateway 198.18.0.1 via interface 192.168.0.119) and the
        // whole tunnel was silently bypassed.
        Thread.sleep(800)
        val ifIdx = tunIfIndex(device)
        log(ctx, "tun device=$device ip=$tunIp ifIndex=$ifIdx")
        fun baseRoute(dest: String, mask: String, gwAddr: String): MutableList<String> {
            val a = mutableListOf("route", "add", dest, "mask", mask, gwAddr)
            return a
        }
        fun withIf(a: MutableList<String>): List<String> =
            if (ifIdx != null) a + listOf("metric", "1", "if", ifIdx.toString()) else a + listOf("metric", "1")

        // 3) HOST ROUTE for the config server IPs (loop prevention)
        // PATCH 053-h: Cloudflare ROTATES the server's IPs between resolves;
        // any IP xray dials without a host route sends xray's own traffic into
        // the TUN (death loop -> nothing loads). Sample the pool 6x while the
        // network is still direct (pre-TUN), route them all.
        // PATCH 062: 6 sequential resolves + 5x300ms sleeps cost seconds on
        // every connect; the samples now run in PARALLEL (total cost = one
        // resolve). Missed rotation IPs self-heal via the 3s route monitor.
        // PATCH 063: 062 joined at 400ms but a real resolve often takes
        // longer -> pool EMPTY -> NO host routes -> xray's own traffic
        // entered the TUN (death loop, total blackout). Join generously
        // (4s each) and ALWAYS fall back to one blocking resolve before
        // giving up; if still empty, ABORT - never raise TUN without
        // server host routes.
        val pool = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val samplers = (1..6).map {
            Thread {
                try { pool.addAll(resolveServerIps(profile.address)) } catch (_: Exception) {}
            }.apply { isDaemon = true }
        }
        samplers.forEach { it.start() }
        samplers.forEach { it.join(4_000) }
        if (pool.isEmpty()) pool.addAll(resolveServerIps(profile.address))
        // 077: system DNS may be broken while the NIC still works - one
        // last-resort resolve against public resolvers before ABORTing.
        if (pool.isEmpty()) {
            listOf("1.1.1.1", "8.8.8.8").forEach { dns ->
                runCatching {
                    val (rc, out) = run(listOf("nslookup", profile.address, dns))
                    if (rc == 0) Regex("Address(?:es)?\\s*:?\\s*([0-9]{1,3}(?:\\.[0-9]{1,3}){3})")
                        .findAll(out).forEach { m ->
                            val ip = m.groupValues[1]
                            if (!ip.startsWith("127.") && ip != dns) pool.add(ip)
                        }
                }
            }
            if (pool.isNotEmpty()) log(ctx, "077: public-DNS fallback resolved ${profile.address} -> $pool")
        }
        val ips = LinkedHashSet<String>(pool)
        // PATCH 073h: loopback server addresses never get host routes -
        // a 127/32 row once broke the machine's whole loopback stack.
        ips.removeAll({ it.startsWith("127.") })
        // PATCH 073h: a loopback-only server (UR placeholder dials
        // 127.0.0.1) legitimately has an empty route pool - continue.
        val loopbackServer = pool.isNotEmpty() && ips.isEmpty()
        if (ips.isEmpty() && !loopbackServer) {
            lastFailReason = "server host could not be resolved (DNS)"
            log(ctx, "ABORT (063): could not resolve server host - TUN would death-loop")
            stop(ctx); return false
        }
        log(ctx, "server ip pool: $ips")
        if (ips.isEmpty()) log(ctx, "WARN: could not resolve ${profile.address} - TUN would loop for this server!")
        // PATCH 053-j: host routes follow the PROVEN MANUAL recipe - gateway
        // only, NO IF binding. 053-c bound them to the TUN interface, which
        // sent xray's own server traffic back into the TUN (tun2socks -> SOCKS
        // -> xray -> route says TUN again -> infinite loop -> every dial
        // hangs: curl timeouts, "nothing loads"). Only the /1 routes keep the
        // IF binding (they verify as On-link <tun-ip>).
        for (ip in ips) {
            val (rc, o) = run(baseRoute(ip, "255.255.255.255", gw))
            if (rc == 0) { addedHostRoutes.add(ip); log(ctx, "host route $ip -> $gw (no-if)") }
            else log(ctx, "host route $ip FAILED: $o")
        }
        // verify: the host-route rows must show the PHYSICAL interface, not the TUN
        val (prc, pout) = run(listOf("route", "print", "-4"))
        if (prc == 0) for (ip in ips) {
            val row = pout.lines().map { it.trim().split(Regex("\\s+")) }
                .firstOrNull { it.size >= 4 && it[0] == ip }
            if (row != null) log(ctx, "host row: ${row.joinToString(" ")}")
        }

        // PATCH 074c: Swift engine loop prevention - the Aether core dials
        // the Cloudflare WARP edges and API DIRECTLY; route them out via
        // the gateway BEFORE the /1 split routes grab everything, or
        // aether's probes and its live tunnel loop into the TUN (spike
        // 2026-12-16 T3: zero scan candidates under the tunnel).
        val swiftRouteTargets = if (swiftRoutes) listOf(
            "162.159.192.0" to "255.255.248.0",  // MASQUE/WG edges 162.159.192-199
            "188.114.96.0" to "255.255.252.0",   // WG edges 188.114.96-99
            "162.159.136.0" to "255.255.255.0",  // WARP API (api.devices)
        ) else emptyList()
        for ((dest, mask) in swiftRouteTargets) {
            val (src_rc, src_o) = run(baseRoute(dest, mask, gw))
            if (src_rc == 0) {
                synchronized(addedSwiftRoutes) { addedSwiftRoutes.add(dest to mask) }
                log(ctx, "swift route $dest/$mask -> $gw (no-if)")
            } else log(ctx, "swift route $dest FAILED: $src_o")
        }
        // PATCH 074f: carrier rescue BEFORE the /1 grab (see carrierIps).
        if (psiphonCarrier) addCarrierRoutes(ctx, gw)

        // 4) the /1 split routes grab the whole internet
        // PATCH 053-d: try (a) gateway+IF, then (b) gateway only - the exact
        // manual form proven on this machine ("route add ... 198.18.0.1" with
        // no IF bound correctly: Windows resolves 198.18.0.1 as on-link on
        // KuvaTun). Verify after each attempt and log the RAW rows so a
        // failure is never blind again.
        fun addSplit(withIdx: Boolean): Boolean {
            run(listOf("route", "delete", "0.0.0.0", "mask", "128.0.0.0"))
            run(listOf("route", "delete", "128.0.0.0", "mask", "128.0.0.0"))
            val a1 = if (withIdx) withIf(baseRoute("0.0.0.0", "128.0.0.0", tunIp))
                     else baseRoute("0.0.0.0", "128.0.0.0", tunIp) + listOf("metric", "1")
            val a2 = if (withIdx) withIf(baseRoute("128.0.0.0", "128.0.0.0", tunIp))
                     else baseRoute("128.0.0.0", "128.0.0.0", tunIp) + listOf("metric", "1")
            val (r1, o1) = run(a1)
            val (r2, o2) = run(a2)
            if (r1 != 0 || r2 != 0) { log(ctx, "/1 add failed (if=$withIdx): $o1 | $o2"); return false }
            Thread.sleep(500)
            val rows = splitRouteRows()
            rows.forEach { log(ctx, "/1 row: ${it.joinToString(" ")}") }
            return rows.count { it[3] == tunIp } == 2
        }
        var bound = addSplit(true)
        if (!bound) {
            log(ctx, "IF-bound attempt failed; trying manual-proven form (gateway only)")
            bound = addSplit(false)
        }
        if (!bound) {
            lastFailReason = "routes could not be verified"; log(ctx, "ABORT: /1 routes still on wrong interface"); stop(ctx); return false
        }
        tunActive = true
        installShutdownHook()
        // PATCH 053-p: swap system DNS to a CLEAN resolver (Shecan), reached
        // DIRECTLY via gateway-only host routes - not through the TUN, so no
        // 053-h-style loop. The gateway/ISP DNS poisons blocked domains (fake
        // IPs) and the tunnel then dials those fake IPs -> timeout. With the
        // clean resolver every domain resolves truly and the tunnel delivers.
        swapDnsToTunnel(ctx)

        // PATCH 053-h: route monitor - re-resolve every 3s and host-route any
        // NEW server IP within seconds, so a mid-session re-dial of xray to a
        // rotated Cloudflare IP can never loop again.
        val serverHost = profile.address
        Thread {
            while (tunActive) {
                try { Thread.sleep(3000) } catch (_: InterruptedException) { return@Thread }
                if (!tunActive) break
                val g = mainGateway ?: continue
                if (psiphonCarrier) addCarrierRoutes(ctx, g)   // PATCH 074f: rotated CDN fronts
                for (ip in resolveServerIps(serverHost)) {
                    if (!tunActive) break
                    if (ip.startsWith("127.")) continue   // PATCH 073h: never route loopback
                    synchronized(addedHostRoutes) {
                        if (ip !in addedHostRoutes) {
                            val (rc2, _) = run(baseRoute(ip, "255.255.255.255", g))
                            if (rc2 == 0) { addedHostRoutes.add(ip); log(ctx, "host route $ip -> $g (monitor, no-if)") }
                        }
                    }
                }
            }
        }.apply { isDaemon = true; name = "kuva-tun-route-monitor" }.start()

        log(ctx, "TUN UP (server host routes: $ips)")
        return true
    }

    /** PATCH 053-t: kill leftover tun2socks, clear grab-all routes, disable
     *  stale adapters. Only safe when no session is active (start() only). */
    private fun cleanupOrphans(ctx: Context) {
        run(listOf("taskkill", "/F", "/IM", "tun2socks.exe"))
        run(listOf("route", "delete", "0.0.0.0", "mask", "128.0.0.0"))
        run(listOf("route", "delete", "128.0.0.0", "mask", "128.0.0.0"))
        // PATCH 055-b: xray creates THIS session's adapter before start() -
        // never disable the planned one, only real leftovers.
        val skip = plannedDevice
        val (drc, dout) = if (skip != null)
            ps("Get-NetAdapter -Name '$DEVICE*' -ErrorAction SilentlyContinue | Where-Object { \$_.Name -ne '$skip' } | Disable-NetAdapter -Confirm:\$false")
        else
            ps("Get-NetAdapter -Name '$DEVICE*' -ErrorAction SilentlyContinue | Disable-NetAdapter -Confirm:\$false")

        log(ctx, "orphans cleaned rc=$drc $dout")
    }

    /** PATCH 053-t: if the app dies without stop() (window X, kill, crash),
     *  a shutdown hook still clears routes/tun2socks/DNS/IPv6 so the machine
     *  is never left blackholed with the app closed. */
    private fun installShutdownHook() {
        if (shutdownHookInstalled) return
        shutdownHookInstalled = true
        val hook = Thread {
            try {
                run(listOf("route", "delete", "0.0.0.0", "mask", "128.0.0.0"))
                run(listOf("route", "delete", "128.0.0.0", "mask", "128.0.0.0"))
                for (ip in addedHostRoutes.toList())
                    run(listOf("route", "delete", ip, "mask", "255.255.255.255"))
                for ((d, m) in addedSwiftRoutes.toList())
                    run(listOf("route", "delete", d, "mask", m))
                run(listOf("taskkill", "/F", "/IM", "tun2socks.exe"))
                // PATCH 053-u: the live core is also our child; without this
                // it leaks after a hard app close (observed: xray.exe alive,
                // everything else clean).
                run(listOf("taskkill", "/F", "/IM", "xray.exe"))
                val v6 = ipv6DisabledAlias
                if (v6 != null) ps("Enable-NetAdapterBinding -Name '$v6' -ComponentID ms_tcpip6")
                val m = mainAlias
                if (m != null) {
                    if (savedDns.isNullOrBlank())
                        ps("Set-DnsClientServerAddress -InterfaceAlias '$m' -ResetServerAddresses")
                    else
                        ps("Set-DnsClientServerAddress -InterfaceAlias '$m' -ServerAddresses ${savedDns}")
                }
                run(listOf("ipconfig", "/flushdns"))
            } catch (_: Exception) {}
        }
        hook.name = "kuva-tun-shutdown-cleanup"
        hook.isDaemon = false
        Runtime.getRuntime().addShutdownHook(hook)
    }

    fun stop(ctx: Context) {
        // /1 routes - full-mask form; the /1 form does not match on delete
        run(listOf("route", "delete", "0.0.0.0", "mask", "128.0.0.0"))
        run(listOf("route", "delete", "128.0.0.0", "mask", "128.0.0.0"))
        // host routes
        for (ip in addedHostRoutes) {
            run(listOf("route", "delete", ip, "mask", "255.255.255.255"))
        }
        addedHostRoutes.clear()
        // PATCH 074c: undo the Swift WARP-range routes
        for ((d, m) in addedSwiftRoutes) {
            run(listOf("route", "delete", d, "mask", m))
        }
        synchronized(addedSwiftRoutes) { addedSwiftRoutes.clear() }
        tunProcess?.destroyForcibly(); tunProcess = null
        tunActive = false
        restoreDns(ctx)
        log(ctx, "TUN DOWN")
    }

    companion object {
        /** Base name; each session appends a unique suffix (PATCH 053-g). */
        private const val DEVICE = "KuvaTun"

        /** PATCH 053-s: Shecan - unpoisoned for general domains, host-routed
         *  DIRECT so queries never enter the TUN (UDP via SOCKS is dead). */
        private val DNS_SERVERS = listOf("178.22.122.100", "178.22.122.101")
    }
}
