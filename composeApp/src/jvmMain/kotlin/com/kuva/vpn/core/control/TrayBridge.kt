package com.kuva.vpn.core.control

import com.kuva.vpn.domain.repository.ConnectionRepository

// PATCH 429: the tray's single source of truth. Hilt EntryPointAccessors is
// NOT on the desktop classpath, so DashboardViewModel (which injects BOTH
// objects) registers everything here once, in its init block. One writer,
// one reader, no parallel logic.
object TrayBridge {
    @Volatile var control: VpnControl? = null
    @Volatile var repo: ConnectionRepository? = null

    /** Everything the tray needs beyond state: engine/transport switching,
     *  ping-all, the quick-config cache and select-and-connect. */
    interface Actions {
        fun engineMode(): String
        fun swiftTransport(): String
        fun setEngine(mode: String)
        fun setTransport(transport: String)
        fun pingAll()
        fun selectedId(): Long
        fun selectedName(): String
        fun quickConfigs(): List<Triple<Long, String, String?>>
        fun selectAndConnect(id: Long)
    }

    @Volatile var actions: Actions? = null
}
