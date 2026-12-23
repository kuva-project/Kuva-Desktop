package com.kuva.vpn.core.engine

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP ENGINE: the Android go binding (libv2ray/CoreController) is
// replaced by an xray.exe subprocess - the same split the working desktop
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
                // resources - that must NOT throw (it reset `initialized` and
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
    /** Last failure reason of the most recent probe - ConfigTester prints it
     *  to the console so a failing ping run is diagnosable from build_log.txt
     *  without a debugger. */
    @Volatile
    var lastProbeReason: String? = null

    fun measureOutboundDelay(configJson: String, testUrl: String, tls: Boolean = true): Long {
        lastProbeReason = null
        return try {
            val bin = EngineDirs.xrayBinary() ?: run { lastProbeReason = "no xray binary"; return -1L }
            // DESKTOP ping fix - ROOT CAUSE 2: org.json does NOT preserve key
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
            // can't bind it - the probe would then talk to the STALE tunnel and
            // time out. Bail out fast with an explicit reason.
            val occupied = runCatching {
                java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 150) }
                true
            }.getOrDefault(false)
            if (occupied) { lastProbeReason = "test port $socksPort already occupied (leaked core?)"; return -1L }
            val cfg = File.createTempFile("kuva_test_", ".json").apply { writeText(configJson) }
            val proc = ProcessBuilder(bin.absolutePath, "run", "-c", cfg.absolutePath)
                .redirectErrorStream(true).start()
            // DESKTOP ping fix - ROOT CAUSE of every relay ping timing out:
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
                // 043-revert (user request): t0 before the SOCKS connect -
                // the build that measured sanely (plain HTTP, port 80).
                val t0 = System.currentTimeMillis()
                java.net.Socket().use { s ->
                    s.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 3000)
                    val tSocks = System.currentTimeMillis()
                    s.soTimeout = 9000
                    val ins = s.getInputStream()
                    // DESKTOP ping fix - ROOT CAUSE 3: the old reader took ONE
                    // byte of the greeting (left 0x00 in the buffer) and one
                    // read() for the CONNECT reply - which then either saw the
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
                    // v2rayNG parity (user request): the test URL is HTTPS -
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
                    // PATCH 050 (2026-12-11): consume the REST of the SOCKS5
                    // reply - BND.ADDR/BND.PORT (6 bytes IPv4, 1+len+2 domain,
                    // 18 IPv6). Leftover bytes sat in the stream buffer and
                    // the TLS handshake then read them as a ServerHello ->
                    // "Unsupported or unrecognized SSL message" on EVERY
                    // tls=true probe (plain-80 never noticed the junk). This
                    // is why patch 048's TLS-first path always failed.
                    fun readTail(extra: Int): Boolean {
                        val rest = ByteArray(extra)
                        return readN(rest, extra)
                    }
                    when (head[3]) {
                        0x01.toByte() -> if (!readTail(6)) { lastProbeReason = "no SOCKS reply tail (v4)"; return -1L }
                        0x03.toByte() -> {
                            val lb = ByteArray(1)
                            if (!readN(lb, 1)) { lastProbeReason = "no SOCKS reply tail (dom len)"; return -1L }
                            val n = lb[0].toInt() and 0xFF
                            if (!readTail(n + 2)) { lastProbeReason = "no SOCKS reply tail (dom)"; return -1L }
                        }
                        0x04.toByte() -> if (!readTail(18)) { lastProbeReason = "no SOCKS reply tail (v6)"; return -1L }
                    }
                    val tReply = System.currentTimeMillis()
                    // DESKTOP ping fix - ROOT CAUSE 4: xray replies SOCKS success
                    // IMMEDIATELY (before dialing the remote server), so timing
                    // up to the CONNECT reply measured only the LOCAL hop ->
                    // every config showed ~1 ms. The real tunnel delay = time to
                    // the FIRST BYTE of the HTTP response through the tunnel.
                    // TLS INSIDE the tunnel (v2rayNG-style HTTPS test):
                    // wrap the raw socket, handshake, then HTTP over TLS
                    // tls=true: TLS INSIDE tunnel (v2rayNG parity). tls=false:
                    // plain HTTP on port 80 - the fallback that measured
                    // reliably (build 043) when TLS over slow relays hit the
                    // read timeout (044).
                    val factory = javax.net.ssl.SSLSocketFactory.getDefault()
                        as javax.net.ssl.SSLSocketFactory
                    val ssl: java.net.Socket = if (tls)
                        factory.createSocket(s, host, 443, false) as javax.net.ssl.SSLSocket
                    else s
                    if (tls) (ssl as javax.net.ssl.SSLSocket).startHandshake()
                    val tTls = System.currentTimeMillis()
                    val tout = ssl.getOutputStream()
                    val tin = ssl.getInputStream()
                    // PATCH 051 (2026-12-11): two rounds on ONE TLS session,
                    // report min - v2rayN parity (pooled HttpClient, two GETs,
                    // min). Field data from patch 050: round 1 pays the lazy
                    // dial + full TLS handshake (tlsDial 1100-4400 ms); round
                    // 2 rides the established session at ~pure tunnel RTT
                    // (160-926 ms) - exactly Android's 125-721 range. The
                    // failed patch 046 did keep-alive on plain-80; the resets
                    // came from that flaky path, not from keep-alive itself.
                    // generate_204 has an empty body, so the session is idle
                    // again after the header block.
                    fun readHeaderBlock(): Boolean {
                        val one = ByteArray(1)
                        var state = 0
                        while (true) {
                            val n = tin.read(one)
                            if (n < 0) return false
                            val c = one[0].toInt()
                            state = when {
                                state == 0 && c == '\r'.code -> 1
                                state == 1 && c == '\n'.code -> 2
                                state == 2 && c == '\r'.code -> 3
                                state == 3 && c == '\n'.code -> -1
                                c == '\r'.code -> 1
                                else -> 0
                            }
                            if (state == -1) return true
                        }
                    }
                    val connHeader = if (tls) "keep-alive" else "close"
                    val req = ("GET /generate_204 HTTP/1.1\r\n" +
                        "Host: $host\r\n" +
                        "User-Agent: kuva-test/1.0\r\n" +
                        "Connection: $connHeader\r\n\r\n").toByteArray()
                    tout.write(req); tout.flush()
                    if (!readHeaderBlock()) { lastProbeReason = "tunnel accepted but no HTTP response"; return -1L }
                    val r1 = System.currentTimeMillis() - t0
                    var r2 = -1L
                    if (tls) {
                        r2 = runCatching {
                            tout.write(req); tout.flush()
                            val t2 = System.currentTimeMillis()
                            if (!readHeaderBlock()) return@runCatching -1L
                            System.currentTimeMillis() - t2
                        }.getOrDefault(-1L)
                    }
                    if (tls) runCatching { ssl.close() }
                    val ms = if (r2 in 1..4999) minOf(r1, r2) else r1
                    // PATCH 052 (2026-12-11): diagnostic seg line ONLY on
                    // failure - successful probes keep the console clean.
                    if (ms !in 1..4999) {
                        println("[KuvaXray] seg SLOW/ODD host=$host tls=$tls r1=${r1}ms r2=${r2}ms reported=$ms")
                    }
                    ms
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
        // PATCH 071: cap xray_error.log BEFORE the core opens it. If it grew
        // past 10MB, rotate to .old (previous .old deleted). Only runs before
        // spawn so a live session's open file handle is never touched. The
        // path is read from the config JSON (log.error), not hardcoded.
        runCatching {
            val errPath = org.json.JSONObject(config)
                .optJSONObject("log")?.optString("error").orEmpty()
            if (errPath.isNotEmpty()) {
                val f = java.io.File(errPath)
                if (f.isFile && f.length() > 10L * 1024 * 1024) {
                    val old = java.io.File(f.parentFile, f.name + ".old")
                    old.delete()
                    if (f.renameTo(old)) println("[KUVA-DESKTOP][071] rotated ${f.name} -> ${old.name} (${"%.1f".format(old.length() / 1048576.0)} MB)")
                }
            }
        }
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
