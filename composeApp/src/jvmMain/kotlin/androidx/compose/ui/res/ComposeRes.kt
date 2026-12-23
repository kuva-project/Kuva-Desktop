package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter

/** Desktop painterResource: drawable id -> bundled PNG via the id map. */
@Composable
fun painterResource(id: Int): Painter = com.kuva.vpn.KuvaDrawables.painter(id)

@Composable
fun stringResource(id: Int): String = com.kuva.vpn.KuvaStrings.get(id, emptyArray())

@Composable
fun stringResource(id: Int, vararg args: Any?): String = com.kuva.vpn.KuvaStrings.get(id, args)
