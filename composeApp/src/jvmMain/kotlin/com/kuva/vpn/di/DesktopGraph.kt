package com.kuva.vpn.di

import android.content.Context
import com.kuva.vpn.data.db.ConnectionHistoryDao
import com.kuva.vpn.data.db.KuvaDatabase
import com.kuva.vpn.data.db.ProfileDao
import com.kuva.vpn.data.db.SubscriptionDao
import com.kuva.vpn.data.repository.ConnectionRepositoryImpl
import com.kuva.vpn.data.repository.ProfileRepositoryImpl
import com.kuva.vpn.domain.repository.ConnectionRepository
import com.kuva.vpn.domain.repository.ProfileRepository
import com.kuva.vpn.data.crypto.FieldCrypto
import com.kuva.vpn.data.settings.SettingsRepository
import com.kuva.vpn.core.control.VpnControl
import com.kuva.vpn.core.diagnostics.ConfigTester
import com.kuva.vpn.core.diagnostics.ExitIpChecker
import com.kuva.vpn.core.config.parser.ShareLinkParser
import com.kuva.vpn.core.config.parser.SubscriptionParser
import com.kuva.vpn.core.engine.GeoUpdater
import com.kuva.vpn.core.engine.XrayCoreManager
import com.kuva.vpn.core.engine.SwiftCoreManager
import com.kuva.vpn.core.engine.UrnetCoreManager
import com.kuva.vpn.core.stats.TrafficStatsCollector
import com.kuva.vpn.core.update.GitHubUpdater
import com.kuva.vpn.core.discovery.ConfigDiscoveryEngine
import com.kuva.vpn.domain.usecase.FreeConfigUseCase
import com.kuva.vpn.domain.usecase.SubscriptionUseCase
import com.kuva.vpn.ui.notifications.VpnNotifier

/**
 * DESKTOP DI: manual object graph replacing Hilt. Same classes, same
 * constructor wiring as the Android @Module graph — built once, cached.
 */
object DesktopGraph {
    val graph: Graph by lazy { Graph() }

    class Graph {
        val db: KuvaDatabase = KuvaDatabase.create("kuva.db")
        val profileDao: ProfileDao = db.profileDao
        val subscriptionDao: SubscriptionDao = db.subscriptionDao
        val crypto: FieldCrypto = FieldCrypto(android.content.Context())
        val profileRepository: ProfileRepository = ProfileRepositoryImpl(profileDao, crypto)
        val connectionRepository: ConnectionRepository = ConnectionRepositoryImpl(android.content.Context(), profileRepository)
        val settingsRepository: SettingsRepository = SettingsRepository(android.content.Context())
        val shareLinkParser: ShareLinkParser = ShareLinkParser()
        val subscriptionParser: SubscriptionParser = SubscriptionParser(shareLinkParser)
        val xray: XrayCoreManager = XrayCoreManager()
        val swift: SwiftCoreManager = SwiftCoreManager()
        val urnet: UrnetCoreManager = UrnetCoreManager()
        val exitIpChecker: ExitIpChecker = ExitIpChecker()
        // PATCH 053: full-system TUN manager (wintun + tun2socks + routes)
        val desktopTunManager: com.kuva.vpn.core.tunnel.DesktopTunManager = com.kuva.vpn.core.tunnel.DesktopTunManager()
        val configTester: ConfigTester = ConfigTester(xray, android.content.Context())
        val notifier: VpnNotifier = VpnNotifier(android.content.Context())
        val statsCollector: TrafficStatsCollector = TrafficStatsCollector(android.content.Context(), settingsRepository, notifier, connectionRepository)
        val discovery: ConfigDiscoveryEngine = ConfigDiscoveryEngine(shareLinkParser)
        val geoUpdater: GeoUpdater = GeoUpdater()
        val gitHubUpdater: GitHubUpdater = GitHubUpdater()
        val vpnControl: VpnControl = VpnControl(connectionRepository)
        val freeConfigUseCase: FreeConfigUseCase = FreeConfigUseCase(profileRepository, discovery, configTester, subscriptionDao, settingsRepository)
        val subscriptionUseCase: SubscriptionUseCase = SubscriptionUseCase(subscriptionDao, profileRepository, subscriptionParser, crypto)

        fun injectApp(app: com.kuva.vpn.KuvaApplication) {
            app.settings = settingsRepository
            app.profileDao = profileDao
            app.updater = gitHubUpdater
        }

        /** Hilt replacement: reflectively build each ViewModel once. */
        @Suppress("UNCHECKED_CAST")
        fun <VM : androidx.lifecycle.ViewModel> createViewModel(k: kotlin.reflect.KClass<VM>): VM {
            val ctor = k.constructors.firstOrNull { it.parameters.all { p -> p.isOptional } }
                ?: k.constructors.first()
            val args = ctor.parameters.map { p ->
                when (p.type.classifier) {
                    ProfileRepository::class -> profileRepository
                    ConnectionRepository::class -> connectionRepository
                    SettingsRepository::class -> settingsRepository
                    ConfigTester::class -> configTester
                    ExitIpChecker::class -> exitIpChecker
                    com.kuva.vpn.core.engine.UrnetCoreManager::class -> urnet
                    com.kuva.vpn.core.engine.SwiftCoreManager::class -> swift
                    XrayCoreManager::class -> xray
                    com.kuva.vpn.core.engine.GeoUpdater::class -> geoUpdater
                    VpnControl::class -> vpnControl
                    FreeConfigUseCase::class -> freeConfigUseCase
                    SubscriptionUseCase::class -> subscriptionUseCase
                    ShareLinkParser::class -> shareLinkParser
                    com.kuva.vpn.core.config.builder.ShareLinkBuilder::class -> com.kuva.vpn.core.config.builder.ShareLinkBuilder()
                    else -> if (p.isOptional) null else android.content.Context()
                }
            }.toTypedArray()
            return ctor.call(*args) as VM
        }
    }
}
