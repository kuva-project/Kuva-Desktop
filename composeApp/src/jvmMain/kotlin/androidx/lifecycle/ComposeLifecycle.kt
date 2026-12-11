package androidx.lifecycle.compose
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.StateFlow
@Composable
fun <T> StateFlow<T>.collectAsStateWithLifecycle() = collectAsState()
@Composable
fun <T> kotlinx.coroutines.flow.Flow<T>.collectAsStateWithLifecycle(initial: T): androidx.compose.runtime.State<T> =
    collectAsState(initial)
