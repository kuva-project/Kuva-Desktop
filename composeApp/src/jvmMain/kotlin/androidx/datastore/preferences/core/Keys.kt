package androidx.datastore.preferences.core

open class Preferences {
    internal val props: MutableMap<String, String> = mutableMapOf()
    operator fun get(key: StringPreferencesKey): String? = props[key.name]
    operator fun get(key: BooleanPreferencesKey): Boolean? = props[key.name]?.toBooleanStrictOrNull()
    operator fun get(key: IntPreferencesKey): Int? = props[key.name]?.toIntOrNull()
    operator fun get(key: LongPreferencesKey): Long? = props[key.name]?.toLongOrNull()
    operator fun get(key: StringSetPreferencesKey): Set<String>? =
        props[key.name]?.split("\u0001")?.toSet()
}

typealias PreferencesKey = Any

class StringPreferencesKey(val name: String)
class BooleanPreferencesKey(val name: String)
class IntPreferencesKey(val name: String)
class LongPreferencesKey(val name: String)
class StringSetPreferencesKey(val name: String)

fun stringPreferencesKey(name: String) = StringPreferencesKey(name)
fun booleanPreferencesKey(name: String) = BooleanPreferencesKey(name)
fun intPreferencesKey(name: String) = IntPreferencesKey(name)
fun longPreferencesKey(name: String) = LongPreferencesKey(name)
fun stringSetPreferencesKey(name: String) = StringSetPreferencesKey(name)
