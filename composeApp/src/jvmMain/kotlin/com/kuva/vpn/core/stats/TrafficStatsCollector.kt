package com.kuva.vpn.core.stats

import android.content.Context
import com.kuva.vpn.data.settings.SettingsRepository
import com.kuva.vpn.domain.repository.ConnectionRepository
import com.kuva.vpn.ui.notifications.VpnNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP: no hev tunnel counters — live up/down comes from the xray stats
// API via the core controller when enabled; elapsed/ping tiles behave the
// same as Android.
@Singleton
class TrafficStatsCollector @Inject constructor(
    private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val notifier: VpnNotifier,
    private val connRepo: ConnectionRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun start() {
        job?.cancel()
        if (!settingsRepo.current.statsEnabled) return
        job = scope.launch {
            var lastDown = 0L; var lastUp = 0L
            while (isActive) {
                delay(1000)
                val s = connRepo.stats.value
                val down = s.totalDownBytes; val up = s.totalUpBytes
                connRepo.updateStats { it.copy(downSpeedBps = (down - lastDown), upSpeedBps = (up - lastUp)) }
                lastDown = down; lastUp = up
            }
        }
    }

    fun stopStreaming() {}
    fun stop(resetLiveStats: Boolean = true) { job?.cancel(); job = null }
    fun stopPreservingSessionStats() { job?.cancel(); job = null }
}
