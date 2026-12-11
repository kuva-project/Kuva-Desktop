package android.content
import android.content.Context
class ClipData {
    class Item(val text: CharSequence?)
    val items = mutableListOf<Item>()
    fun getItemAt(i: Int): Item = items[i]
}
open class ClipboardManager {
    val primaryClip: ClipData? get() = runCatching {
        val clip = java.awt.Toolkit.getDefaultToolkit().systemClipboard
        (clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String)?.let {
            ClipData().apply { items.add(ClipData.Item(it)) }
        }
    }.getOrNull()
}
class Intent(var action: String, var data: String? = null) {
    var type: String? = null
    var component: ComponentName? = null
    var extras = mutableMapOf<String, Any?>()
    fun addFlags(flag: Int): Intent = this
    fun putExtra(k: String, v: Any?): Intent { extras[k] = v; return this }
    fun setClassName(pkg: String, cls: String): Intent = this
    fun getExtras(): android.os.Bundle = android.os.Bundle(extras)
    fun getFlags(): Int = 0
    fun getStringExtra(k: String): String? = extras[k] as? String
    fun getIntExtra(k: String, def: Int): Int = extras[k] as? Int ?: def
    fun setPackage(pkg: String): Intent = this
    constructor() : this("")
    constructor(context: Context, cls: Class<*>) : this("") { component = ComponentName(context.packageName, cls.name) }
    constructor(action: String, uri: android.net.Uri) : this(action, uri.toString())
        companion object {
        const val ACTION_SEND = "android.intent.action.SEND"
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_CHOOSER = "android.intent.action.CHOOSER"
        const val ACTION_CREATE_DOCUMENT = "android.intent.action.CREATE_DOCUMENT"
        const val ACTION_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 0x00000001
        fun createChooser(target: Intent, title: CharSequence?): Intent =
            Intent(ACTION_CHOOSER).putExtra(EXTRA_TEXT, target.extras[EXTRA_TEXT])
    }
}
class ComponentName(val pkg: String, val cls: String)
