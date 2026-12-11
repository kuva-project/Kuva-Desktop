package androidx.datastore.preferences

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesDataStore
import android.content.Context
import java.io.File

private val datastores = mutableMapOf<String, PreferencesDataStore>()

fun preferencesDataStore(name: String): kotlin.properties.ReadOnlyProperty<Context, PreferencesDataStore> =
    object : kotlin.properties.ReadOnlyProperty<Context, PreferencesDataStore> {
        private var cached: PreferencesDataStore? = null
        override fun getValue(thisRef: Context, property: kotlin.reflect.KProperty<*>): PreferencesDataStore =
            cached ?: synchronized(datastores) {
                cached ?: PreferencesDataStore(File(thisRef.filesDir, "$name.preferences"))
                    .also { cached = it; datastores[name] = it }
            }
    }

/** Same shape as the Android preferencesDataStore edit{} extension. */
suspend fun PreferencesDataStore.edit(
    transform: (MutablePreferences) -> Unit,
): Preferences = updateData { current ->
    val mp = MutablePreferences()
    mp.props.putAll(current.props)
    transform(mp)
    mp
}
