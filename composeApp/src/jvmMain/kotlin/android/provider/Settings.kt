package android.provider
object Settings {
    const val ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS = "android.settings.IGNORE_BATTERY"
    const val ACTION_SETTINGS = "android.settings.SETTINGS"
    object Secure {
        fun getInt(cr: android.content.ContentResolver, key: String, def: Int): Int = def
    }
    object Global { fun getInt(cr: android.content.ContentResolver, key: String, def: Int): Int = def }
}
