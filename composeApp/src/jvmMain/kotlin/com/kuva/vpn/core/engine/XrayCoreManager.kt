package com.kuva.vpn.core.engine

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP ENGINE: the Android go binding (libv2ray/CoreController) is
// replaced by an xray.exe subprocess — the same split the working desktop
// prototype used (socks 10808 / http 10809 live ports; tests from 10812).
@Singleton
class XrayCoreManager @Inject constructor() {

    private val initialized = AtomicBoolean(false)

    /** geoip/geosite seeding into filesDir (GeoUpdater keeps updates). */
    fun initCoreEnv(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        try {
            val assetPath = context.filesDir.absolutePath
            if (listOf("geoip.dat", "geosite.dat")
                    .any { !java.io.File(assetPath, it).exists() }
            ) {
                // DESKTOP fix: bundled assets may not exist in the desktop
                // resources — that must NOT throw (it reset `initialized` and
                // logged E/KuvaXray geoip.dat every run). Geo updates still
                // fill filesDir later; the test configs use no geo rules.
                runCatching { GeoUpdater().extractBundled(context) }
                    .onFailure { Log.w(TAG, "bundled geo extract skipped: ${it.message}") }
            }
            Log.i(TAG, "Xray core env initialized: ${coreVersion()}")
        } catch (e: Exception) {
            initialized.set(false)
            Log.e(TAG, "initCoreEnv failed", e)
            throw e
        }
    }

    fun coreVersion(): String = try {
        val bin = EngineDirs.xrayBinary() ?: return "unknown"
        val p = ProcessBuilder(bin.absolutePath, "version").start()
        val out = p.inputStream.bufferedReader().readText()
        Regex("Xray ([\\d.]+)").find(out)?.groupValues?.get(1) ?: "unknown"
    } catch (_: Exception) { "unknown" }

    /**
     * Real latency via a TEMP xray process on a TEST port (from 10812):
     * boots the core, measures the SOCKS round trip, kills it. ms or -1.
     */
    /** Last failure reason of the most recent probe — ConfigTester prints it
     *  to the console so a failing ping run is diagnosable from build_log.txt
     *  without a debugger. */
    @Volatile
    var lastProbeReason: String? = null

    fun measureOutboundDelay(configJson: String, testUrl: String, tls: Boolean = true): Long {
        lastProbeReason = null
        return try {
            val bin = EngineDirs.xrayBinary() ?: run { lastProbeReason = "no xray binary"; return -1L }
            // DESKTOP ping fix — ROOT CAUSE 2: org.json does NOT preserve key
            // order, so the old regex took the FIRST "port" in the whole JSON,
            // which could be the OUTBOUND server port (2087/443/...). Readiness
            // then probed 127.0.0.1:2087 where nothing listens -> "never
            // ready" for EVERY config, while the core sat fine on 10812.
            // Parse the real inbound port instead.
            val socksPort = runCatching {
                org.json.JSONObject(configJson)
                    .getJSONArray("inbounds").getJSONObject(0).getInt("port")
            }.getOrDefault(10812)
            // DESKTOP ping fix: if something ALREADY listens on the test port
            // (a leaked xray.exe from a previously killed run), a fresh core
            // can't bind it — the probe would then talk to the STALE tunnel and
            // time out. Bail out fast with an explicit reason.
            val occupied = runCatching {
                java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 150) }
                true
            }.getOrDefault(false)
            if (occupied) { lastProbeReason = "test port $socksPort already occupied (leaked core?)"; return -1L }
            val cfg = File.createTempFile("kuva_test_", ".json").apply { writeText(configJson) }
            val proc = ProcessBuilder(bin.absolutePath, "run", "-c", cfg.absolutePath)
                .redirectErrorStream(true).start()
            // DESKTOP ping fix — ROOT CAUSE of every relay ping timing out:
            // nobody read the process stdout, the OS pipe buffer filled,
            // xray BLOCKED on a log write and never reached the inbound bind
            // ("alive but never ready"). Drain it in a daemon thread and keep
            // the tail for failure diagnostics.
            val outTail = StringBuilder()
            val drainer = Thread {
                try {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(outTail) {
                            outTail.append(line).append('\n')
                            if (outTail.length > 2000) outTail.delete(0, outTail.length - 1200)
                        }
                    }
                } catch (_: Exception) {}
            }
            drainer.isDaemon = true
            drainer.start()
            fun tail(): String = synchronized(outTail) {
                outTail.toString().replace('\n', ' ').take(300)
            }
            try {
                // 4.5s ready wait + 6s read -> internal worst ~10.6s, safely
                // under the caller's 12s wall cap
                var ready = false
                var exitedEarly = false
                val deadline = System.currentTimeMillis() + 4500
                while (System.currentTimeMillis() < deadline) {
                    if (!proc.isAlive) { exitedEarly = true; break }
                    ready = runCatching {
                        java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 250) }
                        true
                    }.getOrDefault(false)
                    if (ready) break
                    Thread.sleep(120)
                }
                if (exitedEarly) {
                    lastProbeReason = "xray exited immediately: " + tail()
                    println("[KuvaXray] probe exit tail: " + tail())
                    return -1L
                }
                if (!ready) {
                    lastProbeReason = "core never became ready (4.5s): " + tail()
                    println("[KuvaXray] probe not-ready tail: " + tail())
                    return -1L
                }
                // 043-revert (user request): t0 before the SOCKS connect —
                // the build that measured sanely (plain HTTP, port 80).
                val t0 = System.currentTimeMillis()
                java.net.Socket().use { s ->
                    s.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 3000)
                    s.soTimeout = 9000
                    val ins = s.getInputStream()
                    // DESKTOP ping fix — ROOT CAUSE 3: the old reader took ONE
                    // byte of the greeting (left 0x00 in the buffer) and one
                    // read() for the CONNECT reply — which then either saw the
                    // leftover 0x00 as the reply (n=1) or read 0x05 as the
                    // status byte ("rejected 0x5" = reply's own version byte!).
                    // Read EXACT lengths, byte-by-byte, like a real SOCKS client.
                    fun readN(buf: ByteArray, len: Int): Boolean {
                        var got = 0
                        while (got < len) {
                            val n = ins.read(buf, got, len - got)
                            if (n < 0) return false
                            got += n
                        }
                        return true
                    }
                    // v2rayNG parity (user request): the test URL is HTTPS —
                    // dial 443 and do a REAL TLS handshake INSIDE the tunnel,
                    // then the HTTP request over TLS. This matches v2rayNG's
                    // MeasureOutboundDelay number (includes TLS), NOT Happ's
                    // raw-TCP figure.
                    val host = testUrl.removePrefix("https://").substringBefore('/')
                    val dialPort = if (tls) 443 else 80
                    val out = s.getOutputStream()
                    out.write(byteArrayOf(0x05, 0x01, 0x00)); out.flush()
                    val greet = ByteArray(2)
                    if (!readN(greet, 2)) { lastProbeReason = "no greeting reply"; return -1L }
                    if (greet[0] != 0x05.toByte()) { lastProbeReason = "greeting ver 0x" + Integer.toHexString(greet[0].toInt()); return -1L }
                    val b = java.io.ByteArrayOutputStream()
                    b.write(byteArrayOf(0x05, 0x01, 0x00, 0x03, host.length.toByte()))
                    b.write(host.toByteArray()); b.write((dialPort shr 8)); b.write(dialPort and 0xFF)
                    out.write(b.toByteArray()); out.flush()
                    val head = ByteArray(4)
                    if (!readN(head, 4)) { lastProbeReason = "no CONNECT reply"; return -1L }
                    if (head[0] != 0x05.toByte()) { lastProbeReason = "reply ver 0x" + Integer.toHexString(head[0].toInt()); return -1L }
                    if (head[1] != 0x00.toByte()) { lastProbeReason = "relay CONNECT status 0x" + Integer.toHexString(head[1].toInt()); return -1L }
                    // DESKTOP ping fix — ROOT CAUSE 4: xray replies SOCKS success
                    // IMMEDIATELY (before dialing the remote server), so timing
                    // up to the CONNECT reply measured only the LOCAL hop ->
                    // every config showed ~1 ms. The real tunnel delay = time to
                    // the FIRST BYTE of the HTTP response through the tunnel.
                    // TLS INSIDE the tunnel (v2rayNG-style HTTPS test):
                    // wrap the raw socket, handshake, then HTTP over TLS
                    // tls=true: TLS INSIDE tunnel (v2rayNG parity). tls=false:
                    // plain HTTP on port 80 — the fallback that measured
                    // reliably (build 043) when TLS over slow relays hit the
                    // read timeout (044).
                    val factory = javax.net.ssl.SSLSocketFactory.getDefault()
                        as javax.net.ssl.SSLSocketFactory
                    val ssl: java.net.Socket = if (tls)
                        factory.createSocket(s, host, 443, false) as javax.net.ssl.SSLSocket
                    else s
                    if (tls) (ssl as javax.net.ssl.SSLSocket).startHandshake()
                    val tout = ssl.getOutputStream()
                    val tin = ssl.getInputStream()
                    // DESKTOP ping fix (user: numbers >1100) — ROOT CAUSE:
                    // xray dials the REMOTE server lazily, on the first byte
                    // we send. So even with t0 after TLS, the first HTTP
                    // round also paid the whole tunnel dial. v2rayNG answer:
                    // TWO rounds on the same tunnel — round 1 warms it up
                    // (pays the lazy dial), round 2 rides the warm tunnel.
                    // Report min(r1, r2); a slow r1 (>2s) is reported as-is
                    // instead of risking a second round past the wall cap.
                    // 043-revert: ONE plain-HTTP round on port 80. No TLS
                    // handshake (timed out on slow relays), no warm-up round
                    // (doubled the wall time and still timed out via r2
                    // exceptions).
                    val req = ("GET /generate_204 HTTP/1.1\r\n" +
                        "Host: $host\r\n" +
                        "User-Agent: kuva-test/1.0\r\n" +
                        "Connection: close\r\n\r\n").toByteArray()
                    tout.write(req); tout.flush()
                    val first = ByteArray(16)
                    var got = 0
                    while (got < 16) {
                        val n = tin.read(first, got, 16 - got)
                        if (n < 0) break
                        got += n
                    }
                    if (got == 0) { lastProbeReason = "tunnel accepted but no HTTP response"; return -1L }
                    if (tls) runCatching { ssl.close() }
                    System.currentTimeMillis() - t0
                }
            } finally {
                runCatching { proc.destroyForcibly() }
                runCatching { cfg.delete() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "measureOutboundDelay failed: ${e.message}")
            lastProbeReason = "exception: ${e.message}"
            -1L
        }
    }

    /** Best-effort first bytes of a probe process's output for diagnostics. */
    private fun probeHead(proc: Process): String = runCatching {
        val n = proc.inputStream.available()
        if (n > 0) {
            val buf = ByteArray(minOf(n, 400))
            val got = proc.inputStream.read(buf)
            String(buf, 0, got).replace('\n', ' ').take(200)
        } else ""
    }.getOrDefault("")

    fun newController(handler: libv2ray.CoreCallbackHandler): libv2ray.CoreController =
        DesktopCoreController(handler)

    companion object {
        private const val TAG = "KuvaXray"
        const val TEST_URL = "https://www.gstatic.com/generate_204"

        @Volatile
        private var cachedBaseKey: String? = null

        @Synchronized
        fun xudpBaseKey(): String {
            cachedBaseKey?.let { return it }
            val bytes = ByteArray(32)
            java.security.SecureRandom().nextBytes(bytes)
            val key = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            cachedBaseKey = key
            return key
        }
    }
}

/** Long-lived core loop driven by an xray.exe subprocess (live ports 10808/10809). */
class DesktopCoreController(private val handler: libv2ray.CoreCallbackHandler) : libv2ray.CoreController {
    @Volatile private var proc: Process? = null
    @Volatile private var logThread: Thread? = null

    override fun startLoop(config: String, assets: Long): Long = try {
        val bin = EngineDirs.xrayBinary() ?: return -1L
        val cfg = File.createTempFile("kuva_live_", ".json").apply { writeText(config) }
        val p = ProcessBuilder(bin.absolutePath, "run", "-c", cfg.absolutePath)
            .redirectErrorStream(true).start()
        proc = p
        logThread = Thread {
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    handler.onEmitStatus(0, line)
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }
        handler.startup()
        0L
    } catch (e: Exception) { -1L }

    override fun stopLoop(): Long = try {
        proc?.destroyForcibly()
        proc = null
        handler.shutdown()
        0L
    } catch (_: Exception) { -1L }

    override fun measureDelay(tag: String, url: String): Long = -1L
    override fun isRunning(): Boolean = proc?.isAlive == true
}

/** Callback bridge kept byte-compatible with the Android service contract. */
abstract class KuvaCoreCallback : libv2ray.CoreCallbackHandler {
    override fun startup(): Long = 0
    override fun shutdown(): Long = 0
    override fun onEmitStatus(p0: Long, p1: String?): Long = 0
}
