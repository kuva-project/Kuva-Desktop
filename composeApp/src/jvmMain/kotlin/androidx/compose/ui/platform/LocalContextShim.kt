package androidx.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** Desktop: every LocalContext.current resolves to the app Context singleton. */
val LocalContext = compositionLocalOf<android.content.Context> { android.content.Context() }

@Composable
fun currentContext(): android.content.Context = LocalContext.current
