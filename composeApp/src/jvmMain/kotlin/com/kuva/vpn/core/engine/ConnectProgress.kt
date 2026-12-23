package com.kuva.vpn.core.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PATCH 079: connecting progress (0-100) for the dashboard's determinate
 * bar. The desktop service reports each connect stage here; null means
 * "no stage info" and the UI falls back to an indeterminate bar.
 * Swift is untouched - it has its own scan-percent bar.
 */
object ConnectProgress {
    private val _pct = MutableStateFlow<Int?>(null)
    val pct: StateFlow<Int?> = _pct.asStateFlow()

    fun set(v: Int) { _pct.value = v.coerceIn(0, 100) }
    fun clear() { _pct.value = null }
}
