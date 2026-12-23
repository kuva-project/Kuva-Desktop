package android.os
object SystemClock {
    /** Monotonic milliseconds (matches elapsedRealtime semantics). */
    fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
}
object Build {
    val MANUFACTURER = System.getProperty("os.vendor") ?: "PC"
    val MODEL = System.getProperty("os.name") ?: "Windows"
    val VERSION = Version()
    class Version { val RELEASE = System.getProperty("os.version") ?: ""; val SDK_INT = 34 }
    val SUPPORTED_ABIS = arrayOf(System.getProperty("os.arch") ?: "x86_64")
}
class PowerManager {
    fun isIgnoringBatteryOptimizations(packageName: String): Boolean = true
}
class IntentFilter
