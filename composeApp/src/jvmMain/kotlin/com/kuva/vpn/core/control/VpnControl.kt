package com.kuva.vpn.core.control

import android.content.Context
import com.kuva.vpn.core.service.KuvaVpnService
import com.kuva.vpn.domain.model.ConnectionState
import com.kuva.vpn.domain.repository.ConnectionRepository
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP: no VPN consent dialog — Windows proxy routing needs no permission.
// Same toggle/state contract as the Android VpnControl.
@Singleton
class VpnControl @Inject constructor(
    private val connRepo: ConnectionRepository,
) {
    fun attach(activity: Any) {} // desktop: kept for call-site parity

    fun toggle(context: Context) {
        when (connRepo.state.value) {
            is ConnectionState.Connected,
            is ConnectionState.Connecting,
            is ConnectionState.SwiftConnecting -> requestStop(context)
            else -> requestStart(context)
        }
    }

    fun requestStart(context: Context) = KuvaVpnService.start(context)
    fun requestStop(context: Context) = KuvaVpnService.stop(context)
}
