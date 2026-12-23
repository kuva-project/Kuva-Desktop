package com.kuva.vpn.core.engine

import android.content.Context
import android.util.Log
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP stub of the Kuva Swift (aether MASQUE) engine: the Android build
// carries the per-ABI aether binary in jniLibs; on desktop the engines/
// folder will provide it later. Public surface kept for call-site parity —
// isAvailable returns false so the dashboard keeps the engine hidden.
@Singleton
class SwiftCoreManager @Inject constructor() {
    var onProgress: ((Int, String) -> Unit)? = null
    var onStage: ((String) -> Unit)? = null
    var onExited: (() -> Unit)? = null
    var onTunnelEnded: (() -> Unit)? = null
    var onPsiphonDied: (() -> Unit)? = null
    var onPsiphonExit: ((String) -> Unit)? = null
    var onGatePoisoned: (() -> Unit)? = null
    var tunnelValidated = false
    var warpReady = false
    var psiphonReady = false
    var tunnelRestored = false
    val isRunning: Boolean get() = false
    val tunnelAlive: Boolean get() = false
    var log: String = ""
    var serviceLog: String = ""

    fun isAvailable(context: Context): Boolean = false
    fun start(context: Context, bindPort: Int, vararg opts: Any): Boolean {
        Log.w(TAG, "swift engine not available on desktop")
        return false
    }
    fun stop() {}
    fun awaitSocksReady(timeoutMs: Long): Boolean = false
    fun tunnelProbeReason(socksPort: Int, timeoutMs: Int): String? = "swift engine unavailable"
    fun clearGatewayCache(context: Context) {}
    fun resetGateBurst() {}
    fun resetTunnelRestoredLatch() {}
    companion object { private const val TAG = "KuvaSwift" }
}
