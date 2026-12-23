package android.app

import android.content.Context

/** Desktop stub: the exit dialog paths call these as no-ops. */
open class Activity : Context() {
    fun moveTaskToBack(root: Boolean): Boolean = false
    fun finishAffinity() {}
    val isFinishing: Boolean get() = false
    val isDestroyed: Boolean get() = false
}
