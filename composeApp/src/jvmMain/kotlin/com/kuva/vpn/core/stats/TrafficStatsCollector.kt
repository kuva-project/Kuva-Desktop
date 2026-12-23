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

// DESKTOP: no hev tunnel counters - live up/down comes from the xray stats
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
            var lastTunRx = -1L; var lastTunTx = -1L
            var proc: Process? = null
            var tail: java.io.BufferedReader? = null
            fun killSampler() { runCatching { proc?.destroyForcibly() }; proc = null; tail = null }
            fun startSampler() {
                killSampler()
                if (!settingsRepo.current.desktopTun) return
                // PATCH 073z8: urnet mode - the KuvaTun adapter sampler is
                // unreliable here; speed comes from the totals the 073x3
                // feeder fills from the core's own 1 Hz stats instead.
                if (settingsRepo.current.engineMode == "urnet") return
                runCatching {
                    proc = ProcessBuilder("powershell", "-NoProfile", "-Command", SAMPLER_CMD)
                        .redirectErrorStream(true).start()
                    tail = proc!!.inputStream.bufferedReader()
                }.onFailure { killSampler() }
            }
            startSampler()
            while (isActive) {
                // PATCH 059-b: blocking read on the persistent sampler (one
                // line every ~900ms); no sampler = SOCKS mode, 1s proxy tick.
                val line = if (tail != null) runCatching { tail!!.readLine() }.getOrNull() else null
                if (tail != null && line == null) { startSampler(); continue }
                if (tail == null) delay(1000)
                val s = connRepo.stats.value
                var tun: LongArray? = null
                if (line != null && line.contains(',')) {
                    val parts = line.split(',').map { it.trim().toLongOrNull() }
                    if (parts.size == 2 && parts[0] != null && parts[1] != null)
                        tun = longArrayOf(parts[0]!!, parts[1]!!)
                }
                if (tun != null && lastTunRx >= 0) {
                    val tunDown = (tun[0] - lastTunRx).coerceAtLeast(0)
                    val tunUp = (tun[1] - lastTunTx).coerceAtLeast(0)
                    // TUN mode: speed/totals ONLY from adapter deltas
                    // (mixing proxy deltas double-counted in 059).
                    connRepo.updateStats {
                        it.copy(
                            downSpeedBps = tunDown,
                            upSpeedBps = tunUp,
                            totalDownBytes = it.totalDownBytes + tunDown,
                            totalUpBytes = it.totalUpBytes + tunUp,
                        )
                    }
                    lastDown = s.totalDownBytes; lastUp = s.totalUpBytes
                } else if (tun != null) {
                    // first sample = baseline, no speed this tick
                    lastTunRx = tun[0]; lastTunTx = tun[1]
                    lastDown = s.totalDownBytes; lastUp = s.totalUpBytes
} else if (!settingsRepo.current.desktopTun || settingsRepo.current.engineMode == "urnet") {
                    // SOCKS mode: proven counter-proxy delta path
                    connRepo.updateStats { it.copy(downSpeedBps = (s.totalDownBytes - lastDown), upSpeedBps = (s.totalUpBytes - lastUp)) }
                    lastDown = s.totalDownBytes; lastUp = s.totalUpBytes
                }
                if (tun != null) { lastTunRx = tun[0]; lastTunTx = tun[1] }
            }
            killSampler()
        }
    }

    // PATCH 059-b: persistent sampler - ONE PowerShell process prints
    // "rx,tx" (or "-") every 900ms for the UP KuvaTun* adapter. A per-tick
    // spawn took 1-2s and failed after the first tick (cards zeroed).
    private val SAMPLER_CMD =
        "while(\$true) { " +
        "\$s = Get-NetAdapter -Name 'KuvaTun*' -ErrorAction SilentlyContinue | " +
        "Where-Object Status -eq 'Up' | Get-NetAdapterStatistics; " +
        "if (\$s) { Write-Output (\"{0},{1}\" -f \$s.ReceivedBytes, \$s.SentBytes) } " +
        "else { Write-Output '-' }; " +
        "Start-Sleep -Milliseconds 900 }"
    fun stopStreaming() {}
    fun stop(resetLiveStats: Boolean = true) { job?.cancel(); job = null }
    fun stopPreservingSessionStats() { job?.cancel(); job = null }
}
