package android.os
class Bundle(private val map: MutableMap<String, Any?> = mutableMapOf()) {
    operator fun get(key: String): Any? = map[key]
    operator fun set(key: String, v: Any?) { map[key] = v }
    fun putString(k: String, v: String?) { map[k] = v }
    fun getString(k: String): String? = map[k] as? String
    fun putInt(k: String, v: Int) { map[k] = v }
    fun getInt(k: String, def: Int = 0): Int = map[k] as? Int ?: def
}
