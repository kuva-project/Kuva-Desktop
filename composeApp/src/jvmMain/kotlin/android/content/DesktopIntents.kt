package android.content
import java.awt.Desktop
import java.net.URI
/** ACTION_VIEW/SEND desktop equivalents: browser or clipboard. */
object DesktopIntents {
    fun launch(intent: Intent) {
        val text = intent.extras[Intent.EXTRA_TEXT] as? String
        when {
            intent.action == Intent.ACTION_VIEW && intent.data != null ->
                runCatching { Desktop.getDesktop().browse(URI(intent.data)) }
            intent.action == Intent.ACTION_SEND && !text.isNullOrBlank() ->
                runCatching {
                    val clip = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                    clip.setContents(java.awt.datatransfer.StringSelection(text), null)
                }
            else -> Unit
        }
    }
}
