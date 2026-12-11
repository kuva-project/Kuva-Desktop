package androidx.hilt.navigation.compose

import androidx.compose.runtime.Composable
import androidx.lifecycle.DesktopViewModels
import androidx.lifecycle.ViewModel

/** Desktop: resolves ViewModels from the manual DI graph. */
@Composable
inline fun <reified VM : ViewModel> hiltViewModel(): VM = DesktopViewModels.get(VM::class)
