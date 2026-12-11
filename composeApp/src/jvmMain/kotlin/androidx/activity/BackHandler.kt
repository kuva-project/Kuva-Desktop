package androidx.activity.compose
import androidx.compose.runtime.Composable
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    // Desktop: window close handles back; no-op here (Esc handled by NavHost shell)
}
@Composable
fun rememberLauncherForActivityResult(vararg any: Any?): Any? = null

/** Desktop stand-in for the zxing camera launcher (paste-based import). */
@Composable
fun rememberLauncherForActivityResultStub(onResult: (String) -> Unit): Any = object {
    fun launch(unit: Any?) {}
}
