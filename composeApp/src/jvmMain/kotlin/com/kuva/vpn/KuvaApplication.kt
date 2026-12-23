package com.kuva.vpn

import android.content.Context
import com.kuva.vpn.data.db.ProfileDao
import com.kuva.vpn.data.settings.SettingsRepository
import com.kuva.vpn.core.update.GitHubUpdater
import com.kuva.vpn.di.DesktopGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

// DESKTOP: Application.on86Create surface kept - latestVersion drives the
// dashboard update banner exactly like Android (patch 283).
class KuvaApplication private constructor() : android.content.Context() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var profileDao: ProfileDao
    @Inject lateinit var updater: GitHubUpdater

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val latestVersion = MutableStateFlow<String?>(null)

    fun onCreate(context: Context) {
        com.kuva.vpn.KuvaStrings.langFa = java.util.Locale.getDefault().language == "fa"
        appScope.launch {
            runCatching {
                val r = updater.check(BuildConfig.VERSION_NAME)
                if (r.updateAvailable) latestVersion.value = r.latestVersion
            }
        }
        appScope.launch { runCatching { profileDao.resetAllTestResults() } }
        appScope.launch {
            runCatching {
                java.io.File(context.filesDir, "swift/swift.log").delete()
                java.io.File(context.cacheDir, "logs/xray.log").delete()
            }
        }
        appScope.launch {
            val s = settings.settings.first()
            // brand theme restore (patch 342)
            com.kuva.vpn.ui.theme.KuvaBrand.id = s.brandTheme
            // DESKTOP: restore the SAVED language - the old code always
            // re-seeded langFa from the system locale, so the language the
            // user picked in Settings was forgotten on every restart.
            com.kuva.vpn.KuvaStrings.langFa = when (s.language) {
                "fa" -> true
                "en" -> false
                else -> java.util.Locale.getDefault().language == "fa"
            }
        }
    }

    companion object {
        @Volatile lateinit var instance: KuvaApplication
            private set
        @Volatile lateinit var appContext: android.content.Context
        fun init(context: Context): KuvaApplication {
            synchronized(this) {
                if (!::instance.isInitialized) {
                    instance = KuvaApplication()
                    DesktopGraph.graph.injectApp(instance)
                }
                // DESKTOP: appContext must BE the KuvaApplication instance -
                // Android code casts appContext -> KuvaApplication for the
                // update banner; a plain Context crashes that cast.
                appContext = instance
            }
            instance.onCreate(instance)
            return instance
        }
        fun applyTheme(mode: String) { /* desktop is dark-only like Android patch 261 */ }
    }
}
