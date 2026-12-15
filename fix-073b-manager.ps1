# PATCH 073b - real UrnetCoreManager desktop implementation
# Replaces the stub. Runs the Go core as a child process exactly like the
# Android build does:
#   first connect  -> -create  (account/seed lines) -> token file written
#   every connect  -> -run -state ... -account ... -socks 127.0.0.1:PORT
#   line contract  -> "[ur] listening ..." / "[ur] ev {...}" / "[ur] error ..."
#   countries      -> -locations  -> "[ur] locs {json}"  (cache file)
# The core serves a LOCAL SOCKS5 whose connections dial through URnetwork
# providers; xray keeps the desktop TUN and relays to this port.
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

$mgr = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $mgr)) { throw "missing: $mgr" }
Copy-Item $mgr "$mgr.bak-073b-$stamp"

$newManager = @'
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
        if (!locationJson.isNullOrBlank()) args.addAll(listOf("-country", locationJson))
        return try {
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
            val p = ProcessBuilder(listOf(bin.absolutePath,
                "-locations", "-state", stateDir(context).absolutePath,
                "-account", accountFile(context).absolutePath))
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
    fun locationForCountry(context: Context, cc: String): String? =
        cachedCountries(context)?.firstOrNull { it.cc == cc }?.loc
}
'@
Write-Norm $mgr $newManager
Write-Host "OK: UrnetCoreManager rewritten (real child-process engine)"

Write-Host "PATCH 073b applied."
Write-Host "backup: UrnetCoreManager.kt.bak-073b-$stamp"
