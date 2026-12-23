package androidx.datastore.preferences.core

import androidx.datastore.core.DataStore

/** Same signature as Android DataStore<Preferences>.edit{}: mutate a snapshot. */
suspend fun DataStore<Preferences>.edit(
    transform: (MutablePreferences) -> Unit,
): Preferences = updateData { current ->
    val mp = MutablePreferences()
    mp.props.putAll(current.props)
    transform(mp)
    mp
}
