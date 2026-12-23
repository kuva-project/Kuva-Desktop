package com.kuva.vpn.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

enum class RoutingMode { BYPASS_SELECTED, ONLY_SELECTED }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: String = "system",
    // patch 340: brand theme id ("default" = gold/green; future ids map to Theme.kt palettes)
    val brandTheme: String = "default",
    val language: String = "system",
    val routingMode: RoutingMode = RoutingMode.BYPASS_SELECTED,
    val selectedApps: Set<String> = emptySet(),
    val bypassLan: Boolean = true,
    // Iranian domains (geosite:ir) and IPs (geoip:ir) go DIRECT instead of
    // through the tunnel - Iranian banks and gov sites block foreign IPs, and
    // it saves tunnel traffic. Routing rules come from the bundled geo files.
    val bypassIran: Boolean = true,
    val dnsProvider: String = "cloudflare",
    val customDns: String = "",
    val dnsLeakProtection: Boolean = true,
    val autoConnectLaunch: Boolean = false,
    val autoConnectBoot: Boolean = false,
    val autoReconnect: Boolean = true,
    val connTimeoutSec: Int = 15,
    val retryIntervalSec: Int = 5,
    val autoPingAfterImport: Boolean = true,
    val autoSelectMode: String = "manual", // manual | lowest_ping | best_performance
    val killSwitch: Boolean = false,
    // IPv6 ON by default: with v6 disabled the TUN only routes 0.0.0.0/0 and
    // Android keeps ::/0 on the PHYSICAL network - IPv6 traffic LEAKS past the
    // tunnel entirely. Google endpoints prefer v6 on WiFi, so signup requests
    // went out unproxied from Iran and failed ("Something went wrong") while
    // v2Box (which routes ::/0 through the tunnel) worked with the same config.
    val ipv6Enabled: Boolean = true,
    val statsEnabled: Boolean = true,
    val mtu: Int = 1420,
    val socksPort: Int = 10808,
    val speedTestLimitMB: Int = 10,
    // "xray" (config-driven) or "swift" (bundled configless MASQUE core)
    val engineMode: String = "swift",  // patch 244: Kuva Swift is the default engine
    // patch 375: URnetwork engine - an account exists (the core's -create
    // ran once) and the engine switch may enable "urnet"
    val urnetAccount: Boolean = false,
    // patch 377: UR exit country ("" = best available)
    val urnetCountry: String = "",
    val swiftH3: Boolean = false,      // HTTP/3 (QUIC) transport for Swift
    val swiftScanMode: String = "balanced", // 074u: aether --scan mode (turbo/balanced/thorough/verified/ironclad)
    val geoSource: String = "FDeghy/Iran-v2ray-rules", // Geo databases repo
    val showNotifSpeed: Boolean = false, // up/down speed in the status-bar notification
    val swiftPsiphon: Boolean = false, // psiphon layer on (dashboard switch)
    // patch 217: HOW the psiphon layer rides the MASQUE tunnel when
    // swiftPsiphon is on:
    //   "chain"   = --psiphon          (WARP -> Psiphon; exit = psiphon)
    //   "reverse" = --psiphon-reverse  (Psiphon -> WARP; exit = WARP)
    val swiftPsiphonMode: String = "chain",
    // preferred psiphon exit country: "" = Auto, otherwise ISO-2 like "US"/"DE"
    val swiftPsiphonCountry: String = "",
    // anti-DPI controls (patch 216). Fragment splits the TLS ClientHello;
    // noize is the core's obfuscation profile. Both default OFF to match the
    // core's and PattNG's defaults - with them always on, Hamrah-Aval
    // stalled the h2 data plane 30-60 s after every handshake.
    val swiftFragment: Boolean = false,
    // 074v: real aether noize profile. "auto" keeps the spike-proven
    // per-transport defaults (firewall on masque/gool, balanced on wg)
    val swiftNoizeMode: String = "auto",
    // custom MASQUE SNI; "" = the core's own default (www.cloudflare.com)
    val swiftSni: String = "",
    // 074x: user-added SNI domains shown in the picker list
    val swiftSniCustomList: Set<String> = emptySet(),
    // patch 357: swift transport - "masque" (default), "wireguard" (direct
    // WARP over UDP) or "gool" (wireguard carried inside masque)
    val swiftTransport: String = "masque",
    // PATCH 074g: preferred GOOL exit country - "" = Auto (any non-IR via
    // --exit-loc !IR), otherwise ISO-2 in NAT64,GB,FI,US which pin both
    // --nat64 <CC> and --exit-loc <CC> (spike --help: gool's exit country
    // IS the NAT64's; auto pool is exactly NL GB FI US)
    val goolCountry: String = "",
    // patch 357: wireguard persistent keepalive seconds (wg + gool only)
    val swiftKeepalive: Int = 5,
    // PATCH 074g-hotfix: desktop TUN toggle (restored - the 073 snapshot this
    // file was built from predated the desktopTun setting the service reads)
    val desktopTun: Boolean = true,
) {
    fun effectiveDnsServers(): List<String> = when (dnsProvider) {
        "cloudflare" -> listOf("1.1.1.1", "1.0.0.1")
        "google" -> listOf("8.8.8.8", "8.8.4.4")
        "quad9" -> listOf("9.9.9.9", "149.112.112.112")
        "adguard" -> listOf("94.140.14.14", "94.140.15.15")
        "custom" -> customDns.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        else -> listOf("1.1.1.1")
    }
}

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kuva_settings")

// patch 264: cap on the dead-server tombstone set, keeps DataStore small;
// entries beyond the cap are evicted arbitrarily
private const val DEAD_SERVER_CAP = 2000

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val theme = stringPreferencesKey("theme")
        val brandTheme = stringPreferencesKey("brand_theme")
        val language = stringPreferencesKey("language")
        val routingMode = stringPreferencesKey("routing_mode")
        val bypassIran = booleanPreferencesKey("bypass_iran")
        val selectedApps = stringSetPreferencesKey("selected_apps")
        val bypassLan = booleanPreferencesKey("bypass_lan")
        val dnsProvider = stringPreferencesKey("dns_provider")
        val customDns = stringPreferencesKey("custom_dns")
        val dnsLeak = booleanPreferencesKey("dns_leak")
        val autoLaunch = booleanPreferencesKey("auto_connect_launch")
        val autoBoot = booleanPreferencesKey("auto_connect_boot")
        val autoReconnect = booleanPreferencesKey("auto_reconnect")
        val connTimeout = intPreferencesKey("conn_timeout")
        val retryInterval = intPreferencesKey("retry_interval")
        val autoPing = booleanPreferencesKey("auto_ping")
        val autoSelect = stringPreferencesKey("auto_select")
        val killSwitch = booleanPreferencesKey("kill_switch")
        val ipv6 = booleanPreferencesKey("ipv6")
        val stats = booleanPreferencesKey("stats_enabled")
        val mtu = intPreferencesKey("mtu")
        val socksPort = intPreferencesKey("socks_port")
        val speedLimit = intPreferencesKey("speed_test_limit_mb")
        val swiftH3 = booleanPreferencesKey("swift_h3")
        val urnetAccount = booleanPreferencesKey("urnet_account")
        // patch 377
        val urnetCountry = stringPreferencesKey("urnet_country")
        val swiftScanMode = stringPreferencesKey("swift_scan_mode")
        val geoSource = stringPreferencesKey("geo_source")
        val showNotifSpeed = booleanPreferencesKey("notif_show_speed")
        // patch 217: psiphon chain direction; the legacy boolean stays the
        // on/off source for the dashboard switch, service gate and notif
        val swiftPsiphonMode = stringPreferencesKey("swift_psiphon_mode")
        val swiftFragment = booleanPreferencesKey("swift_fragment")
        val swiftNoizeMode = stringPreferencesKey("swift_noize_mode")
        val swiftSni = stringPreferencesKey("swift_sni")
        val swiftSniCustomList = stringSetPreferencesKey("swift_sni_custom_list_v1")
        // patch 357: wireguard keepalive (transport is session state - 357-f)
        val swiftKeepalive = intPreferencesKey("swift_keepalive")
        val desktopTunKey = booleanPreferencesKey("desktop_tun")   // PATCH 074g-hotfix
        // patch 264: tombstones of dead free-config servers (search memory)
        // v2: one-time amnesty. v1 entries were poisoned by desktop runs in
        // which every probe read dead (xray.exe missing / 1.5s cap too tight),
        // so the tombstone set grew to cover EVERY server and all later
        // searches returned 0 forever. Renaming the key starts it empty.
        val deadServers = stringSetPreferencesKey("dead_server_identities_v2")
        // patch 413: engine + transport + psiphon state are PERSISTED now -
        // first install has no keys and boots on the classic defaults
        // (swift / masque / psiphon off / auto); every later start restores
        // the user's last selections (user decision 2026-12-08, option B)
        val engine = stringPreferencesKey("engine_mode")
        val swiftTransportKey = stringPreferencesKey("swift_transport")
        val swiftPsiphonKey = booleanPreferencesKey("swift_psiphon")
        val swiftPsiphonCountryKey = stringPreferencesKey("swift_psiphon_country")
        val goolCountryKey = stringPreferencesKey("swift_gool_country")   // PATCH 074g
    }

    // patch 413: the session-only runtime flows are GONE - engine, swift
    // transport and the psiphon layer all read straight from DataStore.
    // The old patch-254 race is not coming back: it was caused by a forced
    // "swift" write after the first read, and no forced write exists here -
    // the very first emission IS the stored value (or the default on a
    // fresh install).
    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            themeMode = p[Keys.theme] ?: "system",
            brandTheme = p[Keys.brandTheme] ?: "default",
            language = p[Keys.language] ?: "system",
            routingMode = p[Keys.routingMode]?.let { runCatching { RoutingMode.valueOf(it) }.getOrNull() }
                ?: RoutingMode.BYPASS_SELECTED,
            selectedApps = p[Keys.selectedApps] ?: emptySet(),
            bypassLan = p[Keys.bypassLan] ?: true,
            bypassIran = p[Keys.bypassIran] ?: true,
            dnsProvider = p[Keys.dnsProvider] ?: "cloudflare",
            customDns = p[Keys.customDns] ?: "",
            dnsLeakProtection = p[Keys.dnsLeak] ?: true,
            autoConnectLaunch = p[Keys.autoLaunch] ?: false,
            autoConnectBoot = p[Keys.autoBoot] ?: false,
            autoReconnect = p[Keys.autoReconnect] ?: true,
            connTimeoutSec = p[Keys.connTimeout] ?: 15,
            retryIntervalSec = p[Keys.retryInterval] ?: 5,
            autoPingAfterImport = p[Keys.autoPing] ?: true,
            autoSelectMode = p[Keys.autoSelect] ?: "manual",
            killSwitch = p[Keys.killSwitch] ?: false,
            ipv6Enabled = p[Keys.ipv6] ?: true,
            statsEnabled = p[Keys.stats] ?: true,
            mtu = p[Keys.mtu] ?: 1420,
            socksPort = p[Keys.socksPort] ?: 10808,
            speedTestLimitMB = p[Keys.speedLimit] ?: 10,
            // patch 413: persisted - last picked engine; first install = swift
            engineMode = p[Keys.engine] ?: "swift",
            urnetAccount = p[Keys.urnetAccount] ?: false,
            urnetCountry = p[Keys.urnetCountry] ?: "",
            swiftH3 = p[Keys.swiftH3] ?: false,
            swiftScanMode = p[Keys.swiftScanMode] ?: "balanced",
            geoSource = p[Keys.geoSource] ?: "FDeghy/Iran-v2ray-rules",
            showNotifSpeed = p[Keys.showNotifSpeed] ?: false,
            // patch 413: persisted - psiphon on/off survives restarts
            swiftPsiphon = p[Keys.swiftPsiphonKey] ?: false,
            swiftPsiphonMode = p[Keys.swiftPsiphonMode] ?: "chain",
            // patch 413: persisted - "" = Auto on a fresh install
            swiftPsiphonCountry = p[Keys.swiftPsiphonCountryKey] ?: "",
            swiftFragment = p[Keys.swiftFragment] ?: false,
            swiftNoizeMode = p[Keys.swiftNoizeMode] ?: "auto",
            swiftSni = p[Keys.swiftSni] ?: "",
            swiftSniCustomList = p[Keys.swiftSniCustomList] ?: emptySet(),
            // patch 413: persisted - last transport; first install = masque
            swiftTransport = p[Keys.swiftTransportKey] ?: "masque",
            goolCountry = p[Keys.goolCountryKey] ?: "",   // PATCH 074g
            swiftKeepalive = p[Keys.swiftKeepalive] ?: 5,
            desktopTun = p[Keys.desktopTunKey] ?: true,
        )
    }

    /** Snapshot for the VPN service (non-suspend contexts). */
    val current: AppSettings get() = runBlocking { settings.first() }

    suspend fun setTheme(mode: String) = context.dataStore.edit { it[Keys.theme] = mode }

    // patch 340: brand theme selector (Settings → Theme card)
    suspend fun setBrandTheme(id: String) = context.dataStore.edit { it[Keys.brandTheme] = id }
    suspend fun setLanguage(lang: String) = context.dataStore.edit { it[Keys.language] = lang }
    suspend fun setRoutingMode(mode: RoutingMode) = context.dataStore.edit { it[Keys.routingMode] = mode.name }
    suspend fun setSelectedApps(apps: Set<String>) = context.dataStore.edit { it[Keys.selectedApps] = apps }
    suspend fun setBypassLan(b: Boolean) = context.dataStore.edit { it[Keys.bypassLan] = b }
    suspend fun setBypassIran(b: Boolean) = context.dataStore.edit { it[Keys.bypassIran] = b }
    suspend fun setDnsProvider(provider: String) = context.dataStore.edit { it[Keys.dnsProvider] = provider }
    suspend fun setCustomDns(dns: String) = context.dataStore.edit { it[Keys.customDns] = dns }
    suspend fun setDnsLeakProtection(b: Boolean) = context.dataStore.edit { it[Keys.dnsLeak] = b }
    suspend fun setAutoConnectLaunch(b: Boolean) = context.dataStore.edit { it[Keys.autoLaunch] = b }
    suspend fun setAutoConnectBoot(b: Boolean) = context.dataStore.edit { it[Keys.autoBoot] = b }
    suspend fun setAutoReconnect(b: Boolean) = context.dataStore.edit { it[Keys.autoReconnect] = b }
    suspend fun setConnTimeout(sec: Int) = context.dataStore.edit { it[Keys.connTimeout] = sec }
    suspend fun setRetryInterval(sec: Int) = context.dataStore.edit { it[Keys.retryInterval] = sec }
    suspend fun setAutoPing(b: Boolean) = context.dataStore.edit { it[Keys.autoPing] = b }
    suspend fun setAutoSelect(mode: String) = context.dataStore.edit { it[Keys.autoSelect] = mode }
    suspend fun setKillSwitch(b: Boolean) = context.dataStore.edit { it[Keys.killSwitch] = b }
    suspend fun setIpv6(b: Boolean) = context.dataStore.edit { it[Keys.ipv6] = b }
    suspend fun setSwiftH3(b: Boolean) = context.dataStore.edit { it[Keys.swiftH3] = b }
    // patch 413: persisted - the switch survives restarts
    suspend fun setSwiftPsiphon(b: Boolean) =
        context.dataStore.edit { it[Keys.swiftPsiphonKey] = b }

    /**
     * patch 217: psiphon chain direction, "chain" or "reverse"; anything
     * else is coerced to chain. The legacy swiftPsiphon boolean stays the
     * on/off source of truth for the dashboard switch, service gate and
     * notification, so picking a direction here also turns the layer on -
     * the settings card is where the mode is chosen, the dashboard switch
     * simply toggles it.
     */
    // patch 413: mode persists (it always did); picking a direction also
    // turns the layer ON - and since 413 that ON is persisted too, so the
    // whole psiphon state is one coherent bundle across restarts
    suspend fun setSwiftPsiphonMode(mode: String) {
        context.dataStore.edit {
            it[Keys.swiftPsiphonMode] = if (mode == "reverse") "reverse" else "chain"
        }
        setSwiftPsiphon(true)
    }

    /**
     * Preferred psiphon exit country. The core (aether) only accepts values
     * of exactly two ASCII letters (it uppercases and validates them), so we
     * store "" for Auto and uppercase ISO-2 codes otherwise - anything else
     * falls back to Auto.
     */
    // patch 413: persisted - "" = Auto, ISO-2 otherwise (unchanged rules)
    suspend fun setSwiftPsiphonCountry(cc: String) {
        val v = cc.trim().uppercase()
        val safe = if (v.length == 2 && v.all { it in 'A'..'Z' }) v else ""
        context.dataStore.edit { it[Keys.swiftPsiphonCountryKey] = safe }
    }
    // 074u: aether scan mode - whitelist keeps a corrupt key from
    // poisoning the spawn args
    suspend fun setSwiftScanMode(m: String) {
        val safe = if (m.trim().lowercase() in setOf("turbo", "balanced", "thorough", "verified", "ironclad")) m.trim().lowercase() else "balanced"
        context.dataStore.edit { it[Keys.swiftScanMode] = safe }
    }

    /** SNI must be a printable-ASCII host name without spaces, <=253 chars. */
    private fun sniSafe(v: String): String =
        v.trim().takeIf { s -> s.isNotEmpty() && s.length <= 253 &&
            s.all { it.code in 0x21..0x7e } } ?: ""

    suspend fun setSwiftFragment(b: Boolean) = context.dataStore.edit { it[Keys.swiftFragment] = b }
    // 074v: whitelist guard - a corrupt key must not poison the spawn args
    suspend fun setSwiftNoizeMode(m: String) {
        val safe = if (m.trim().lowercase() in setOf("auto", "firewall", "balanced", "off")) m.trim().lowercase() else "auto"
        context.dataStore.edit { it[Keys.swiftNoizeMode] = safe }
    }
    suspend fun setSwiftSni(v: String) = context.dataStore.edit { it[Keys.swiftSni] = sniSafe(v) }

    // 074x: apply the SNI and remember a custom domain in the picker list
    suspend fun setSwiftSniAndRemember(v: String) {
        val safe = sniSafe(v)
        context.dataStore.edit { p ->
            p[Keys.swiftSni] = safe
            if (safe.isNotBlank() && safe !in setOf("www.cloudflare.com", "chatgpt.com", "chess.com", "hcaptcha.com", "speedtest.net", "grok.com", "iranva.ir")) {
                p[Keys.swiftSniCustomList] = (p[Keys.swiftSniCustomList] ?: emptySet()) + safe
            }
        }
    }

    // 074x2: forget a custom SNI; if it was the active one, fall back to default
    suspend fun removeSwiftSniCustom(v: String) {
        val safe = sniSafe(v)
        context.dataStore.edit { p ->
            p[Keys.swiftSniCustomList] = (p[Keys.swiftSniCustomList] ?: emptySet()) - safe
            if (p[Keys.swiftSni] == safe) p[Keys.swiftSni] = ""
        }
    }

    /**
     * patch 357: swift transport selector. Whitelist-guarded - anything
     * unknown falls back to masque, the long-standing default, so a corrupt
     * write can never leave the core without a transport flag.
     */
    // patch 413: persisted - whitelist guard unchanged
    suspend fun setSwiftTransport(t: String) {
        val safe = when (t) {
            "wireguard", "gool" -> t
            else -> "masque"
        }
        context.dataStore.edit { it[Keys.swiftTransportKey] = safe }
    }

    /**
     * PATCH 074g: preferred gool exit country. Whitelist-guarded to the
     * NAT64 countries the spike help names as the auto pool - anything
     * else (and blank for Auto) stores as "".
     */
    /** PATCH 074g-hotfix2: desktop TUN toggle setter (SettingsViewModel). */
    suspend fun setDesktopTun(b: Boolean) = context.dataStore.edit { it[Keys.desktopTunKey] = b }

    suspend fun setGoolCountry(cc: String) {
        val safe = if (cc.uppercase().trim() in setOf("GB", "NL", "FI", "US")) cc.uppercase().trim() else ""
        context.dataStore.edit { it[Keys.goolCountryKey] = safe }
    }

    /** patch 357: wireguard persistent keepalive, seconds (wg + gool only). */
    suspend fun setSwiftKeepalive(sec: Int) =
        context.dataStore.edit { it[Keys.swiftKeepalive] = sec.coerceIn(2, 60) }
    suspend fun setGeoSource(src: String) = context.dataStore.edit { it[Keys.geoSource] = src }
    suspend fun setShowNotifSpeed(b: Boolean) = context.dataStore.edit { it[Keys.showNotifSpeed] = b }
    suspend fun setStatsEnabled(b: Boolean) = context.dataStore.edit { it[Keys.stats] = b }
    suspend fun setMtu(v: Int) = context.dataStore.edit { it[Keys.mtu] = v }
    suspend fun setSocksPort(v: Int) = context.dataStore.edit { it[Keys.socksPort] = v }
    suspend fun setSpeedTestLimit(mb: Int) = context.dataStore.edit { it[Keys.speedLimit] = mb }
    // patch 413: persisted - the last picked engine survives restarts;
    // first install still boots on swift (no key present)
    suspend fun setEngineMode(mode: String) {
        // patch 375: three engines - "xray" / "swift" / "urnet"
        val safe = when (mode) {
            "xray" -> "xray"
            "urnet" -> "urnet"
            else -> "swift"
        }
        context.dataStore.edit { it[Keys.engine] = safe }
    }

    /** patch 375: the UR account was opened (the core's -create succeeded) -
     *  the engine switch may now enable the "urnet" slot. */
    suspend fun setUrnetAccount() =
        context.dataStore.edit { it[Keys.urnetAccount] = true }

    /** patch 377: UR exit country ("" = best available). */
    suspend fun setUrnetCountry(cc: String) =
        context.dataStore.edit { it[Keys.urnetCountry] = cc }

    // patch 264: dead-server tombstones - server identities that failed a
    // ping, consulted by every free-config search so dead servers are never
    // re-imported. FREE scope only; subscriptions/personal never touched.
    suspend fun deadServers(): Set<String> =
        context.dataStore.data.first()[Keys.deadServers] ?: emptySet()

    suspend fun addDeadServers(ids: Collection<String>) {
        if (ids.isEmpty()) return
        context.dataStore.edit { prefs ->
            val merged = (prefs[Keys.deadServers] ?: emptySet()) + ids
            prefs[Keys.deadServers] =
                if (merged.size > DEAD_SERVER_CAP) merged.drop(merged.size - DEAD_SERVER_CAP).toSet()
                else merged
        }
    }

    suspend fun resetAll() {
        context.dataStore.edit { it.clear() }
    }
}
