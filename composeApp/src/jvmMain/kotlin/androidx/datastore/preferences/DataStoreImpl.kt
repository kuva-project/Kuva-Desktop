package androidx.datastore.preferences.core

import androidx.datastore.core.DataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class MutablePreferences : Preferences() {
    operator fun set(key: StringPreferencesKey, v: String) { props[key.name] = v }
    operator fun set(key: BooleanPreferencesKey, v: Boolean) { props[key.name] = v.toString() }
    operator fun set(key: IntPreferencesKey, v: Int) { props[key.name] = v.toString() }
    operator fun set(key: LongPreferencesKey, v: Long) { props[key.name] = v.toString() }
    operator fun set(key: StringSetPreferencesKey, v: Set<String>) { props[key.name] = v.joinToString("\u0001") }
    fun clear() = props.clear()
    fun remove(key: PreferencesKey) { (key as? StringPreferencesKey)?.let { props.remove(it.name) } }
}

/** Property-file DataStore: the edit{} API with persistence to XML properties. */
class PreferencesDataStore(private val file: File) : DataStore<Preferences> {
    private val mutex = Mutex()
    private val state = MutableStateFlow<Preferences>(load())
    private fun load(): Preferences = MutablePreferences().also { mp ->
        runCatching {
            if (file.exists()) {
                val p = java.util.Properties()
                file.inputStream().use { p.loadFromXML(it) }
                p.forEach { (k, v) -> mp.props[k.toString()] = v.toString() }
            }
        }
    }
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: (Preferences) -> Preferences): Preferences =
        mutex.withLock {
            val current = state.value
            val next = transform(MutablePreferences().also { it.props.putAll(current.props) })
            if (next.props != current.props) {
                state.value = next
                withContext(Dispatchers.IO) {
                    file.parentFile?.mkdirs()
                    val p = java.util.Properties()
                    next.props.forEach { (k, v) -> p.setProperty(k, v) }
                    file.outputStream().use { p.storeToXML(it, "kuva_settings") }
                }
            }
            state.value
        }
}
