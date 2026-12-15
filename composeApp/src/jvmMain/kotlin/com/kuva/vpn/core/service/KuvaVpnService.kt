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
// xray.exe subprocess serving SOCKS 10808 / HTTP 10809 on loopback â€” the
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
        connectionRepo.setState(ConnectionState.Connecting(profile.name, profile.id))
        notifier.notifyConnecting(profile.name)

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
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            connectionRepo.setState(ConnectionState.Error("xray binary not found in engines/xray/"))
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
            ),
        )
        com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "config prepared")
        val controller = DesktopCoreController(object : com.kuva.vpn.core.engine.KuvaCoreCallback() {
            override fun onEmitStatus(p0: Long, p1: String?): Long {
                p1?.let { com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), it) }
                return 0
            }
        })
        val rc = controller.startLoop(cfg, -1)
        if (rc != 0L || !waitSocks(s.socksPort + 30, timeoutMs = 12_000)) {
            controller.stopLoop()
            connectionRepo.setState(ConnectionState.Error("xray core failed to start â€” see log viewer"))
            notifier.notifyError("core failed")
            return
        }
        this.controller = controller
        // PATCH 053: full-system TUN (route the whole OS through the core)
        if (s.desktopTun) {
            val ok = tunManager.start(android.content.Context(), profile)
            if (!ok) com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[tun] enable failed â€” proxy mode continues")
        }
        connectionRepo.setState(ConnectionState.Connected(profile.name, profile.id))
        notifier.notifyConnected(profile.name)

        // verified exit IP â€” same contract as the Android service
        exitJob?.cancel()
        exitJob = serviceScope.launch {
            // PATCH 059-b: retry until success - lookup fires right after
            // connect, often BEFORE the counter proxy listens; a single
            // failure stuck Exit IP (and the location card) forever.
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(10_000)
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
        startCounterProxy(s.socksPort, s.socksPort + 30, s.socksPort + 1, s.socksPort + 31)
    }

    // ---------- live traffic: transparent byte-counting proxy ----------
    // The desktop tunnel has NO kernel counters (Android used hev) and the
    // core's gRPC stats API would need a full h2 client â€” so we count at the
    // socket edge instead: the app-facing live ports (10808/10809, desktop
    // rule) are OUR listeners that forward raw TCP to the core on internal
    // ports (+30/+31). Client->core bytes = upload, core->client = download.
    private var proxyJob: Job? = null
    private val listeners = mutableListOf<java.net.ServerSocket>()

    // PATCH 073: URnetwork engine path - the Go core serves a local SOCKS
    // (socksPort+40) whose connections dial through URnetwork providers;
    // xray stays the TUN owner and relays everything to that port.
    private fun startUrnetsRelayVpn(profile: Profile) {
        val s = settings.current
        val urnet = com.kuva.vpn.di.DesktopGraph.graph.urnet
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            connectionRepo.setState(ConnectionState.Error("xray binary not found in engines/xray/"))
            return
        }
        if (EngineDirs.urnetBinary() == null) {
            connectionRepo.setState(ConnectionState.Error("urnet core not found in engines/urnet/"))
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
            connectionRepo.setState(ConnectionState.Error(
                "URnetwork core failed: " + (urnet.lastError ?: "unknown")))
            notifier.notifyError("urnet core failed")
            return
        }
        urnet.onExited = {
            com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "[urnet] core exited")
        }
        if (!urnet.awaitSocksReady(90_000)) {
            urnet.stop()
            connectionRepo.setState(ConnectionState.Error(
                "URnetwork core did not become ready: " + (urnet.lastError ?: "timeout")))
            notifier.notifyError("urnet failed")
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
            ),
        )
        com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "config prepared (relay->urnet)")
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
            connectionRepo.setState(ConnectionState.Error("xray core failed to start - see log viewer"))
            notifier.notifyError("core failed")
            return
        }
        this.controller = controller
        if (s.desktopTun) {
            val ok = tunManager.start(android.content.Context(), profile)
            if (!ok) com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[tun] enable failed - proxy mode continues")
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
                connectionRepo.setState(ConnectionState.Connected(profile.name, profile.id))
                notifier.notifyConnected(profile.name)
            }
        }
        exitJob?.cancel()
        exitJob = serviceScope.launch {
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(10_000)
                info = exitIpChecker.lookup(s.socksPort)
                tries++
            }
            if (info != null) connectionRepo.setExitIp(info)
        }
        statsCollector.start()
        startCounterProxy(s.socksPort, s.socksPort + 30, s.socksPort + 1, s.socksPort + 31)
    }

    private fun startCounterProxy(extSocks: Int, coreSocks: Int, extHttp: Int, coreHttp: Int) {
        stopCounterProxy()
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

    private fun stopCounterProxy() {
        proxyJob?.cancel(); proxyJob = null
        synchronized(listeners) { listeners.forEach { runCatching { it.close() } }; listeners.clear() }
    }

    /** Bidirectional raw pump with live byte accounting. */
    private fun pipe(client: java.net.Socket, corePort: Int) = try {
        val core = java.net.Socket("127.0.0.1", corePort)
        val up = longArrayOf(0); val down = longArrayOf(0)
        val add = { d: Long, upDir: Boolean ->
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
        // PATCH 073: the URnetwork core is a child process - kill it too
        runCatching { com.kuva.vpn.di.DesktopGraph.graph.urnet.stop() }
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

        // PATCH 061: a start request that arrived during an in-flight
        // attempt; the running worker drains it after finishing.
        private val pendingStart = java.util.concurrent.atomic.AtomicBoolean(false)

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
            Thread {
                try {
                    kotlinx.coroutines.runBlocking {
                        // PATCH 073e: URnetwork needs no user config - a placeholder profile
                        // drives the engine dispatch (startUrnetsRelayVpn ignores its content).
                        // xray/swift keep the no-profile guard unchanged.
                        
val profile = g.profileRepository.getSelected() ?: if (
                        
    g.settingsRepository.current.engineMode == "urnet"
                        ) {
                            Profile(scope = Profile.Scope.PERSONAL, name = "URnetwork", protocol = Profile.Protocol.SOCKS, address = "127.0.0.1", port = 9)
                        } else {
                        
    g.connectionRepository.setState(ConnectionState.Error("no selected profile"))
                            return@runBlocking
                        }
                        svc.startVpn(profile)
                    }
                } catch (e: Exception) {
                    g.connectionRepository.setState(ConnectionState.Error("connect failed: ${e.message}"))
                }
                // PATCH 061: a switch requested while this attempt was
                // running got queued - run it now so the user's chosen
                // profile wins without a second tap.
                try {
                    while (pendingStart.compareAndSet(true, false)) {
                        kotlinx.coroutines.runBlocking {
                            // PATCH 073e: same placeholder rule for a queued switch
                            
val p2 = g.profileRepository.getSelected() ?: if (g.settingsRepository.current.engineMode == "urnet") 
Profile(scope = Profile.Scope.PERSONAL, name = "URnetwork", protocol = Profile.Protocol.SOCKS, address = "127.0.0.1", port = 9)
 else return@runBlocking
                            svc.startVpn(p2)
                        }
                    }
                } catch (e: Exception) {
                    g.connectionRepository.setState(ConnectionState.Error("switch failed: ${e.message}"))
                } finally {
                    connecting = false
                }
            }.apply { name = "kuva-connect" }.start()
        }
        fun stop(context: Context) {
            instance?.stopCore()
            val g = com.kuva.vpn.di.DesktopGraph.graph
            g.connectionRepository.setState(ConnectionState.Disconnected)
            g.notifier.notifyDisconnected()
        }
    }
}
