package androidx.lifecycle

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel

/**
 * Desktop shim of androidx.lifecycle.ViewModel. Compose Desktop's real
 * ViewModelStore.clear() calls the internal module-annotation method
 * named clear$lifecycle_viewmodel — declared here with a backticked
 * identifier so the store can clear our shim instances without
 * NoSuchMethodError at window dispose.
 */
open class ViewModel {
    val viewModelScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    protected open fun onCleared() { viewModelScope.cancel() }

    // exact internal androidx method name (backticks keep the $)
    fun `clear$lifecycle_viewmodel`() {
        onCleared()
        viewModelScope.cancel()
    }

    fun getTag(key: String): Any? = null
    fun closestTagOrNull(): Any? = null
}

/** Simple desktop ViewModel registry: one instance per class per app run. */
object DesktopViewModels {
    @PublishedApi internal val cache = mutableMapOf<kotlin.reflect.KClass<*>, ViewModel>()
    @PublishedApi internal val lock = Any()
    inline fun <reified VM : ViewModel> get(k: kotlin.reflect.KClass<VM>): VM = synchronized(lock) {
        @Suppress("UNCHECKED_CAST")
        cache.getOrPut(k) { com.kuva.vpn.di.DesktopGraph.graph.createViewModel(k) } as VM
    }
}
