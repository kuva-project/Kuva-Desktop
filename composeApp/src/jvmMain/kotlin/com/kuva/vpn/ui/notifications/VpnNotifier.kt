package com.kuva.vpn.ui.notifications

import android.content.Context
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP: system notifications become tray/console lines - same call sites
// as the Android service (connect/connected/disconnected/error/speed).
@Singleton
class VpnNotifier @Inject constructor(private val context: Context) {
    fun notifyConnecting(name: String?) = log("Connecting: ${name ?: "?"}")
    fun notifyConnectingSwift() = log("Connecting (Kuva Swift)...")
    fun notifyConnectingUrnet() = log("Connecting (URnetwork)...")
    fun notifyConnectingUrnetProgress(progress: Int, stageText: String) = log("UR $progress% $stageText")
    fun notifyConnectedUrnet(showSpeed: Boolean = false) = log("Connected (URnetwork)")
    fun notifyConnected(name: String?, subtitle: String? = null, showSpeed: Boolean = false) = log("Connected: ${name ?: "?"}")
    fun updateSpeed(up: String, down: String, enabled: Boolean) {}
    fun notifyDisconnected() = log("Disconnected")
    fun notifyError(message: String) = log("Error: $message")
    fun cancel() {}
    fun buildForegroundNotification(title: String = context.getString(com.kuva.vpn.R.string.notif_connecting)): Any? = null
    private fun log(m: String) = println("[Kuva] $m")
}
