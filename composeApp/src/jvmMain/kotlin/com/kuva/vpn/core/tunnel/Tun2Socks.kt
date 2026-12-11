package com.kuva.vpn.core.tunnel

// DESKTOP: no TUN interface — the xray subprocess serves SOCKS/HTTP on
// loopback and the OS proxy points at it. Traffic counters come from the
// core JSON status events instead of the hev tunnel.
object Tun2Socks {
    fun isNativeAvailable(): Boolean = false
    fun start(fd: Any?, socksPort: Int, mtu: Int, protectFd: Any? = null): Boolean = false
    fun stop() {}
    fun isRunning(): Boolean = false
    fun stats(): Pair<Long, Long>? = null
}
