package androidx.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

class Configuration {
    val language: String get() = if (com.kuva.vpn.KuvaStrings.langFa) "fa" else "en"
    /** Android-style locale list: locales[0].language */
    val locales: List<java.util.Locale>
        get() = listOf(java.util.Locale(language))
}

val LocalConfiguration = compositionLocalOf<Configuration> { Configuration() }
