package com.kuva.vpn.core.discovery

import android.util.Log
import com.kuva.vpn.core.config.parser.ShareLinkParser
import com.kuva.vpn.domain.model.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Free-configuration discovery. Fetches from PUBLIC sources only via HTTPS,
 * using official/authorized endpoints. Each source is an adapter implementing
 * [FreeConfigSource]; new sources plug in without touching the pipeline.
 *
 * Guarantees:
 *  - failures are isolated per-source and never damage existing data
 *  - duplicates are removed by content fingerprint
 *  - only syntactically valid configs survive validation
 */
@Singleton
class ConfigDiscoveryEngine @Inject constructor(
    private val shareLinkParser: ShareLinkParser,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // DESKTOP fix (free-config search empty): raw.githubusercontent.com is
    // BLOCKED without a tunnel on the user's network — the direct client
    // failed every source and the search returned 0 configs. When the core
    // is running, fetches must ride the LOCAL SOCKS the live xray.exe
    // serves (10808). Two clients: direct (bootstrap, no tunnel) and
    // tunnel (SOCKS 10808). pickClient() checks tunnel liveness per fetch.
    // PATCH 067: tunnel ports are NOT fixed at 10808. Plain-SOCKS sessions
    // bind 10808, TUN sessions (patch 055+) bind 10838 socks-in and 10839
    // http-in. The hard-coded 10808 probe failed during TUN, pickClient()
    // fell back to DIRECT, raw.githubusercontent is firewalled and every
    // source returned 0 configs. Probe all candidate ports per fetch.
    private class TunnelPort(val port: Int, val type: java.net.Proxy.Type)

    private val tunnelPorts = listOf(
        TunnelPort(10808, java.net.Proxy.Type.SOCKS),   // plain-SOCKS sessions
        TunnelPort(10838, java.net.Proxy.Type.SOCKS),   // TUN socks-in (patch 055+)
        TunnelPort(10839, java.net.Proxy.Type.HTTP),    // TUN http-in
    )

    @Volatile private var aliveTunnel: TunnelPort? = null

    private val tunnelClients: Map<TunnelPort, OkHttpClient> =
        tunnelPorts.associateWith { tp ->
            OkHttpClient.Builder()
                .proxy(java.net.Proxy(tp.type,
                    java.net.InetSocketAddress("127.0.0.1", tp.port)))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

    /** true when any local core port accepts loopback connections. */
    private fun tunnelAlive(): Boolean {
        for (tp in tunnelPorts) {
            val ok = runCatching {
                java.net.Socket().use { s ->
                    s.connect(java.net.InetSocketAddress("127.0.0.1", tp.port), 400)
                    true
                }
            }.getOrDefault(false)
            if (ok) { aliveTunnel = tp; return true }
        }
        aliveTunnel = null
        return false
    }

    /** Tunnel client when the core is running, direct otherwise. */
    private fun pickClient(): OkHttpClient {
        if (!tunnelAlive()) return client
        println("[KUVA-DESKTOP][067] discovery rides tunnel port ${aliveTunnel?.port}")
        return aliveTunnel?.let { tunnelClients[it] } ?: client
    }

    // patch 264: dead-server tombstone memory + randomized scan order
    private val rng = java.security.SecureRandom()
    @Volatile private var skipIdentities: Set<String> = emptySet()

    /** Search consults this set: a server that ever failed a ping is never
     *  re-imported, no matter which source or cosmetic rotation it comes from. */
    fun setDeadIdentities(ids: Set<String>) { skipIdentities = ids }

    /** Server identity for dead-server tombstones: protocol+address+port+
     *  secret+method+network+security. Cosmetics (sni/host/path/sid/fp) are
     *  deliberately excluded — panels and channels rotate them constantly,
     *  so the same server from any source must map to ONE identity. */
    fun serverIdentityOf(p: Profile): String = listOf(
        p.protocol.name, p.address.lowercase(), p.port,
        p.uuid, p.method, p.network.name, p.security.name,
    ).joinToString("|")

    data class SourceResult(
        val source: String,
        val found: Int,
        val valid: Int,
        val error: String?,
        val skippedDead: Int = 0,
    )

    data class DiscoveryReport(
        val results: List<SourceResult>,
        val newProfiles: List<Profile>,
    )

    /**
     * Fetches ONE source and parses it LINE BY LINE so that:
     *  - the "found" counter updates LIVE (via [onFound])
     *  - Stop is responsive even in the middle of one source
     *  - collection stops exactly at [maxTotal] unique configs
     * Dedup against [existingFingerprints] and [into].
     */
    suspend fun discoverSource(
        source: FreeConfigSource,
        existingFingerprints: Set<String>,
        into: LinkedHashMap<String, Profile>,
        maxTotal: Int = 100,
        isCancelled: () -> Boolean = { false },
        onFound: (Int) -> Unit = {},
        minFromSource: Int = 0,   // per-source quota (skip the cap check)
    ): SourceResult = withContext(Dispatchers.IO) {
        try {
            if (isCancelled()) return@withContext SourceResult(source.name, 0, 0, null)
            // some sources HTML-escape & as &amp; — unescape before parsing,
            // otherwise reality pbk/sid params are lost (core rejects config)
            // tunnel-first with direct retry: if the core is live but its
            // relay is dead, tunnel fetches fail — one direct attempt per
            // source keeps bootstrap sources reachable in that state.
            val raw = try {
                source.fetch(pickClient())
            } catch (e: Exception) {
                println("[KUVA-DESKTOP][067] tunnel fetch failed (${e.message}); retrying direct")
                if (!tunnelAlive()) throw e
                source.fetch(client)
            }.replace(Regex("&amp;", RegexOption.IGNORE_CASE), "&")
            // PATCH 070a: several catalog sources (Au1rxx, ...) publish ONE
            // base64 blob instead of plain links. A base64 body has no "://"
            // so the line scan filtered it out and the source returned 0
            // (Android decodes these; desktop never did). If the body carries
            // no link scheme and its charset is pure base64, decode ONCE.
            val looksBase64 = !raw.contains("://") &&
                raw.length > 64 &&
                raw.all { it.isWhitespace() || it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
            val rawLines: String = if (looksBase64) {
                println("[KUVA-DESKTOP][070a] base64 body (${raw.length} chars) - decoding")
                runCatching { String(java.util.Base64.getMimeDecoder().decode(raw)) }.getOrDefault(raw)
            } else raw
            var scanned = 0
            // perSource counter: quota mode ignores the global cap so small
            // sources still deliver their share before the cap kicks in later
            var perSource = 0
            var skippedDead = 0
            // patch 264: randomized scan order — every run starts at a random
            // offset into the source's pool, so repeated searches surface
            // different halves of large sources (AzadNet ~900, SoliSpirit ~880)
            val lines = rawLines.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.contains("://") }
                .toList()
            val ordered = if (lines.size > 1) {
                val start = rng.nextInt(lines.size)
                lines.drop(start) + lines.take(start)
            } else lines
            for (line in ordered) {
                if (isCancelled()) break
                // Quota: keep scanning this source while it still owes
                // configs (perSource < minFromSource), but the global cap of
                // maxTotal is ALWAYS enforced so the total can never exceed
                // the budget. (Fix: the previous patch stopped each source
                // after 8 LINES — most quota was never delivered and the
                // search came back nearly empty.)
                if (into.size >= maxTotal) break
                val parsed = runCatching { shareLinkParser.parse(line) }.getOrDefault(emptyList())
                for (p0 in parsed) {
                    if (into.size >= maxTotal) break
                    val p = p0.copy(
                        scope = Profile.Scope.FREE,
                        source = source.name,
                        discoveredAt = System.currentTimeMillis(),
                        fingerprintHash = Profile.fingerprintOf(p0),
                        isFromSearch = true,
                    )
                    val fp = p.fingerprintHash ?: continue
                    if (existingFingerprints.contains(fp) || into.containsKey(fp)) continue
                    // patch 264: tombstone check — dead servers never re-enter
                    val sid = serverIdentityOf(p)
                    if (sid in skipIdentities) { skippedDead++; continue }
                    into[fp] = p
                    scanned++
                    perSource++
                    onFound(into.size)
                    // per-source quota: once this source has delivered its
                    // share of unique configs, stop scanning it and move on.
                    if (minFromSource > 0 && perSource >= minFromSource) break
                }
            }
            // fallback: nothing found line-by-line but text looks like JSON batch
            if (scanned == 0 && into.isEmpty() &&
                (raw.trimStart().startsWith("{") || raw.trimStart().startsWith("["))) {
                val parsed = runCatching { shareLinkParser.parse(raw) }.getOrDefault(emptyList())
                for (p0 in parsed) {
                    if (isCancelled() || into.size >= maxTotal) break
                    val p = p0.copy(
                        scope = Profile.Scope.FREE,
                        source = source.name,
                        discoveredAt = System.currentTimeMillis(),
                        fingerprintHash = Profile.fingerprintOf(p0),
                        isFromSearch = true,
                    )
                    val fp = p.fingerprintHash ?: continue
                    if (existingFingerprints.contains(fp) || into.containsKey(fp)) continue
                    if (serverIdentityOf(p) in skipIdentities) { skippedDead++; continue }
                    into[fp] = p
                    scanned++
                    perSource++
                    onFound(into.size)
                }
            }
            SourceResult(source.name, scanned, scanned, null, skippedDead)
        } catch (e: Exception) {
            Log.w(TAG, "source ${source.name} failed: ${e.message}")
            SourceResult(source.name, 0, 0, e.message ?: "failed")
        }
    }

    suspend fun discover(
        sources: List<FreeConfigSource>,
        existingFingerprints: Set<String>,
        onProgress: (done: Int, total: Int, sourceName: String, found: Int) -> Unit = { _, _, _, _ -> },
    ): DiscoveryReport = withContext(Dispatchers.IO) {
        val allNew = LinkedHashMap<String, Profile>() // fingerprint -> profile (dedup)
        val results = mutableListOf<SourceResult>()

        sources.forEachIndexed { idx, source ->
            onProgress(idx, sources.size, source.name, allNew.size)
            val r = try {
                val raw = source.fetch(client)
                val profiles = shareLinkParser.parse(raw).map { p ->
                    p.copy(
                        scope = Profile.Scope.FREE,
                        source = source.name,
                        discoveredAt = System.currentTimeMillis(),
                        fingerprintHash = Profile.fingerprintOf(p),
                        isFromSearch = true,
                    )
                }
                // dedup within this batch and against existing repo
                val fresh = profiles.filter { p ->
                    p.fingerprintHash != null &&
                        !existingFingerprints.contains(p.fingerprintHash) &&
                        !allNew.containsKey(p.fingerprintHash)
                }
                fresh.forEach { allNew[it.fingerprintHash!!] = it }
                SourceResult(source.name, profiles.size, fresh.size, null)
            } catch (e: Exception) {
                Log.w(TAG, "source ${source.name} failed: ${e.message}")
                SourceResult(source.name, 0, 0, e.message ?: "failed")
            }
            results.add(r)
            onProgress(idx + 1, sources.size, source.name, allNew.size)
        }

        DiscoveryReport(results, allNew.values.toList())
    }

    companion object {
        private const val TAG = "KuvaDiscovery"
    }
}

/** Adapter contract — implement and register to add new public sources. */
interface FreeConfigSource {
    val name: String
    /** @return raw text possibly containing share links (plain, base64, html). */
    @Throws(Exception::class)
    suspend fun fetch(client: OkHttpClient): String
}

/** Built-in public source adapters (all user-removable via settings JSON). */
object DefaultSources {

    /**
     * Mirror fallback: raw.githubusercontent.com is unreachable from some
     * networks (connection resets before any data arrives). jsDelivr's public
     * CDN mirrors the exact same GitHub files on a different domain, so a
     * failed raw fetch is retried once against the jsDelivr equivalent.
     * The primary URL stays authoritative — the mirror is only a fallback.
     */
    private fun jsDelivrMirror(url: String): String? {
        val m = Regex(
            "https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+)"
        ).find(url.trim()) ?: return null
        val (owner, repo, branch, path) = m.destructured
        return "https://cdn.jsdelivr.net/gh/$owner/$repo@$branch/$path"
    }

    /**
     * GitHub API raw mirror: the official contents API serves the exact file
     * bytes with Accept: application/vnd.github.raw. api.github.com lives on
     * a different domain than raw.githubusercontent.com and is reachable
     * from networks where both raw.githubusercontent.com AND *.jsdelivr.net
     * are blocked. Unauthenticated rate limit is 60 req/h — plenty for the
     * eight catalog sources. Returns null when unusable (caller falls back).
     */
    private fun fetchApiRaw(client: OkHttpClient, url: String): String? {
        val m = Regex(
            "https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+)"
        ).find(url.trim()) ?: return null
        val (owner, repo, branch, path) = m.destructured
        return try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$owner/$repo/contents/$path?ref=$branch")
                .header("Accept", "application/vnd.github.raw")
                .header("User-Agent", "KUVAVpn/1.0 (config discovery)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Plain blocking GET of a text resource; throws on non-2xx. */
    private fun fetchUrl(client: OkHttpClient, url: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", "KUVAVpn/1.0 (config discovery)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    /** fetchUrl with one automatic jsDelivr retry when the primary fails. */
    private fun fetchWithMirror(client: OkHttpClient, url: String): String {
        return try {
            fetchUrl(client, url)
        } catch (e: Exception) {
            // mirror 1: official GitHub contents API (serves raw bytes)
            fetchApiRaw(client, url)?.let { return it }
            // mirror 2: jsDelivr CDN
            val mirror = jsDelivrMirror(url)
            if (mirror != null) {
                try {
                    return fetchUrl(client, mirror)
                } catch (_: Exception) { /* fall through: rethrow primary error */ }
            }
            throw e
        }
    }

    /** Raw file endpoints (GitHub raw, gist, any public URL serving config lists). */
    class RawUrl(
        override val name: String,
        private val url: String,
    ) : FreeConfigSource {
        override suspend fun fetch(client: OkHttpClient): String =
            fetchWithMirror(client, url)
    }

    /**
     * GitHub: fetches file listings of a public repo via the official REST API
     * (public access, no bypassing). Optionally authenticated via token to
     * raise rate limits (user-supplied, stored encrypted).
     */
    class GitHubRepo(
        override val name: String,
        private val repo: String,          // "owner/repo"
        private val path: String,          // in-repo path to config files
        private val githubToken: String? = null,
    ) : FreeConfigSource {
        override suspend fun fetch(client: OkHttpClient): String {
            val api = "https://api.github.com/repos/$repo/contents/$path"
            val rb = Request.Builder().url(api)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "KUVAVpn/1.0")
            githubToken?.takeIf { it.isNotBlank() }?.let { rb.header("Authorization", "Bearer $it") }
            client.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("GitHub HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                // extract download_url fields
                val urls = Regex("\"download_url\"\\s*:\\s*\"([^\"]+)\"").findAll(body)
                    .map { it.groupValues[1].replace("\\u0026", "&") }
                    .toList()
                val sb = StringBuilder()
                urls.take(MAX_FILES).forEach { u ->
                    try {
                        sb.appendLine(fetchWithMirror(client, u))
                    } catch (_: Exception) { }
                }
                return sb.toString()
            }
        }
        companion object { private const val MAX_FILES = 10 }
    }

    /**
     * Public Telegram configuration feed via the official t.me web preview
     * (public channel posts are publicly viewable; no authentication bypass,
     * no private access). Extracts links posted in recent public posts.
     */
    class TelegramPublic(
        override val name: String,
        private val channel: String,       // public channel username (no @)
        private val postLimit: Int = 5,
    ) : FreeConfigSource {
        override suspend fun fetch(client: OkHttpClient): String {
            val sb = StringBuilder()
            // t.me/s/<channel> is the public HTML preview of recent posts
            val req = Request.Builder().url("https://t.me/s/$channel")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("t.me HTTP ${resp.code}")
                val html = resp.body?.string().orEmpty()
                // extract share links and base64 blocks from post text
                val linkPattern = Regex("""(?:vless|vmess|trojan|ss|socks5?)://[^\s<>"']+""")
                linkPattern.findAll(html).forEach { sb.appendLine(it.value) }
            }
            return sb.toString()
        }
    }

    /**
     * Subscription/custom URL. Accepts plain share-link lists AND base64
     * subscription bodies (decoded automatically, standard or URL-safe
     * alphabet, padded or not). Comment/header lines are ignored by the
     * share-link parser downstream.
     */
    class SubUrl(
        override val name: String,
        private val url: String,
    ) : FreeConfigSource {
        override suspend fun fetch(client: OkHttpClient): String {
            val body = fetchWithMirror(client, url.trim()).trim()
            // plain share-link list: pass through untouched
            if (body.contains("://")) return body
            // base64 subscription: try standard then URL-safe alphabets
            val cleaned = body.replace(Regex("\\s+"), "")
            val decoded = runCatching {
                android.util.Base64.decode(cleaned, android.util.Base64.DEFAULT).toString(Charsets.UTF_8)
            }.recoverCatching {
                android.util.Base64.decode(cleaned, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP).toString(Charsets.UTF_8)
            }.getOrDefault(body)
            return if (decoded.contains("://")) decoded else body
        }
    }
}
