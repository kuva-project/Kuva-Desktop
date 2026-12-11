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
// xray.exe subprocess serving SOCKS 10808 / HTTP 10809 on loopback — the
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
) {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var controller: DesktopCoreController? = null
    private var exitJob: Job? = null

    private fun startVpn(profile: Profile) {
        connectionRepo.setActiveProfile(profile)
        connectionRepo.setState(ConnectionState.Connecting(profile.name, profile.id))
        notifier.notifyConnecting(profile.name)

        val s = settings.current
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            connectionRepo.setState(ConnectionState.Error("xray binary not found in engines/xray/"))
            return
        }
        val cfg = XrayConfigBuilder.build(
            profile,
            XrayConfigBuilder.Options(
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
            connectionRepo.setState(ConnectionState.Error("xray core failed to start — see log viewer"))
            notifier.notifyError("core failed")
            return
        }
        this.controller = controller
        connectionRepo.setState(ConnectionState.Connected(profile.name, profile.id))
        notifier.notifyConnected(profile.name)

        // verified exit IP — same contract as the Android service
        exitJob?.cancel()
        exitJob = serviceScope.launch {
            val info = exitIpChecker.lookup(s.socksPort)
            connectionRepo.setExitIp(info)
        }
        statsCollector.start()
        startCounterProxy(s.socksPort, s.socksPort + 30, s.socksPort + 1, s.socksPort + 31)
    }

    // ---------- live traffic: transparent byte-counting proxy ----------
    // The desktop tunnel has NO kernel counters (Android used hev) and the
    // core's gRPC stats API would need a full h2 client — so we count at the
    // socket edge instead: the app-facing live ports (10808/10809, desktop
    // rule) are OUR listeners that forward raw TCP to the core on internal
    // ports (+30/+31). Client->core bytes = upload, core->client = download.
    private var proxyJob: Job? = null
    private val listeners = mutableListOf<java.net.ServerSocket>()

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
        exitJob?.cancel()
        stopCounterProxy()
        controller?.stopLoop()
        controller = null
        statsCollector.stop()
    }

    companion object {
        const val ACTION_DISCONNECT = "com.kuva.vpn.action.DISCONNECT"

        @Volatile private var instance: KuvaVpnService? = null

        fun start(context: Context) {
            // resolve the selected profile and bring the core up
            val g = com.kuva.vpn.di.DesktopGraph.graph
            val svc = instance ?: KuvaVpnService(
                g.xray, g.settingsRepository, g.profileRepository,
                g.connectionRepository, g.notifier, g.statsCollector,
                g.exitIpChecker
            ).also { instance = it }
            kotlinx.coroutines.runBlocking {
                val profile = g.profileRepository.getSelected() ?: run {
                    g.connectionRepository.setState(ConnectionState.Error("no selected profile"))
                    return@runBlocking
                }
                svc.startVpn(profile)
            }
        }

        fun stop(context: Context) {
            instance?.stopCore()
            val g = com.kuva.vpn.di.DesktopGraph.graph
            g.connectionRepository.setState(ConnectionState.Disconnected)
            g.notifier.notifyDisconnected()
        }
    }
}
