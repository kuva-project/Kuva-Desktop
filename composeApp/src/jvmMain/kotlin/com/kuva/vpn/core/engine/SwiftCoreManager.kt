package com.kuva.vpn.core.engine

import android.content.Context
import android.util.Log
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * PATCH 074d: REAL desktop Kuva Swift engine (Aether v2.5.0, AGPL-3.0).
 * Self-extracts bundled resources engines/swift binaries into .kuva-vpn/swift
 * (size-diff overwrite, lesson 073f), spawns aether with caller flags and
 * parses stdout for readiness and exit markers measured in the 2026-12-16
 * spike (masque-h2 balanced reaches socks in about 2m40s from a fresh
 * identity; the scan shows its first candidates around +60..90s).
 *
 * 074d fixes:
 *  - stop() now releases the socks latch AND flags stopRequested, so a
 *    disconnect mid-scan returns awaitSocksReady immediately instead of
 *    holding the connect thread for the full 300s timeout (which kept
 *    connecting=true and silently swallowed the next start request).
 *  - the reader thread also releases the latch when the process dies.
 *  - onLine hook: the service pipes filtered progress lines into the
 *    app log viewer, so a slow scan is never invisible again.
 */
@Singleton
class SwiftCoreManager @Inject constructor() {

    var onProgress: ((Int, String) -> Unit)? = null
    var onStage: ((String) -> Unit)? = null
    var onExited: (() -> Unit)? = null
    var onTunnelEnded: (() -> Unit)? = null
    var onPsiphonDied: (() -> Unit)? = null
    var onPsiphonExit: ((String) -> Unit)? = null
    var onGatePoisoned: (() -> Unit)? = null
    /** 074d: filtered progress lines for the app log (service wires CoreLogStore). */
    var onLine: ((String) -> Unit)? = null

    @Volatile var tunnelValidated = false
    @Volatile var warpReady = false
    @Volatile var psiphonReady = false
    @Volatile var tunnelRestored = false
    @Volatile var exitCountry: String = ""
    @Volatile var exitIp: String = ""

    private val running = AtomicBoolean(false)
    @Volatile private var proc: Process? = null
    @Volatile private var socksLatch = CountDownLatch(1)
    @Volatile private var stopRequested = false
    @Volatile private var noQuickReconnectOnce = false
    @Volatile private var gateFailStreak = 0
    private val logBuf = StringBuilder()
    private val logLock = Any()

    val isRunning: Boolean get() = running.get()
    val tunnelAlive: Boolean get() = running.get() && tunnelValidated && proc?.isAlive == true

    var log: String
        get() = synchronized(logLock) { logBuf.toString() }
        set(v) { synchronized(logLock) { logBuf.setLength(0); logBuf.append(v) } }

    var serviceLog: String = ""

    // ---------------- resources ----------------

    private fun stateDir(): File {
        val d = File(System.getProperty("user.home"), ".kuva-vpn/swift")
        d.mkdirs()
        return d
    }

    private fun logFile(): File = File(stateDir(), "swift.log")

    private fun appendLog(line: String) {
        synchronized(logLock) {
            logBuf.append(line).append('\n')
            if (logBuf.length > 512 * 1024) logBuf.delete(0, logBuf.length / 2)
        }
        runCatching { logFile().appendText(line + "\n") }
    }

    /** 074d: meaningful lines only - keeps the app log readable mid-scan. */
    private fun emitIfUseful(line: String) {
        val hook = onLine ?: return
        val markers = listOf(
            "hunting for", "candidate ok", "tunnel validated", "socks5 server listening",
            "gool ready", "masque-in-masque ready", "psiphon", "exit:", "no usable",
            "deadline", "rescanning", "provision", "identity", "wireguard tunnel",
            "wg endpoint", "NAT64", "Error", "error", "WARN", "reconnect",
        )
        if (markers.any { line.contains(it) }) runCatching { hook(line) }
    }

    /** Extract bundled aether binaries; returns aether.exe (073f: overwrite on size diff). */
    private fun extract(context: Context): File? {
        val names = listOf(
            "swift/aether.exe",
            "swift/pt/psiphon-tunnel-core.exe",
            "swift/pt/lyrebird.exe",
        )
        val cl = context.javaClass.classLoader ?: Thread.currentThread().contextClassLoader
        var aether: File? = null
        for (n in names) {
            val src = cl.getResourceAsStream("engines/$n") ?: continue
            val dst = File(stateDir(), n.removePrefix("swift/"))
            dst.parentFile?.mkdirs()
            src.use { s ->
                val bytes = s.readBytes()
                if (!dst.exists() || dst.length() != bytes.size.toLong()) {
                    dst.writeBytes(bytes)
                    Log.i(TAG, "extracted $n bytes=${bytes.size}")
                }
            }
            runCatching { dst.setExecutable(true) }
            if (n.endsWith("aether.exe")) aether = dst
        }
        val a = aether ?: return null
        if (!a.exists() || a.length() < 20_000_000L) return null
        return a
    }

    fun isAvailable(context: Context): Boolean = try {
        extract(context) != null
    } catch (t: Throwable) {
        Log.w(TAG, "isAvailable failed: $t")
        false
    }

    // ---------------- lifecycle ----------------

    /**
     * opts contract: strings starting with AETHER_ go to the child
     * environment, every other non-blank string is raw aether argv.
     */
    fun start(context: Context, bindPort: Int, vararg opts: Any): Boolean {
        if (!running.compareAndSet(false, true)) return true
        tunnelValidated = false
        warpReady = false
        psiphonReady = false
        tunnelRestored = false
        exitCountry = ""
        exitIp = ""
        gateFailStreak = 0
        stopRequested = false
        socksLatch = CountDownLatch(1)
        synchronized(logLock) { logBuf.clear() }
        runCatching { logFile().writeText("") }

        val bin = try {
            extract(context)
        } catch (t: Throwable) {
            Log.w(TAG, "extract failed: $t")
            null
        }
        if (bin == null) {
            running.set(false)
            Log.w(TAG, "swift binary unavailable after extract")
            return false
        }

        val args = mutableListOf(bin.absolutePath, "--bind", "127.0.0.1:$bindPort")
        args.add(if (noQuickReconnectOnce) "--no-quick-reconnect" else "--quick-reconnect")
        noQuickReconnectOnce = false
        val env = mutableMapOf<String, String>()
        for (o in opts) {
            val s = o.toString()
            if (s.startsWith("AETHER_")) {
                val eq = s.indexOf('=')
                if (eq > 0) env[s.substring(0, eq)] = s.substring(eq + 1)
            } else if (s.isNotBlank()) {
                args.add(s)
            }
        }
        serviceLog = args.joinToString(" ")
        appendLog("[kuva] spawn: $serviceLog")

        return try {
            // 076: orphan sweep - a core left over from a crashed or force
            // killed session holds the socks port (os error 10048), so the
            // fresh spawn dies instantly while the UI still shows Connected.
            runCatching {
                listOf("aether.exe", "pt.exe", "kuva-urnet-win.exe").forEach {
                    ProcessBuilder("taskkill", "/F", "/IM", it).start().waitFor()
                }
            }
            val pb = ProcessBuilder(args)
            pb.redirectErrorStream(true)
            pb.environment().putAll(env)
            pb.directory(stateDir())
            val p = pb.start()
            proc = p
            Thread {
                p.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                    handleLine(line)
                }
                running.set(false)
                appendLog("[kuva] aether exited")
                // 074d: a dead process must never hold the connect thread
                socksLatch.countDown()
                if (psiphonReady) onPsiphonDied?.invoke()
                onExited?.invoke()
            }.apply { name = "kuva-swift-log" }.start()
            Log.i(TAG, "aether spawned")
            true
        } catch (t: Throwable) {
            running.set(false)
            Log.w(TAG, "spawn failed: $t")
            appendLog("[kuva] spawn FAILED: $t")
            socksLatch.countDown()
            false
        }
    }

    private fun handleLine(line: String) {
        appendLog(line)
        emitIfUseful(line)
        when {
            line.contains("hunting for") -> {
                onProgress?.invoke(10, ProgressStages.SCAN)
                onStage?.invoke(ProgressStages.SCAN)
            }
            line.contains("candidate ok") -> {
                onProgress?.invoke(40, ProgressStages.SCAN)
                onStage?.invoke(ProgressStages.SCAN)
            }
            line.contains("reached target") ||
                line.contains("best gateway") ||
                line.contains("selected MASQUE gateway") ||
                line.contains("selected WireGuard endpoint") -> {
                onProgress?.invoke(75, ProgressStages.GATEWAY)
                onStage?.invoke(ProgressStages.GATEWAY)
            }
            line.contains("tunnel validated") -> {
                tunnelValidated = true
                onProgress?.invoke(90, ProgressStages.VALIDATED)
                onStage?.invoke(ProgressStages.VALIDATED)
            }
            line.contains("gool ready") || line.contains("masque-in-masque ready") -> {
                warpReady = true
                tunnelRestored = true
            }
            line.contains("socks5 server listening") -> {
                onProgress?.invoke(100, ProgressStages.READY)
                onStage?.invoke(ProgressStages.READY)
                socksLatch.countDown()
            }
            line.contains("no usable MASQUE gateway found") ||
                line.contains("scan deadline reached with no gateway") -> {
                gateFailStreak++
                if (gateFailStreak >= 3) onGatePoisoned?.invoke()
            }
            line.contains("wireguard tunnel validated") -> {
                gateFailStreak = 0
                tunnelValidated = true
                warpReady = true
                tunnelRestored = true
                onProgress?.invoke(90, ProgressStages.VALIDATED)
                onStage?.invoke(ProgressStages.VALIDATED)
            }
            line.contains("server closed stream") ||
                line.contains("MASQUE tunnel closed") -> {
                tunnelValidated = false
                onTunnelEnded?.invoke()
            }
        }
        // exit marker, e.g.: gool exit: 104.28.192.67, GB via LHR, 513ms to cloudflare, warp on
        val m = Regex("exit: ([0-9a-fA-F.:]+), ([A-Z]{2}) via").find(line)
        if (m != null) {
            exitIp = m.groupValues[1]
            exitCountry = m.groupValues[2]
            if (line.contains("psiphon")) {
                psiphonReady = true
                onPsiphonExit?.invoke(exitCountry)
            }
        }
        if (line.contains("psiphon is ready")) {
            psiphonReady = true
            onStage?.invoke(ProgressStages.PSIPHON)
        }
    }

    fun stop() {
        // 074d: release waiters FIRST - the connect thread waiting in
        // awaitSocksReady must return immediately on user disconnect.
        stopRequested = true
        socksLatch.countDown()
        val p = proc ?: return
        runCatching { p.descendants().forEach { it.destroyForcibly() } }
        runCatching { p.destroy() }
        runCatching {
            if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly()
        }
        proc = null
        running.set(false)
        Log.i(TAG, "aether stopped")
    }

    fun awaitSocksReady(timeoutMs: Long): Boolean {
        // wait in slices so a stop() mid-wait is honored promptly even if
        // the latch race slipped past us
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!stopRequested) {
            val slice = minOf(500L, deadline - System.currentTimeMillis())
            if (slice <= 0) return false
            if (socksLatch.await(slice, TimeUnit.MILLISECONDS)) {
                return !stopRequested
            }
        }
        return false
    }

    /** SOCKS5 greeting probe on 127.0.0.1 port; null means healthy. */
    fun tunnelProbeReason(socksPort: Int, timeoutMs: Int): String? {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
                s.soTimeout = timeoutMs
                val out = s.getOutputStream()
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val b = ByteArray(2)
                val n = s.getInputStream().read(b)
                if (n < 2 || b[0] != 0x05.toByte()) "swift socks probe: bad greeting" else null
            }
        } catch (t: Throwable) {
            "swift socks probe failed: ${t.message}"
        }
    }

    /** Next start() does a fresh scan instead of the saved gateway (gate-poison flow). */
    fun clearGatewayCache(context: Context) {
        noQuickReconnectOnce = true
    }

    fun resetGateBurst() {
        gateFailStreak = 0
    }

    fun resetTunnelRestoredLatch() {
        tunnelRestored = false
    }

    companion object {
        private const val TAG = "KuvaSwift"

        /** stage keys consumed by DashboardScreen.swiftStageLabel (unknown maps to scanning). */
        object ProgressStages {
            const val SCAN = "scan"
            const val GATEWAY = "gateway"
            const val VALIDATED = "validated"
            const val READY = "ready"
            const val PSIPHON = "psiphon"
        }
    }
}
