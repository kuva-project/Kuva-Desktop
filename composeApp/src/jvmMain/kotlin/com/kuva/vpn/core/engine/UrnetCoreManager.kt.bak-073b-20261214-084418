package com.kuva.vpn.core.engine

import android.content.Context
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP stub of the URnetwork engine: the go core ships per-ABI on
// Android; the windows core lands in engines/ later. Same surface.
@Singleton
class UrnetCoreManager @Inject constructor() {
    data class UrTunAddr(val v4: String, val v6: String, val p6: Int, val dns4: List<String>, val dns6: List<String>, val mtu: Int)
    data class UrCountry(val cc: String, val name: String, val loc: String, val n: Int)

    var onExited: (() -> Unit)? = null
    var onProvChanged: (() -> Unit)? = null
    var lastError: String? = null
    var coreStage: String? = null
    var upBytes: Long = 0
    var downBytes: Long = 0
    var provConnected: Int = 0
    var provTotal: Int = 0
    var provEvaluating: Int = 0

    fun isAvailable(context: Context): Boolean = false
    fun hasAccount(context: Context): Boolean = false
    fun createAccount(context: Context): Pair<String, String>? = null
    fun start(context: Context, socksPort: Int, locationJson: String? = null): Boolean = false
    fun stop() {}
    fun awaitTunAddr(timeoutMs: Long): UrTunAddr? = null
    fun handTun(context: Context, fd: Any): Boolean = false
    fun cachedCountries(context: Context): List<UrCountry>? = null
    fun listCountries(context: Context): List<UrCountry>? = null
    fun locationForCountry(context: Context, cc: String): String? = null
}
