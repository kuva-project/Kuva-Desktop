package com.kuva.vpn.core.engine

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

// PATCH 073b: real desktop URnetwork engine. Same child-process contract as
// the Android build (kuva-urnet core, "[ur]" line protocol) - see the Go
// sources in urnet/. Desktop differences: no TUN hand-off (xray owns the
// desktop TUN and relays to this core's local SOCKS), one exe for all.
@Singleton
class UrnetCoreManager @Inject constructor() {
    data class UrTunAddr(val v4: String, val v6: String, val p6: Int, val dns4: List<String>, val dns6: List<String>, val mtu: Int)
    data class UrCountry(val cc: String, val name: String, val loc: String, val n: Int)

    var onExited: (() -> Unit)? = null
    var onProvChanged: (() -> Unit)? = null
    var lastError: String? = null
    var coreStage: String? = null
    var upBytes: Long = 0
    var downBytes: Long = 0
    var provConnected: Int = 0
    var provTotal: Int = 0
    var provEvaluating: Int = 0

    private var process: Process? = null
    private val running = AtomicBoolean(false)
    @Volatile private var listening = AtomicBoolean(false)

    // state/account live under the app data dir, shared with the smoke test
    private fun dir(context: Context): File =
        File(System.getProperty("user.home"), ".kuva-vpn/urnet").apply { mkdirs() }
    private fun stateDir(context: Context) = File(dir(context), "state").apply { mkdirs() }
    private fun accountFile(context: Context) = File(dir(context), "account.jwt")
    private fun countriesCacheFile(context: Context) = File(dir(context), "countries.json")

    fun isAvailable(context: Context): Boolean = EngineDirs.urnetBinary() != null

    fun hasAccount(context: Context): Boolean = accountFile(context).let { it.exists() && it.length() > 0 }

    /** Runs -create once; returns (account name, recovery phrase). */
    fun createAccount(context: Context): Pair<String, String>? {
        val bin = EngineDirs.urnetBinary() ?: return null
        val st = stateDir(context); val acc = accountFile(context)
        return try {
            val p = ProcessBuilder(listOf(bin.absolutePath,
                "-create", "-state", st.absolutePath, "-account", acc.absolutePath))
                .redirectErrorStream(true).start()
            var name: String? = null; var seed: String? = null
            BufferedReader(InputStreamReader(p.inputStream)).forEachLine { line ->
                com.kuva.vpn.core.engine.CoreLogStore.append(context, line)
                if (line.startsWith("[ur] account ")) name = line.removePrefix("[ur] account ").trim()
                if (line.startsWith("[ur] seed ")) seed = line.removePrefix("[ur] seed ").trim()
            }
            if (!p.waitFor(120, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            val n = name ?: return null
            Pair(n, seed ?: "")
        } catch (e: Exception) {
            lastError = e.message; null
        }
    }

    /** Starts the device job serving a local SOCKS5 on socksPort. */
    fun start(context: Context, socksPort: Int, locationJson: String? = null): Boolean {
        if (running.get()) return true
        val bin = EngineDirs.urnetBinary() ?: run { lastError = "urnet core binary not found"; return false }
        if (!hasAccount(context)) createAccount(context) ?: run {
            lastError = "account creation failed"; return false
        }
        val st = stateDir(context); val acc = accountFile(context)
        listening.set(false); lastError = null
        val args = mutableListOf(bin.absolutePath,
            "-run", "-state", st.absolutePath, "-account", acc.absolutePath,
            "-socks", "127.0.0.1:$socksPort", "-desc", "kuva-desktop")
        // PATCH 073m: the location JSON rides the -location flag
        // (-country is the MOBILE network code - the old wiring never worked).
        
// PATCH 073v: base64 transport - ProcessBuilder on Windows eats the quotes of a raw JSON arg; the core decodes -location-b64
if (!locationJson.isNullOrBlank()) args.addAll(listOf("-location-b64", java.util.Base64.getEncoder().encodeToString(locationJson.toByteArray(Charsets.UTF_8))))
// PATCH 073q: prove what the child receives - compare with the
// working manual spawn; the stage ev below shows how it applied.

CoreLogStore.append(context, "[urnet] args: " + args.joinToString(" "))
        // PATCH 073d: pin provider dials to the physical adapter - without this
        // they follow the /1 routes into the xray tunnel and loop forever.
        physicalIfIndex()?.let { args.addAll(listOf("-egress", it.toString())) }
        return try {
            // 076: orphan sweep - kill leftover cores holding our ports
            runCatching {
                listOf("aether.exe", "pt.exe", "kuva-urnet-win.exe").forEach {
                    ProcessBuilder("taskkill", "/F", "/IM", it).start().waitFor()
                }
            }
            val p = ProcessBuilder(args).redirectErrorStream(true).start()
            process = p
            running.set(true)
            Thread {
                try {
                    BufferedReader(InputStreamReader(p.inputStream)).forEachLine { line ->
                        if (!line.startsWith("[ur] ")) {
                            com.kuva.vpn.core.engine.CoreLogStore.append(context, line)
                            return@forEachLine
                        }
                        val body = line.removePrefix("[ur] ")
                        when {
                            body.startsWith("listening") -> listening.set(true)
                            body.startsWith("error ") ->
                                lastError = body.removePrefix("error ").trim()
                            body.startsWith("ev ") -> {
                                // 073diag v2: every [ur] ev line logged, unconditionally
                                CoreLogStore.append(context, "[ur] " + body)
                                try {
                                    val o = org.json.JSONObject(body.removePrefix("ev ").trim())
                                    o.optString("s").takeIf { it.isNotBlank() }?.let { coreStage = it }
                                    provConnected = o.optInt("prov", provConnected)
                                    provTotal = maxOf(provTotal, o.optInt("total", provTotal))
                                    provEvaluating = o.optInt("eval", provEvaluating)
                                    if (o.optString("t") == "stats") {
                                        upBytes = o.optLong("up", upBytes)
                                        downBytes = o.optLong("down", downBytes)
                                    }
                                    onProvChanged?.invoke()
                                } catch (_: Exception) {}
                            }
                        }
                    }
                } catch (_: Exception) {}
                running.set(false); listening.set(false)
                onExited?.invoke()
            }.apply { isDaemon = true; start() }
            true
        } catch (e: Exception) {
            lastError = e.message; running.set(false); false
        }
    }

    /** PATCH 073d: index of the physical default-route adapter (0.0.0.0/0).
     *  The Go core pins its outbound sockets to it (IP_UNICAST_IF bind via
     *  connect.SetEgressInterfaceIndex) so its provider dials escape the
     *  host's xray tunnel instead of looping back into the relay. */
    private fun physicalIfIndex(): Int? = try {
        val out = ProcessBuilder("powershell", "-NoProfile", "-Command",
            "(Get-NetRoute -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Sort-Object RouteMetric | Select-Object -First 1).InterfaceIndex")
            .redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
        out.toIntOrNull()?.takeIf { it > 0 }
    } catch (_: Exception) { null }

    fun stop() {
        running.set(false); listening.set(false)
        runCatching { process?.destroyForcibly() }
        process = null
    }

    /** Blocks until the core reports its SOCKS listener (or timeout). */
    fun awaitSocksReady(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (listening.get()) return true
            if (!running.get()) return false
            Thread.sleep(100)
        }
        return false
    }

    /** Desktop: no TUN hand-off - xray owns the adapter. */
    fun awaitTunAddr(timeoutMs: Long): UrTunAddr? = null
    fun handTun(context: Context, fd: Any): Boolean = false

    fun cachedCountries(context: Context): List<UrCountry>? = try {
        val f = countriesCacheFile(context)
        if (f.exists()) parseCountries(f.readText()) else null
    } catch (_: Exception) { null }

    fun listCountries(context: Context): List<UrCountry>? {
        val bin = EngineDirs.urnetBinary() ?: return null
        if (!hasAccount(context)) return null
        return try {
            val locArgs = mutableListOf(bin.absolutePath,
                "-locations", "-state", stateDir(context).absolutePath,
                "-account", accountFile(context).absolutePath)
            physicalIfIndex()?.let { locArgs.addAll(listOf("-egress", it.toString())) }
            val p = ProcessBuilder(locArgs)
                .redirectErrorStream(true).start()
            var json: String? = null
            BufferedReader(InputStreamReader(p.inputStream)).forEachLine { line ->
                if (line.startsWith("[ur] locs ")) json = line.removePrefix("[ur] locs ").trim()
            }
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            val text = json ?: return null
            countriesCacheFile(context).writeText(text)
            parseCountries(text)
        } catch (_: Exception) { null }
    }

    private fun parseCountries(text: String): List<UrCountry>? = try {
        val arr = org.json.JSONObject(text).optJSONArray("countries") ?: return null
        val out = mutableListOf<UrCountry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(UrCountry(
                cc = o.optString("cc"),
                name = o.optString("name"),
                loc = o.optString("loc"),
                n = o.optInt("n"),
            ))
        }
        if (out.isEmpty()) null else out
    } catch (_: Exception) { null }

    /** The -country JSON for a picked country, read from the cache. */
    // PATCH 073n: UI stores "TR" (ISO-2 upper) but the -locations cache
    // stores "tr" (lowercased in locations.go) - the exact == never matched,
    // locJson stayed null and the core always fell back to best-available (US).
    
fun locationForCountry(context: Context, cc: String): String? {
        val want = cc.trim().lowercase()
        if (want.isBlank()) return null
        val hit = cachedCountries(context)?.firstOrNull { it.cc == want }
        return hit?.loc
    }
}
