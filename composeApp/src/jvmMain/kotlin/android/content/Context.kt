// Desktop JVM shim layer — minimal Android API stand-ins so the Android
// codebase compiles on the JVM target UNCHANGED. Each shim implements ONLY
// the surface the KUVAVpn Android code actually uses (audited 2026-12-11).
package android.content

import java.io.File
import java.io.InputStream
import android.content.res.AssetManager

/**
 * Android Context shim: filesDir/cacheDir/assets + getString for the
 * generated KuvaStrings table. Desktop singleton lives in
 * com.kuva.vpn.DesktopContextApp.
 */
open class Context {
    fun startActivity(intent: Intent) = DesktopIntents.launch(intent)
    fun startService(intent: Intent) {}
    fun startForegroundService(intent: Intent) {}
    fun unregisterReceiver(r: Any?) {}
    fun registerReceiver(r: Any?, f: Any?) {}
    val mainLooper: Any = Any()
    val filesDir: File get() = DesktopCtx.root
    val cacheDir: File get() = DesktopCtx.cache
    val packageName: String get() = "com.kuva.vpn"
    val applicationContext: Context get() = this
    val applicationInfo: ApplicationInfo get() = ApplicationInfo()
    val contentResolver: ContentResolver = ContentResolver()
    val resources: android.content.res.Resources = android.content.res.Resources()

    val assets: AssetManager = android.content.res.AssetManager()

    fun getString(resId: Int): String = getString(resId, emptyArray<Any?>())

    fun getString(resId: Int, vararg args: Any?): String = com.kuva.vpn.KuvaStrings.get(resId, args)

    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        SharedPreferences(name)

    fun getSystemService(name: String): Any = when (name) {
        POWER_SERVICE -> android.os.PowerManager()
        else -> DesktopCtx.services(name) ?: Any()
    }
    val packageManager: android.content.pm.PackageManager get() = android.content.pm.PackageManager()

    fun openFileInput(name: String): InputStream = File(filesDir, name).inputStream()

    companion object {
        const val CLIPBOARD_SERVICE = "clipboard"
        const val CONNECTIVITY_SERVICE = "connectivity"
        const val NOTIFICATION_SERVICE = "notification"
        const val POWER_SERVICE = "power"
        const val MODE_PRIVATE = 0
    }
}

/** Minimal ApplicationInfo: nativeLibraryDir semantics remap to app lib dir. */
class ApplicationInfo {
    val nativeLibraryDir: String?
        get() = DesktopCtx.libDir.absolutePath
}

/** Bundle-free ContentResolver stub (GeoUpdater file-pick path). */
class ContentResolver {
    fun openInputStream(uri: android.net.Uri): InputStream? =
        runCatching { File(uri.path ?: return null).inputStream() }.getOrNull()
}

/** SharedPreferences backed by a java.util.Properties file. */
class SharedPreferences(private val name: String) {
    private val file = File(DesktopCtx.root, "prefs_$name.xml")
    private val props = java.util.Properties()

    init {
        runCatching {
            if (file.exists()) file.inputStream().use { props.loadFromXML(it) }
        }
    }

    fun getString(key: String, def: String?): String? =
        props.getProperty(key) ?: def

    fun edit(): Editor = Editor()

    inner class Editor {
        private val pending = mutableMapOf<String, String>()
        fun putString(k: String, v: String?): Editor {
            if (v == null) pending.remove(k) else pending[k] = v
            return this
        }

        fun apply() = commit()

        fun commit(): Boolean = runCatching {
            pending.forEach { (k, v) ->
                if (v == "__REMOVE__") props.remove(k) else props.setProperty(k, v)
            }
            file.parentFile.mkdirs()
            file.outputStream().use { props.storeToXML(it, name) }
            true
        }.getOrDefault(false)
    }
}

/** Central desktop context wiring (created once by Main). */
object DesktopCtx {
    lateinit var root: File
        private set
    lateinit var cache: File
        private set
    lateinit var libDir: File
        private set

    fun init(rootDir: File, cacheDir: File, libDir: File) {
        this.root = rootDir.apply { mkdirs() }
        this.cache = cacheDir.apply { mkdirs() }
        this.libDir = libDir
    }

    fun services(name: String): Any? = when (name) {
        Context.CLIPBOARD_SERVICE -> DesktopClipboard
        else -> null
    }
}

/** java.awt clipboard behind the android.content.ClipboardManager shape —
 *  IS-A ClipboardManager so `getSystemService(CLIPBOARD_SERVICE) as
 *  ClipboardManager` (Clipboards.kt) never ClassCastExceptions. */
object DesktopClipboard : ClipboardManager()
