package com.kuva.desktop

import com.kuva.vpn.core.discovery.ConfigDiscoveryEngine
import com.kuva.vpn.core.config.parser.ShareLinkParser
import com.kuva.vpn.core.discovery.DefaultSources

/** Desktop diagnostic: run the REAL discovery engine against 4 live sources
 *  and print per-source fetch/parse counts, so we can see exactly where the
 *  free-config search produces nothing (fetch fail? parse 0? dedupe wipe?). */
object TestDiscovery {
    @JvmStatic
    fun main(args: Array<String>) = kotlinx.coroutines.runBlocking {
        val engine = ConfigDiscoveryEngine(ShareLinkParser())
        val sources = listOf(
            DefaultSources.RawUrl("[4] Au1rxx", "https://raw.githubusercontent.com/Au1rxx/free-vpn-subscriptions/main/output/v2ray-base64.txt"),
            DefaultSources.RawUrl("[9] AzadNet", "https://raw.githubusercontent.com/AzadNetCH/Clash/main/AzadNet.txt"),
            DefaultSources.RawUrl("[10] BarryFar", "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/All_Configs_Sub.txt"),
            DefaultSources.SubUrl("[2] NoMoreWalls", "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.txt"),
        )
        val collected = LinkedHashMap<String, com.kuva.vpn.domain.model.Profile>()
        for (src in sources) {
            print("[TestDiscovery] $src.name: ")
            val t0 = System.currentTimeMillis()
            val r = try {
                engine.discoverSource(
                    source = src,
                    existingFingerprints = emptySet(),
                    into = collected,
                    maxTotal = 50,
                    isCancelled = { false },
                    onFound = {},
                    minFromSource = 0,
                )
            } catch (e: Exception) {
                println("EXCEPTION ${e.message}")
                continue
            }
            println("found=${r.found} valid=${r.valid} err=${r.error} in ${System.currentTimeMillis()-t0}ms (pool=${collected.size})")
        }
        println("[TestDiscovery] TOTAL unique collected: ${collected.size}")
        kotlinx.coroutines.runBlocking { }
        collected.values.take(5).forEach { println("  sample: ${it.protocol} ${it.address}:${it.port} ${it.name.take(30)}") }
    }
}
