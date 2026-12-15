package com.kuva.vpn.core.diagnostics

import android.util.Log
import com.kuva.vpn.core.config.XrayConfigBuilder
import com.kuva.vpn.core.engine.XrayCoreManager
import com.kuva.vpn.domain.model.Profile
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Real connectivity measurements for configurations.
 *
 * Ping  = TCP connect latency to server:port (true network RTT to the endpoint)
 *         plus, when the core is available, a full proxy round-trip via
 *         MeasureOutboundDelay. TCP fallback keeps testing usable on any device.
 * Speed = size-limited HTTP download/upload THROUGH a temporary core instance
 *         for that specific config.
 */
@Singleton
class ConfigTester @Inject constructor(
    private val xray: XrayCoreManager,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) {
    // Relay pings are serialized: every temp core binds the SAME test SOCKS
    // port, so concurrent measurements would fight over the bind and most
    // would falsely report -1.
    private val pingMutex = Mutex()
    /** Test one profile's latency. @return ms, or -1 if unreachable. */
    suspend fun testPing(profile: Profile): Int = withContext(Dispatchers.IO) {
        // v2rayNG semantics (user's final pick): the displayed ping IS the
        // tunnel delay — TCP + protocol handshake + server-side dial of the
        // test URL (MeasureOutboundDelay). The raw-socket TCP ms is NOT shown.
        pingMutex.withLock {
            val cfg = XrayConfigBuilder.buildTestConfig(profile, TEST_SOCKS_PORT)
            val ms = xray.measureOutboundDelay(cfg, XrayCoreManager.TEST_URL).toInt()
            if (ms in 1..4999) ms else -1
        }
    }

    /**
     * Batch ping, TWO STAGES like v2rayNG, so a 100-config list finishes in
     * seconds instead of minutes:
     *  1) raw TCP reachability — fully parallel socket connects with a 1.5 s
     *     cap; every dead server fails fast instead of burning the core's
     *     multi-second timeout each;
     *  2) real relay delay through the core — PARALLEL (16 workers on
     *     distinct test ports), only for the configs that passed stage 1;
     *     results stream to the caller row-by-row as they land (patch 355).
     */
    suspend fun testPingBatch(
        profiles: List<Profile>,
        shouldCancel: (() -> Boolean)? = null,
        onResult: suspend (Long, Int) -> Unit,
    ) = coroutineScope {
        // native core must be initialized before measureOutboundDelay can work
        runCatching { xray.initCoreEnv(appContext) }
        // Stage 1 TCP probe = fast dead-filter ONLY (v2rayNG-style display:
        // the tunnel delay is what gets shown, stage 1 just avoids burning a
        // core spawn on servers whose port is closed).
        val verdicts = profiles.map { p ->
            async(Dispatchers.IO) { p.id to tcpAlive(p) }
        }.awaitAll()
        verdicts.filter { !it.second }.forEach { onResult(it.first, -1) }
        // Stage 2 — relay delay through the core, 12 workers in PARALLEL.
        // Each worker builds its config on a DISTINCT test port (10812..10823):
        // sharing one port was exactly why parallel relay pings used to return
        // bind-race garbage, and going serial instead made a 100-config list
        // take minutes because every dead relay burned the native ~5s timeout.
        // The withTimeoutOrNull(2s) race cap bounds the worst case regardless
        // of the native timeout (a healthy relay answers well under 1 s, so
        // 2 s still leaves a wide margin); a leaked native call dies on its
        // own shortly after and the port is free again by the next round.
        val alive = profiles.filter { p -> verdicts.any { it.first == p.id && it.second } }
        // DESKTOP ping fix: 6 parallel workers (was 16) — every worker spawns
        // its own xray.exe; 16 concurrent spawns starved the CPU, ready-wait
        // blew past the wall cap and EVERY relay read as dead/timeout.
        alive.chunked(6).forEach { chunk ->
            // cooperative cancellation between chunks: stopped ping leaves
            // the not-yet-tested rows untested (pingMs stays null)
            if (shouldCancel?.invoke() == true) return@forEach
            // measurements run in parallel on distinct ports, but the results
            // are COLLECTED first and delivered to onResult SEQUENTIALLY after
            // awaitAll: onResult mutates non-thread-safe state in the callers
            // (LinkedHashMap batch buffer + counters) — calling it from 12 IO
            // threads at once crashed with ConcurrentModificationException
            // patch 355: LIVE per-row delivery. Workers stream each finished
            // measurement into a Channel; ONE collector coroutine drains it and
            // calls onResult sequentially — the UI updates row-by-row the
            // moment a result lands instead of waiting for the whole chunk
            // awaitAll, while keeping the single-threaded delivery the
            // callers' non-thread-safe state requires (concurrent onResult
            // calls once crashed with ConcurrentModificationException).
            val chan = Channel<Pair<Long, Int>>(Channel.UNLIMITED)
            val jobs = chunk.mapIndexed { i, p ->
                async(Dispatchers.IO) {
                    // port = slot index: guaranteed distinct within the chunk
                    val port = TEST_SOCKS_PORT + i
                    chan.send(p.id to relayPingBounded(p, port))
                }
            }
            val collector = launch {
                for (r in chan) onResult(r.first, r.second)  // v2rayNG: tunnel ms IS the shown ping
            }
            jobs.forEach { it.await() }
            chan.close()
            collector.join()
        }
    }

    // patch 355: cap 2s -> 1.5s. A healthy relay answers well under 300 ms;
    // the old 2 s only let every DEAD relay burn the full window. 1.5 s keeps
    // a wide margin over even the slowest healthy relay and cuts worst-case
    // batch time ~25%.
    /** Relay delay, desktop wall-clock cap 12s. The blocking probe CANNOT be
     *  cancelled mid-flight by withTimeoutOrNull (no suspension points), so
     *  the cap must exceed the probe's internal worst case (~10.6s: 4.5s core
     *  ready + 6s SOCKS read) or healthy-but-slow probes got dropped as dead.
     *  Returned ms counts the probe ONLY (t0 after the core is ready).
     *  Sanity window 1..4999 filters timeout artifacts. */
    private suspend fun relayPingBounded(p: Profile, port: Int): Int {
        // PATCH 048 (2026-12-11): TLS-FIRST, single round — Android parity.
        // Android's libv2ray probe runs over HTTPS/443 and shows 100-300 ms;
        // the plain-80 path (043-revert) is the flaky/slow one: relays reset
        // or stall it ("Read timed out"/"Connection reset") and inflate the
        // number. The 044 TLS timeouts were caused by the one-byte read bugs
        // that are now fixed (exact-length SOCKS reads). Two-round keep-alive
        // (046) and two-round cold dials (047) both made it worse on
        // xhttp/ws transports: every SOCKS connection opens a FRESH transport
        // request, so there is no warm tunnel to ride. If TLS fails, fall
        // back to plain-80 once, then alt-port (+8) TLS.
        // PATCH 064: bound the WHOLE fallback chain. A broken relay used to
        // burn up to 3 attempts x 16s (48s) and pin its entire parallel
        // chunk. Once 8s is spent, remaining fallbacks are skipped (-1);
        // healthy relays answer in under 1s and are never affected.
        val t0 = System.currentTimeMillis()
        relayPingOnce(p, port, tls = true).let { if (it != -1) return it }
        if (System.currentTimeMillis() - t0 < 8_000)
            relayPingOnce(p, port, tls = false).let { if (it != -1) return it }
        if (System.currentTimeMillis() - t0 < 8_000)
            return relayPingOnce(p, port + 8, tls = true)
        return -1
    }

    private suspend fun relayPingOnce(p: Profile, port: Int, tls: Boolean): Int {
        val ms = kotlinx.coroutines.withTimeoutOrNull(16000) {
            val cfg = XrayConfigBuilder.buildTestConfig(p, port)
            xray.measureOutboundDelay(cfg, XrayCoreManager.TEST_URL, tls).toInt()
        } ?: run {
            println("[KuvaTester] ${p.name}: wall cap 16s exceeded (port $port tls=$tls)")
            return -1
        }
        if (ms in 1..4999) return ms
        println("[KuvaTester] ${p.name}: ms=$ms out of sanity window (port $port tls=$tls) reason=${xray.lastProbeReason}")
        return -1
    }

    /** Raw TCP connect probe: is the server port open within 1.2 s? */
    private fun tcpAlive(p: Profile): Boolean = runCatching {
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress(p.address, p.port), 1200)
            true
        }
    }.getOrDefault(false)

    /**
     * Bandwidth-conscious speed test THROUGH a temporary core for this config.
     * Downloads up to limitMB (default 10 MB), measures achieved rate.
     */
    /** Ensure native core env exists before proxy speed tests. */
    suspend fun initSpeedEnv() = withContext(Dispatchers.IO) {
        runCatching { xray.initCoreEnv(appContext) }
    }

    /**
     * Real throughput test THROUGH the proxy: starts a temporary Xray core
     * (closed loop controller, no TUN needed), then downloads/uploads via its
     * SOCKS port. @return (downKBs, upKBs); 0.0 means the proxy didn't pass.
     */
    suspend fun testSpeed(profile: Profile, limitMB: Int = 10): Pair<Double, Double> =
        withContext(Dispatchers.IO) {
            runCatching { xray.initCoreEnv(appContext) }
            val cfg = XrayConfigBuilder.buildTestConfig(profile, TEST_SOCKS_PORT)

            val handler = object : com.kuva.vpn.core.engine.KuvaCoreCallback() {}
            val controller = xray.newController(handler)
            // startLoop BLOCKS while the core runs (same as the VPN service) —
            // it must run on its own coroutine; here we wait until the SOCKS
            // inbound accepts connections, and stopLoop in finally unblocks it.
            var started = false
            val testScope = kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
            try {
                testScope.launch { runCatching { controller.startLoop(cfg, -1) } }
                val deadline = System.currentTimeMillis() + 10_000
                while (System.currentTimeMillis() < deadline) {
                    started = try {
                        java.net.Socket().use {
                            it.connect(java.net.InetSocketAddress("127.0.0.1", TEST_SOCKS_PORT), 300)
                        }
                        true
                    } catch (_: Exception) {
                        kotlinx.coroutines.delay(150)
                        false
                    }
                    if (started) break
                }
            } catch (e: Exception) {
                Log.w(TAG, "temp core start failed: ${e.message}")
            }
            if (!started) {
                runCatching { controller.stopLoop() }
                testScope.cancel()
                return@withContext Pair(0.0, 0.0)
            }

            val client = OkHttpClient.Builder()
                .proxy(java.net.Proxy(java.net.Proxy.Type.SOCKS,
                    java.net.InetSocketAddress("127.0.0.1", TEST_SOCKS_PORT)))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

            var downKbps = 0.0
            var upKbps = 0.0

            // ---- download ----
            try {
                val start = System.nanoTime()
                var bytes = 0L
                val req = Request.Builder()
                    .url("https://speed.cloudflare.com/__down?bytes=${limitMB * 1_000_000}")
                    .build()
                client.newCall(req).execute().use { resp ->
                    val src = resp.body?.byteStream() ?: return@use
                    val buf = ByteArray(64 * 1024)
                    while (bytes < limitMB * 1_000_000L) {
                        // a mid-test stream reset must not discard the bytes
                        // already downloaded (the full 10 MB often never arrives)
                        val n = try { src.read(buf) } catch (_: Exception) { -1 }
                        if (n < 0) break
                        bytes += n
                    }
                }
                val elapsedMs = (System.nanoTime() - start) / 1_000_000
                if (elapsedMs > 200 && bytes > 0) {
                    downKbps = bytes * 8.0 / elapsedMs // kbit/s
                }
            } catch (e: Exception) {
                Log.d(TAG, "speed down test: ${e.message}")
            }

            // ---- upload (smaller cap: 1 MB) ----
            try {
                val payload = ByteArray(1_000_000)
                val start = System.nanoTime()
                val req = Request.Builder()
                    .url("https://speed.cloudflare.com/__up")
                    .post(payload.toRequestBody("application/octet-stream".toMediaType()))
                    .build()
                client.newCall(req).execute().use { }
                val elapsedMs = (System.nanoTime() - start) / 1_000_000
                if (elapsedMs > 200) {
                    upKbps = payload.size * 8.0 / elapsedMs
                }
            } catch (e: Exception) {
                Log.d(TAG, "speed up test: ${e.message}")
            }

            runCatching { controller.stopLoop() }
            testScope.cancel()
            Pair(downKbps / 8.0, upKbps / 8.0) // convert to KB/s
        }

    private fun tcpLatency(host: String, port: Int, timeoutMs: Int): Int {
        return try {
            val start = System.nanoTime()
            java.net.Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
            }
            ((System.nanoTime() - start) / 1_000_000).toInt()
        } catch (_: Exception) {
            -1
        }
    }

    companion object {
        private const val TAG = "KuvaTester"
        // 10808/10809 are reserved for the live VPN core (socks/http); the temp
// speed-test core MUST use a different port or its inbound can't bind.
private const val TEST_SOCKS_PORT = 10812
    }
}
