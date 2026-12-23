package com.kuva.vpn.core.service

import android.content.Context
import com.kuva.vpn.core.config.XrayConfigBuilder
import com.kuva.vpn.core.engine.DesktopCoreController
import com.kuva.vpn.core.engine.EngineDirs
import com.kuva.vpn.core.engine.XrayCoreManager
import com.kuva.vpn.core.engine.SwiftCoreManager
import com.kuva.vpn.core.engine.UrnetCoreManager
import com.kuva.vpn.core.stats.TrafficStatsCollector
import com.kuva.vpn.data.settings.SettingsRepository
import com.kuva.vpn.domain.model.ConnectionState
import com.kuva.vpn.domain.model.ExitIpInfo
import com.kuva.vpn.domain.model.Profile
import com.kuva.vpn.domain.repository.ConnectionRepository
import com.kuva.vpn.domain.repository.ProfileRepository
import com.kuva.vpn.ui.notifications.VpnNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP KuvaVpnService: same public surface (start/stop/ACTION_DISCONNECT)
// and the same state machine as the Android service, but the tunnel is the
// xray.exe subprocess serving SOCKS 10808 / HTTP 10809 on loopback - the
// OS proxy (or apps pointed at it) replaces the Android TUN.
@Singleton
class KuvaVpnService @Inject constructor(
    private val xray: XrayCoreManager,
    private val settings: SettingsRepository,
    private val profileRepo: ProfileRepository,
    private val connectionRepo: ConnectionRepository,
    private val notifier: VpnNotifier,
    private val statsCollector: TrafficStatsCollector,
    private val exitIpChecker: com.kuva.vpn.core.diagnostics.ExitIpChecker,
    private val tunManager: com.kuva.vpn.core.tunnel.DesktopTunManager,
) {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // PATCH 053: clean a crashed session's leftover routes at startup
    init {
        runCatching {
            if (tunManager.isDirty(android.content.Context())) {
                tunManager.stop(android.content.Context())
            }
        }
    }
    private var controller: DesktopCoreController? = null
    private var exitJob: Job? = null

    // PATCH 074n: this attempt's generation; state writes go out ONLY while
    // the attempt is still the current one (stop() bumps the epoch).
    @Volatile var myEpoch: Long = 0L
    private fun alive() = myEpoch == sessionEpoch
    private fun gset(s: ConnectionState) { if (alive()) connectionRepo.setState(s) }

    private fun startVpn(profile: Profile) {
        connectionRepo.setActiveProfile(profile)
        // PATCH 060: wipe the previous config's Exit IP right away so the
        // location card never shows the OLD session's country.
        connectionRepo.clearExitIp()
        // PATCH 061: make startVpn idempotent - switching while Connected
        // used to leave the PREVIOUS session's TUN adapter, counter-proxy
        // listeners and stats loop alive alongside the new one.
        runCatching { tunManager.stop(android.content.Context()) }
        statsCollector.stop()
        stopCounterProxy()
        gset(ConnectionState.Connecting(profile.name, profile.id))
        if (alive()) notifier.notifyConnecting(profile.name)
        com.kuva.vpn.core.engine.ConnectProgress.set(5)

        val s = settings.current
        // PATCH 055-c: a leaked xray.exe from a previous session/crash keeps
        // the core ports bound (observed: "bind: Only one usage of each
        // socket address" on 10838 -> fresh core DIED at start, tun inbound
        // never existed, adapter never came up, while the STALE core kept
        // serving the app-facing proxy -> "connected" with the OLD config).
        // Kill OUR stale cores first (config paths contain "kuva"; foreign
        // cores like Happ/v2rayN are untouched). cleanupOrphans runs later,
        // after the core start - too late for the bind.
        runCatching {
            ProcessBuilder("powershell", "-NoProfile", "-Command",
                "Get-CimInstance Win32_Process -Filter \"Name='xray.exe'\" | Where-Object { \$_.CommandLine -like '*kuva*' } | ForEach-Object { Stop-Process -Id \$_.ProcessId -Force }; foreach (\$p in 10838,10839,53) { try { \$c = Get-NetTCPConnection -LocalPort \$p -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1; if (\$c) { \$pn = (Get-Process -Id \$c.OwningProcess -ErrorAction SilentlyContinue).ProcessName; if (\$pn -eq 'xray') { Stop-Process -Id \$c.OwningProcess -Force -ErrorAction SilentlyContinue } } } catch {} }; \$free = \$false; for (\$i = 0; \$i -lt 20; \$i++) { if (-not (Get-NetTCPConnection -LocalPort 10838,10839 -State Listen -ErrorAction SilentlyContinue)) { \$free = \$true; break }; Start-Sleep -Milliseconds 250 }; if (-not \$free) { exit 1 }")
                .start().waitFor().also { krc ->
                    if (krc != 0) com.kuva.vpn.core.engine.CoreLogStore.append(
                        android.content.Context(), "[PATCH 060] stale-core kill could not free core ports (rc=$krc)")
                }
        }
        // PATCH 073: engine dispatch - "urnet" starts the URnetwork core and
        // xray keeps the TUN relaying to it; other modes stay classic xray.
        if (s.engineMode == "urnet") return startUrnetsRelayVpn(profile)
        // PATCH 074c: Swift engine dispatch - the Aether core serves a
        // local SOCKS the relay forwards into; xray keeps the TUN.
        if (s.engineMode == "swift") return startSwiftsRelayVpn(profile)
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            gset(ConnectionState.Error("xray binary not found in engines/xray/"))
            return
        }
        // PATCH 055: with full-system TUN the CORE owns the adapter (xray tun
        // inbound, Happ parity) - plan the identity BEFORE building the config.
        var tunDev: String? = null; var tunIp: String? = null
        if (s.desktopTun) { val p = tunManager.planTun(); tunDev = p.first; tunIp = p.second }
        val cfg = XrayConfigBuilder.build(
            profile,
            XrayConfigBuilder.Options(
            tunDevice = tunDev, tunIp = tunIp,
                // core binds +30/+31; the byte-counting proxy serves the
                // app-facing 10808/10809 (desktop rule) and forwards here
                socksPort = s.socksPort + 30,
                httpPort = s.socksPort + 31,
                dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "1.1.1.1"),
                bypassLan = s.bypassLan,
                bypassIran = s.bypassIran,
                logDir = File(android.content.DesktopCtx.cache, "logs").absolutePath,
                // PATCH 086: break the direct-egress loop under TUN
                directBindIp = if (s.desktopTun) lanBindIp().ifEmpty { null } else null,
            ),
        )
        com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "config prepared")
        com.kuva.vpn.core.engine.ConnectProgress.set(30)
        val controller = DesktopCoreController(object : com.kuva.vpn.core.engine.KuvaCoreCallback() {
            override fun onEmitStatus(p0: Long, p1: String?): Long {
                p1?.let { com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), it) }
                return 0
            }
        })
        val rc = controller.startLoop(cfg, -1)
        if (rc != 0L || !waitSocks(s.socksPort + 30, timeoutMs = 12_000)) {
            controller.stopLoop()
            gset(ConnectionState.Error("xray core failed to start - see log viewer"))
            if (alive()) notifier.notifyError("core failed")
            return
        }
        this.controller = controller
        com.kuva.vpn.core.engine.ConnectProgress.set(60)
        // PATCH 053: full-system TUN (route the whole OS through the core)
        if (s.desktopTun) {
            val ok = tunManager.start(android.content.Context(), profile)
                        if (!ok) {
                gset(ConnectionState.Error("TUN failed - ${tunManager.lastFailReason}"))
                if (alive()) notifier.notifyError("tunnel failed")
                controller.stopLoop()
                return
            }
        }
        com.kuva.vpn.core.engine.ConnectProgress.set(80)
        gset(ConnectionState.Connected(profile.name, profile.id))
        if (alive()) notifier.notifyConnected(profile.name)

        // verified exit IP - same contract as the Android service
        exitJob?.cancel()
        exitJob = serviceScope.launch {
            // PATCH 059-b: retry until success - lookup fires right after
            // connect, often BEFORE the counter proxy listens; a single
            // failure stuck Exit IP (and the location card) forever.
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(3_000)
                info = exitIpChecker.lookup(s.socksPort)
                tries++
            }
            // PATCH 061: publish each verified lookup immediately instead of
            // only after the retry loop ends (cards used to lag ~2 minutes
            // or stay blank when the loop kept failing).
            if (info != null) connectionRepo.setExitIp(info)
            else com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[PATCH 061] exit IP lookup failed after 12 tries")
        }
        statsCollector.start()
        startLivePingSampler(s.socksPort)
        startCounterProxy(s.socksPort, s.socksPort + 30, s.socksPort + 1, s.socksPort + 31)
    }

    // ---------- live traffic: transparent byte-counting proxy ----------
    // The desktop tunnel has NO kernel counters (Android used hev) and the
    // core's gRPC stats API would need a full h2 client - so we count at the
    // socket edge instead: the app-facing live ports (10808/10809, desktop
    // rule) are OUR listeners that forward raw TCP to the core on internal
    // ports (+30/+31). Client->core bytes = upload, core->client = download.
    private var proxyJob: Job? = null
    private val listeners = mutableListOf<java.net.ServerSocket>()

    // PATCH 074o: live speed. The desktop counter proxy only wrote session
    // totals - upSpeedBps/downSpeedBps stayed 0 (Android gets them from
    // Tun2Socks.stats(), which does not exist on desktop). The sampler below
    // diffs the cumulative counters once a second for ALL engines.
    private val cntUp = java.util.concurrent.atomic.AtomicLong(0)
    private val cntDown = java.util.concurrent.atomic.AtomicLong(0)
    private var speedJob: Job? = null

    // PATCH 074r: TUN-adapter byte source. With the full-system TUN up,
    // browsing traffic enters through the KuvaTun adapter and NEVER touches
    // the 10808 loopback listeners, so the counter proxy saw zero bytes and
    // the live/cumulative cards stayed at 0 (Tun2Socks.stats() is a desktop
    // no-op). Sampled once per tick with a single-shot PowerShell that has
    // NO loop and NO dollar variables - and every failure path is logged.
    private val tunUp = java.util.concurrent.atomic.AtomicLong(0)
    private val tunDown = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var tunSampleLogged = false

    // PATCH 073: URnetwork engine path - the Go core serves a local SOCKS
    // (socksPort+40) whose connections dial through URnetwork providers;
    // xray stays the TUN owner and relays everything to that port.
    private fun startUrnetsRelayVpn(profile: Profile) {
        val s = settings.current
        val urnet = com.kuva.vpn.di.DesktopGraph.graph.urnet
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            gset(ConnectionState.Error("xray binary not found in engines/xray/"))
            return
        }
        if (EngineDirs.urnetBinary() == null) {
            gset(ConnectionState.Error("urnet core not found in engines/urnet/"))
            return
        }
        val relayPort = s.socksPort + 40
        com.kuva.vpn.core.engine.CoreLogStore.append(
            android.content.Context(), "[urnet] starting core, local socks $relayPort")
        // PATCH 073m: send the picked exit country (urnet_country) to the
        // core via -location; null/blank = best available (UI default).
        
val locJson = urnet.locationForCountry(android.content.Context(), s.urnetCountry)
        
// PATCH 073p: the admin-spawned core hides its CommandLine from a
// non-admin terminal - log the resolved JSON head instead. NULL here
// means the cache/settings chain failed and the core silently goes
// best-available (US).

com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "[urnet] exit country: " + s.urnetCountry.ifBlank { "auto" } + " json=" + (locJson?.take(64) ?: "NULL"))
        
if (!urnet.start(android.content.Context(), relayPort, locJson)) {
            gset(ConnectionState.Error(
                "URnetwork core failed: " + (urnet.lastError ?: "unknown")))
            if (alive()) notifier.notifyError("urnet core failed")
            return
        }
        com.kuva.vpn.core.engine.ConnectProgress.set(25)
        urnet.onExited = {
            com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "[urnet] core exited")
        }
        if (!urnet.awaitSocksReady(90_000)) {
            urnet.stop()
            gset(ConnectionState.Error(
                "URnetwork core did not become ready: " + (urnet.lastError ?: "timeout")))
            if (alive()) notifier.notifyError("urnet failed")
            return
        }
        var tunDev: String? = null; var tunIp: String? = null
        if (s.desktopTun) { val p = tunManager.planTun(); tunDev = p.first; tunIp = p.second }
        val cfg = XrayConfigBuilder.build(
            profile,
            XrayConfigBuilder.Options(
                tunDevice = tunDev, tunIp = tunIp,
                socksPort = s.socksPort + 30,
                httpPort = s.socksPort + 31,
                // PATCH 073g2: plain values - the builder prefixes tcp:// itself
                // (073g's explicit prefix produced tcp://tcp://... and xray
                // rejected the config at boot, killing the healthy URnet core).
                
// PATCH 073i: port-53 upstream dies inside the relay (xray_error:
// "failed to read response length" on tcp://1.1.1.1:53 - URnet
// exits block 53). DoH rides 443 which crosses the relay (curl 204).

dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "https://1.1.1.1/dns-query"),
                bypassLan = s.bypassLan,
                bypassIran = s.bypassIran,
                logDir = File(android.content.DesktopCtx.cache, "logs").absolutePath,
                relaySocksPort = relayPort,
                // PATCH 086: break the direct-egress loop under TUN
                directBindIp = if (s.desktopTun) lanBindIp().ifEmpty { null } else null,
            ),
        )
        com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "config prepared (relay->urnet)")
        com.kuva.vpn.core.engine.ConnectProgress.set(55)
        val controller = DesktopCoreController(object : com.kuva.vpn.core.engine.KuvaCoreCallback() {
            override fun onEmitStatus(p0: Long, p1: String?): Long {
                p1?.let { com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), it) }
                return 0
            }
        })
        val rc = controller.startLoop(cfg, -1)
        if (rc != 0L || !waitSocks(s.socksPort + 30, timeoutMs = 12_000)) {
            controller.stopLoop()
            urnet.stop()
            gset(ConnectionState.Error("xray core failed to start - see log viewer"))
            if (alive()) notifier.notifyError("core failed")
            return
        }
        this.controller = controller
        com.kuva.vpn.core.engine.ConnectProgress.set(70)
        if (s.desktopTun) {
            // 078 v2: URnet is configless - it never dials the selected
            // profile's server, so resolving it here only aborts gool/urnet
            // when a stale config has a dead domain. Loopback placeholder.
            val ok = tunManager.start(android.content.Context(), placeholderProfile("urnet"))
            if (!ok) {
                gset(ConnectionState.Error("TUN failed - ${tunManager.lastFailReason}"))
                if (alive()) notifier.notifyError("tunnel failed")
                controller.stopLoop()
                urnet.stop()
                this.controller = null
                return
            }
        }
        // PATCH 073z9: real exit latency for the Ping card - urnet has no
        // profile for the config tester, so measure the actual round trip:
        // a SOCKS TCP-connect to 1.1.1.1:443 through the relay every 10 s.
        serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            while (controller == null) { kotlinx.coroutines.delay(500) }
            val pingProxy = java.net.Proxy(
                java.net.Proxy.Type.SOCKS,
                java.net.InetSocketAddress("127.0.0.1", relayPort),
            )
            while (isActive) {
                kotlinx.coroutines.delay(30_000)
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
        // PATCH 073x3: live Download/Upload cards for the urnet engine -
        // the core emits cumulative byte stats every second
        // ([ur] ev {"t":"stats","up":..,"down":..}), the manager holds
        // them in upBytes/downBytes; diff them into the repository so the
        // dashboard cards move like the xray counter-proxy path.
        serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var lastUp = urnet.upBytes
            var lastDown = urnet.downBytes
            while (controller == null) { kotlinx.coroutines.delay(500) }
            while (isActive) {
                kotlinx.coroutines.delay(1000)
                if (connectionRepo.state.value !is ConnectionState.Connected) break
                val up = urnet.upBytes
                val down = urnet.downBytes
                if (up > lastUp || down > lastDown) {
                    val dUp = up - lastUp
                    val dDown = down - lastDown
                    connectionRepo.updateStats {
                        it.copy(
                            totalUpBytes = it.totalUpBytes + dUp,
                            totalDownBytes = it.totalDownBytes + dDown,
                        )
                    }
                }
                lastUp = up
                lastDown = down
            }
        }
        // PATCH 073x: the button goes green when the FIRST provider actually
        // connects (urnet.provConnected >= 1), not when the relay socket is
        // ready. 60 s fallback keeps the UI honest without locking it -
        // traffic already crosses the relay while providers come up.
        serviceScope.launch {
            val deadline = System.currentTimeMillis() + 60_000L
            while (urnet.provConnected < 1 && System.currentTimeMillis() < deadline) {
                kotlinx.coroutines.delay(250)
            }
            if (controller != null) {
                com.kuva.vpn.core.engine.ConnectProgress.set(100)
                gset(ConnectionState.Connected(profile.name, profile.id))
                if (alive()) notifier.notifyConnected(profile.name)
            }
        }
        exitJob?.cancel()
        exitJob = serviceScope.launch {
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(3_000)
                info = exitIpChecker.lookup(s.socksPort)
                tries++
            }
            if (info != null) connectionRepo.setExitIp(info)
            // 079: exit-IP sentinel - the 2-minute retry window is often
            // not enough on slow networks; while Connected and still no
            // exit IP, keep re-checking every 30 s instead of giving up.
            if (info == null) {
                while (isActive &&
                    connectionRepo.state.value is ConnectionState.Connected) {
                    delay(30_000)
                    val again = exitIpChecker.lookup(s.socksPort)
                    if (again != null) {
                        connectionRepo.setExitIp(again)
                        break
                    }
                }
            }
        }
        statsCollector.start()
        startLivePingSampler(s.socksPort)
        startCounterProxy(s.socksPort, s.socksPort + 30, s.socksPort + 1, s.socksPort + 31)
    }

    // PATCH 074c: Swift engine path - the Aether core serves a local SOCKS
    // (socksPort+40) from the direct network (it bootstrap-scans itself),
    // xray stays the TUN owner and relays everything to that port.
    // Loop prevention lives in DesktopTunManager: swiftRoutes=true adds
    // gateway routes for the Cloudflare WARP ranges BEFORE the /1 split
    // (spike 2026-12-16 T3: without them aether found zero candidates).
    private fun startSwiftsRelayVpn(profile: Profile) {
        val s = settings.current
        val swift = com.kuva.vpn.di.DesktopGraph.graph.swift
        if (!swift.isAvailable(android.content.Context())) {
            gset(ConnectionState.Error("swift core not found in engines/swift/"))
            if (alive()) notifier.notifyError("swift failed")
            return
        }
        // PATCH 074e: psiphon chain semantics - aether serves the psiphon
        // exit on its OWN port; the main socks keeps the tunnel exit (spike:
        // main=GB gool, psiphon-bind=ES). Chain mode must relay to the
        // PSIPHON port so the user exit is psiphon; reverse keeps the warp
        // exit on the main port (psiphon only carries the dial).
        val corePort = s.socksPort + 40
        val psiphonPort = s.socksPort + 42
        val relayPort = if (s.swiftPsiphon && s.swiftPsiphonMode == "chain") psiphonPort else corePort
        com.kuva.vpn.core.engine.CoreLogStore.append(
            android.content.Context(), "[swift] starting core, local socks $relayPort")
        com.kuva.vpn.core.engine.ConnectProgress.set(10)
        // PATCH 074c: spike-proven profiles (2026-12-16): masque-h2 balanced
        // default, wg fast path, gool with a foreign exit pin (!IR).
        val args = mutableListOf<String>()
        when (s.swiftTransport) {
            "wireguard" -> {
                args.add("--wg")
            }
            "gool" -> {
                args.add("--gool"); args.add("--h2")
                // PATCH 074g: a pinned country rides BOTH flags - --nat64
                // restricts the scan to NAT64s there, --exit-loc enforces it
                // through the finished tunnel (and rechecks every minute).
                // Auto keeps the old !IR-any-foreign behavior.
                val gc = s.goolCountry.uppercase()
                if (gc in setOf("GB", "NL", "FI", "US")) {
                    args.add("--nat64"); args.add(gc)
                    args.add("--exit-loc"); args.add(gc)
                } else {
                    args.add("--exit-loc"); args.add("!IR")
                }
            }
            else -> {
                args.add("--masque")
                if (s.swiftH3) args.add("--h3") else args.add("--h2")
            }
        }
        // 074v: noize profile - auto keeps the spike-proven per-transport
        // defaults (wg balanced, masque/gool firewall = the 074c matrix);
        // anything else passes the user pick straight to --noize
        when (s.swiftNoizeMode) {
            "auto", "" -> when (s.swiftTransport) {
                "wireguard" -> { args.add("--noize"); args.add("balanced") }
                else -> { args.add("--noize"); args.add("firewall") }
            }
            else -> { args.add("--noize"); args.add(s.swiftNoizeMode) }
        }
        // 074u: user-selected aether scan mode (default balanced = old behavior)
        args.add("--scan"); args.add(s.swiftScanMode)
        args.add("-4")
        if (s.swiftFragment && s.swiftTransport != "wireguard") args.add("--fragment")
        if (s.swiftSni.isNotBlank() && s.swiftTransport == "masque") {
            args.add("--masque-sni"); args.add(s.swiftSni)
        }
        if (s.swiftTransport != "masque") {
            args.add("--keepalive"); args.add(s.swiftKeepalive.toString())
        }
        if (s.swiftPsiphon) {
            args.add("--psiphon")
            args.add("--psiphon-bind"); args.add("127.0.0.1:$psiphonPort")
            if (s.swiftPsiphonMode == "reverse" && s.swiftTransport != "wireguard") {
                args.add("--psiphon-reverse")
            }
            if (s.swiftPsiphonCountry.isNotBlank()) {
                args.add("--psiphon-region"); args.add(s.swiftPsiphonCountry)
            }
        }
        swift.onExited = {
            com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[swift] core exited")
        }
        swift.onGatePoisoned = {
            com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[swift] gate poisoned - fresh scan next start")
            swift.clearGatewayCache(android.content.Context())
        }
        // PATCH 074d: scan progress must be VISIBLE - a 2-3 minute balanced
        // scan looked dead from outside. The manager filters meaningful
        // lines (hunting/candidate/validated/listening/exit/errors).
        swift.onLine = { line ->
            com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[swift] $line")
        }
                // PATCH 074e2: aether's MAIN bind must always be the tunnel port;
        // only the relay (xray outbound + exit-ip poll) picks psiphon in
        // chain. Passing relayPort here bound the tunnel AND psiphon
        // listeners to the same port -> os error 10048, instant death.
        if (!swift.start(android.content.Context(), corePort, *args.toTypedArray())) {
            gset(ConnectionState.Error("Swift core failed to start - see Swift log"))
            if (alive()) notifier.notifyError("swift failed")
            return
        }
        // aether validates the data plane BEFORE it exposes the socks port,
        // so socks-ready == tunnel-ready (spike: validated, then listening).
        com.kuva.vpn.core.engine.ConnectProgress.set(40)
        if (!swift.awaitSocksReady(300_000)) {
            swift.stop()
            gset(ConnectionState.Error("Swift tunnel did not come up - see Swift log"))
            if (alive()) notifier.notifyError("swift failed")
            return
        }
        com.kuva.vpn.core.engine.ConnectProgress.set(60)
        // PATCH 074e: chain mode - the user exit IS the psiphon layer;
        // give it a window to become ready before declaring Connected
        // (spike: psiphon was ready ~2s after the tunnel, from Iran).
        if (s.swiftPsiphon && s.swiftPsiphonMode == "chain") {
            val psDeadline = System.currentTimeMillis() + 120_000L
            while (!swift.psiphonReady && System.currentTimeMillis() < psDeadline) {
                Thread.sleep(500)
            }
            if (!swift.psiphonReady) {
                swift.stop()
                gset(ConnectionState.Error("Psiphon inside the tunnel did not become ready in time"))
                if (alive()) notifier.notifyError("swift failed")
                return
            }
            com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[swift] psiphon ready, exit=" + swift.exitCountry + " " + swift.exitIp)
        }
        com.kuva.vpn.core.engine.CoreLogStore.append(
            android.content.Context(),
            "[swift] core ready, exit=" + swift.exitCountry + " " + swift.exitIp)
        com.kuva.vpn.core.engine.ConnectProgress.set(70)
        var tunDev: String? = null; var tunIp: String? = null
        if (s.desktopTun) { val p = tunManager.planTun(); tunDev = p.first; tunIp = p.second }
        val cfg = XrayConfigBuilder.build(
            profile,
            XrayConfigBuilder.Options(
                tunDevice = tunDev, tunIp = tunIp,
                socksPort = s.socksPort + 30,
                httpPort = s.socksPort + 31,
                // PATCH 073i lesson: relay paths must use DoH on 443
                dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "https://1.1.1.1/dns-query"),
                bypassLan = s.bypassLan,
                bypassIran = s.bypassIran,
                logDir = File(android.content.DesktopCtx.cache, "logs").absolutePath,
                relaySocksPort = relayPort,
                // PATCH 086: break the direct-egress loop under TUN
                directBindIp = if (s.desktopTun) lanBindIp().ifEmpty { null } else null,
            ),
        )
        com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "config prepared (relay->swift)")
        com.kuva.vpn.core.engine.ConnectProgress.set(75)
        val controller = DesktopCoreController(object : com.kuva.vpn.core.engine.KuvaCoreCallback() {
            override fun onEmitStatus(p0: Long, p1: String?): Long {
                p1?.let { com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), it) }
                return 0
            }
        })
        val rc = controller.startLoop(cfg, -1)
        if (rc != 0L || !waitSocks(s.socksPort + 30, timeoutMs = 12_000)) {
            controller.stopLoop()
            swift.stop()
            gset(ConnectionState.Error("xray core failed to start - see log viewer"))
            if (alive()) notifier.notifyError("core failed")
            return
        }
        this.controller = controller
        com.kuva.vpn.core.engine.ConnectProgress.set(85)
        if (s.desktopTun) {
            // PATCH 074f: in reverse mode the psiphon carrier dials out DIRECTLY -
        // its remote IPs must be host-routed or the /1 rows kill the carrier.
        val psCarrier = s.swiftPsiphon && s.swiftPsiphonMode == "reverse"
        // 078: the Swift core never dials the selected profile's server - it
// bootstrap-scans Cloudflare itself. Resolving that profile's host here
// aborted gool whenever the stale selected config had a dead domain.
// Loopback placeholder: 073h skips its host routes; swiftRoutes and
// psiphonCarrier do the real routing.
        val ok = tunManager.start(android.content.Context(), placeholderProfile("swift"), swiftRoutes = true, psiphonCarrier = psCarrier)
            if (!ok) {
                gset(ConnectionState.Error("TUN failed - ${tunManager.lastFailReason}"))
                if (alive()) notifier.notifyError("tunnel failed")
                controller.stopLoop()
                swift.stop()
                return
            }
        }
        com.kuva.vpn.core.engine.ConnectProgress.set(100)
        gset(ConnectionState.Connected(profile.name, profile.id))
        if (alive()) notifier.notifyConnected(profile.name)
        exitJob?.cancel()
        exitJob = serviceScope.launch {
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(3_000)
                info = exitIpChecker.lookup(s.socksPort)
                tries++
            }
            if (info != null) connectionRepo.setExitIp(info)
            // 079: exit-IP sentinel - the 2-minute retry window is often
            // not enough on slow networks; while Connected and still no
            // exit IP, keep re-checking every 30 s instead of giving up.
            if (info == null) {
                while (isActive &&
                    connectionRepo.state.value is ConnectionState.Connected) {
                    delay(30_000)
                    val again = exitIpChecker.lookup(s.socksPort)
                    if (again != null) {
                        connectionRepo.setExitIp(again)
                        break
                    }
                }
            }
        }
        statsCollector.start()
        startLivePingSampler(s.socksPort)
        startCounterProxy(s.socksPort, s.socksPort + 30, s.socksPort + 1, s.socksPort + 31)
    }

    // 080: unified live-ping sampler - every engine path gets the same
    // 30 s TCP-connect probe through the tunnel (073z9 pattern, formerly
    // urnet-only at 10 s). Publishes only real values (1..4999 ms) and
    // stops when the state leaves Connected.
    private var pingJob: kotlinx.coroutines.Job? = null
    // 096: stall watchdog state - reset on every sampler start (per connect)
    private var pingFailStreak = 0
    private var stallHandled = false
    private fun startLivePingSampler(port: Int) {
        pingJob?.cancel()
        pingFailStreak = 0
        stallHandled = false
        pingJob = serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val proxy = java.net.Proxy(
                java.net.Proxy.Type.SOCKS,
                java.net.InetSocketAddress("127.0.0.1", port),
            )
            while (isActive) {
                // 082: first probe fires immediately, then every 30 s
                if (connectionRepo.state.value !is ConnectionState.Connected) break
                val t0 = System.currentTimeMillis()
                val ms = runCatching {
                    val sock = java.net.Socket(proxy)
                    sock.connect(java.net.InetSocketAddress("1.1.1.1", 443), 5000)
                    sock.close()
                    (System.currentTimeMillis() - t0).toInt()
                }.getOrDefault(-1)
                if (ms in 1..4999) {
                    // 096: successful probe clears the stall streak
                    pingFailStreak = 0
                    connectionRepo.updateStats { it.copy(livePingMs = ms) }
                } else {
                    pingFailStreak++
                    // 096: two consecutive failures (~60s dead path) while
                    // Connected -> clear Error + core stop instead of a
                    // silently dead tunnel for minutes
                    if (pingFailStreak >= 2 && !stallHandled) {
                        stallHandled = true
                        gset(ConnectionState.Error(
                            "UDP path stalled - reconnect or switch transport / " +
                            "\u0645\u0633\u06cc\u0631 UDP \u0645\u0633\u062f\u0648\u062f \u0627\u0633\u062a - \u062f\u0648\u0628\u0627\u0631\u0647 \u0648\u0635\u0644 \u0634\u0648 \u06cc\u0627 \u062a\u0631\u0646\u0633\u067e\u0648\u0631\u062a \u0631\u0627 \u0639\u0648\u0636 \u06a9\u0646"))
                        if (alive()) notifier.notifyError("udp path stalled")
                        runCatching { stopCore() }
                    }
                }
                kotlinx.coroutines.delay(30_000)
            }
        }
    }
    private fun startCounterProxy(extSocks: Int, coreSocks: Int, extHttp: Int, coreHttp: Int) {
        stopCounterProxy()
        cntUp.set(0); cntDown.set(0)
        tunUp.set(0); tunDown.set(0)
        // PATCH 074o: per-second sampler -> LiveStats speeds for the cards
        speedJob = serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var lastUp = 0L; var lastDown = 0L
            var lastTunUp = 0L; var lastTunDown = 0L
            tunSampleLogged = false
            while (isActive) {
                kotlinx.coroutines.delay(1000)
                // PATCH 074r: single-shot sample, no persistent loop, no
                // dollar signs in the command (074q's loop died invisibly).
                // CSV row: "KuvaTun55780","634564091","692210983"
                if (settings.current.engineMode != "urnet") {
                    runCatching {
                        // PATCH 074s: culture-proof output - one plain line
                        // "<sent> <recv>". ConvertTo-Csv was delimiter-locale
                        // dependent (fa-IR can emit ';') and the parser died.
                        // \$_ is the correct single Kotlin escape for a
                        // literal dollar (074q accidentally doubled it).
                        val ps = "Get-NetAdapterStatistics -Name 'KuvaTun*' | " +
                            "Select-Object -First 1 | ForEach-Object { " +
                            "[string][int64]\$_.SentBytes + ' ' + [string][int64]\$_.ReceivedBytes }"
                        val p = ProcessBuilder(
                            "powershell", "-NoProfile", "-Command", ps,
                        ).redirectErrorStream(true).start()
                        val outTxt = p.inputStream.bufferedReader().readText().trim()
                        if (!p.waitFor(6, java.util.concurrent.TimeUnit.SECONDS)) p.destroy()
                        val cells = outTxt.split(Regex("\\s+"))
                        val snt = cells.getOrNull(0)?.toLongOrNull()
                        val rcv = cells.getOrNull(1)?.toLongOrNull()
                        if (snt != null && rcv != null) {
                            tunUp.set(snt); tunDown.set(rcv)
                            if (!tunSampleLogged && (snt > 0 || rcv > 0)) {
                                tunSampleLogged = true
                                com.kuva.vpn.core.engine.CoreLogStore.append(
                                    android.content.Context(),
                                    "[stats] tun adapter live: sent=" + snt + " recv=" + rcv)
                            }
                        } else if (!tunSampleLogged) {
                            com.kuva.vpn.core.engine.CoreLogStore.append(
                                android.content.Context(),
                                "[stats] tun sampler raw: [" + outTxt.take(160) + "]")
                        }
                    }.onFailure {
                        com.kuva.vpn.core.engine.CoreLogStore.append(
                            android.content.Context(),
                            "[stats] tun sampler error: " + (it.message ?: "?"))
                    }
                }
                // speed = proxy-path bytes + TUN-adapter bytes (disjoint paths)
                val up = cntUp.get() + tunUp.get()
                val down = cntDown.get() + tunDown.get()
                val dUp = (up - lastUp).coerceAtLeast(0)
                val dDown = (down - lastDown).coerceAtLeast(0)
                lastUp = up; lastDown = down
                // totals: ONLY the TUN share here - the proxy share is
                // accumulated per-chunk inside pipe()
                val tUp = tunUp.get(); val tDown = tunDown.get()
                val dTU = (tUp - lastTunUp).coerceAtLeast(0)
                val dTD = (tDown - lastTunDown).coerceAtLeast(0)
                lastTunUp = tUp; lastTunDown = tDown
                connectionRepo.updateStats {
                    it.copy(upSpeedBps = dUp, downSpeedBps = dDown,
                        totalUpBytes = it.totalUpBytes + dTU,
                        totalDownBytes = it.totalDownBytes + dTD)
                }
            }
        }
        proxyJob = serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            for ((ext, core) in listOf(extSocks to coreSocks, extHttp to coreHttp)) {
                launch {
                    val srv = try {
                        java.net.ServerSocket(ext, 64, java.net.InetAddress.getByName("127.0.0.1"))
                    } catch (_: Exception) { return@launch }
                    synchronized(listeners) { listeners.add(srv) }
                    try {
                        while (isActive) {
                            val client = try { srv.accept() } catch (_: Exception) { break }
                            launch(kotlinx.coroutines.Dispatchers.IO) { pipe(client, core) }
                        }
                    } finally { synchronized(listeners) { listeners.remove(srv) } }
                }
            }
        }
    }

    // PATCH 086: physical LAN IPv4 for the direct outbound's sendThrough.
    // Excludes loopback and the KuvaTun adapter; site-local (192.168/10.x)
    // only. Empty when nothing suitable is found (proxy-only mode).
    private fun lanBindIp(): String {
        return runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback }
                .filterNot { it.name.contains("KuvaTun", true) ||
                    it.displayName?.contains("KuvaTun", true) == true ||
                    it.displayName?.contains("wintun", true) == true }
                .flatMap { it.inetAddresses.asSequence() }
                .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull() ?: ""
    }

    private fun stopCounterProxy() {
        proxyJob?.cancel(); proxyJob = null
        speedJob?.cancel(); speedJob = null
        synchronized(listeners) { listeners.forEach { runCatching { it.close() } }; listeners.clear() }
        // sampler is gone - blank the speed tiles so they never freeze on the
        // last value; session totals are NOT touched here
        cntUp.set(0); cntDown.set(0)
        tunUp.set(0); tunDown.set(0)
        runCatching {
            connectionRepo.updateStats { it.copy(upSpeedBps = 0, downSpeedBps = 0) }
        }
    }

    /** Bidirectional raw pump with live byte accounting. */
    private fun pipe(client: java.net.Socket, corePort: Int) = try {
        val core = java.net.Socket("127.0.0.1", corePort)
        val up = longArrayOf(0); val down = longArrayOf(0)
        val add = { d: Long, upDir: Boolean ->
            if (upDir) cntUp.addAndGet(d) else cntDown.addAndGet(d)
            connectionRepo.updateStats {
                if (upDir) it.copy(totalUpBytes = it.totalUpBytes + d)
                else it.copy(totalDownBytes = it.totalDownBytes + d)
            }
        }
        val t1 = Thread {
            up[0] = runCatching { pump(client.getInputStream(), core.getOutputStream()) { add(it, true) } }.getOrDefault(0L)
            runCatching { core.shutdownOutput() }
        }
        val t2 = Thread {
            down[0] = runCatching { pump(core.getInputStream(), client.getOutputStream()) { add(it, false) } }.getOrDefault(0L)
            runCatching { client.shutdownOutput() }
        }
        t1.start(); t2.start(); t1.join(); t2.join()
        runCatching { core.close() }
    } catch (_: Exception) { runCatching { client.close() } }

    private fun pump(input: java.io.InputStream, output: java.io.OutputStream, onChunk: (Long) -> Unit): Long {
        val buf = ByteArray(16384); var total = 0L; var sinceReport = 0L
        while (true) {
            val n = try { input.read(buf) } catch (_: Exception) { -1 }
            if (n < 0) break
            val ok = try { output.write(buf, 0, n); true } catch (_: Exception) { false }
            if (!ok) break
            total += n; sinceReport += n
            // report every ~256KB so live counters move during big transfers
            if (sinceReport >= 262144) { onChunk(sinceReport); sinceReport = 0 }
        }
        runCatching { output.flush() }
        if (sinceReport > 0) onChunk(sinceReport)
        return total
    }

    private fun waitSocks(port: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", port), 400) }
                return true
            } catch (_: Exception) {
                Thread.sleep(150)
            }
        }
        return false
    }

    fun stopCore() {
        com.kuva.vpn.core.engine.ConnectProgress.clear()
        // PATCH 073: the URnetwork core is a child process - kill it too
        runCatching { com.kuva.vpn.di.DesktopGraph.graph.urnet.stop() }
        // PATCH 074c: the Aether core is a child process too - kill it
        runCatching { com.kuva.vpn.di.DesktopGraph.graph.swift.stop() }
        exitJob?.cancel()
        stopCounterProxy()
        controller?.stopLoop()
        controller = null
        // PATCH 060: stopLoop does not always reap the spawned xray.exe;
        // disconnect must free the core ports or the next start silently
        // binds nothing while the STALE session keeps serving traffic.
        runCatching {
            ProcessBuilder("powershell", "-NoProfile", "-Command",
                "Get-CimInstance Win32_Process -Filter \"Name='xray.exe'\" | Where-Object { \$_.CommandLine -like '*kuva*' } | ForEach-Object { Stop-Process -Id \$_.ProcessId -Force }")
                .start().waitFor()
        }
        statsCollector.stop()
        runCatching { tunManager.stop(android.content.Context()) }
    }

    companion object {
        const val ACTION_DISCONNECT = "com.kuva.vpn.action.DISCONNECT"

        @Volatile private var instance: KuvaVpnService? = null

        @Volatile private var connecting = false

        // PATCH 074n: generation counter. start() hands every attempt a
        // number; stop() bumps it. A stopped attempt can never publish
        // Connected/Error afterwards (the gray-button-then-connects bug).
        @Volatile private var sessionEpoch = 0L

        // PATCH 061: a start request that arrived during an in-flight
        // attempt; the running worker drains it after finishing.
        private val pendingStart = java.util.concurrent.atomic.AtomicBoolean(false)

        // PATCH 074p: ONE worker for the whole network lifecycle. Teardown
        // and connect run on the same thread, so a reconnect always waits
        // for the previous session's teardown to finish - they can never
        // overlap again (the 074n async stop could wake up mid-NEW-session
        // and wipe its stats tiles / kill its xray and adapter).
        private val netExec = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "kuva-net").apply { isDaemon = true }
        }

        // PATCH 074c: configless engines (urnet, swift) need no user profile.
        // Lives in the companion: the two call sites below are static context.
        private fun placeholderProfile(mode: String) = Profile(
            scope = Profile.Scope.PERSONAL,
            name = if (mode == "urnet") "URnetwork" else "Kuva Swift",
            protocol = Profile.Protocol.SOCKS, address = "127.0.0.1", port = 9,
        )

        fun start(context: Context) {
            // resolve the selected profile and bring the core up
            val g = com.kuva.vpn.di.DesktopGraph.graph
            val svc = instance ?: KuvaVpnService(
                g.xray, g.settingsRepository, g.profileRepository,
                g.connectionRepository, g.notifier, g.statsCollector,
                g.exitIpChecker, g.desktopTunManager
            ).also { instance = it }
            // PATCH 056: runBlocking ran the whole connect sequence on the UI
            // thread (stale-core kill, up to 12s port wait, route adds) - the
            // window froze (no scroll/navigation) and "Connecting" never
            // rendered; the button jumped straight to green. Run it on a
            // worker thread; the state machine still drives the UI.
            // PATCH 061: a switch during Connecting used to be silently
            // dropped here - the in-flight attempt kept running on the OLD
            // config and the stale Exit IP stayed on the cards. Queue the
            // request instead; the running worker picks it up when done.
            if (connecting) {
                g.connectionRepository.clearExitIp()
                pendingStart.set(true)
                return
            }
            connecting = true
            // PATCH 074n: every attempt gets a generation; stop() bumps the
            // epoch so a stopped attempt can never publish Connected/Error
            val my = ++sessionEpoch
            svc.myEpoch = my
            netExec.execute {
                try {
                    if (my != sessionEpoch) return@execute
                    kotlinx.coroutines.runBlocking {
                        // PATCH 073e: URnetwork needs no user config - a placeholder profile
                        // drives the engine dispatch (startUrnetsRelayVpn ignores its content).
                        // xray/swift keep the no-profile guard unchanged.
                        
val profile = g.profileRepository.getSelected() ?: if (
                        
    g.settingsRepository.current.engineMode == "urnet" || g.settingsRepository.current.engineMode == "swift"
                        ) {
                            placeholderProfile(g.settingsRepository.current.engineMode)
                        } else {
                        
    if (my == sessionEpoch) g.connectionRepository.setState(ConnectionState.Error("no selected profile"))
                            return@runBlocking
                        }
                        svc.startVpn(profile)
                    }
                } catch (e: Exception) {
                    if (my == sessionEpoch) g.connectionRepository.setState(ConnectionState.Error("connect failed: ${e.message}"))
                }
                // PATCH 061: a switch requested while this attempt was
                // running got queued - run it now so the user's chosen
                // profile wins without a second tap.
                try {
                    while (my == sessionEpoch && pendingStart.compareAndSet(true, false)) {
                        kotlinx.coroutines.runBlocking {
                            // PATCH 073e: same placeholder rule for a queued switch
                            
val p2 = g.profileRepository.getSelected() ?: if (g.settingsRepository.current.engineMode == "urnet" || g.settingsRepository.current.engineMode == "swift") 
placeholderProfile(g.settingsRepository.current.engineMode)
 else return@runBlocking
                            svc.startVpn(p2)
                        }
                    }
                } catch (e: Exception) {
                    if (my == sessionEpoch) g.connectionRepository.setState(ConnectionState.Error("switch failed: ${e.message}"))
                } finally {
                    connecting = false
                }
            }
        }
        fun stop(context: Context) {
            // PATCH 074n: publish Disconnected FIRST (instant button flip),
            // bump the epoch so the in-flight connect worker can never
            // publish Connected/Error afterwards, and push the slow teardown
            // (the CIM stale-core kill alone takes seconds) to a worker so
            // stop() returns immediately.
            sessionEpoch += 1
            val g = com.kuva.vpn.di.DesktopGraph.graph
            runCatching { g.connectionRepository.clearExitIp() }
            g.connectionRepository.setState(ConnectionState.Disconnected)
            g.notifier.notifyDisconnected()
            // PATCH 074p: serialized with connect on netExec - a reconnect
            // started right after stop waits here until the old teardown
            // (CIM stale-core kill included) is fully done.
            netExec.execute { instance?.stopCore() }
        }
    }
}
