package dev.zerotap.app.ui.auth

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel

/**
 * Raíz de la UI. No usa Navigation: la pantalla visible se deriva de `state.session`
 * (null → Login, != null → Home). Los Effects (Snackbars) se consumen UNA sola vez aquí.
 *
 * LoginRoute y HomeRoute piden `koinViewModel()`: ambos obtienen la MISMA instancia
 * porque comparten el ViewModelStoreOwner (la Activity).
 */
@Composable
fun AppRoot(viewModel: AuthViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is AuthEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        if (state.session == null) {
            LoginRoute(modifier = Modifier.padding(padding), viewModel = viewModel)
        } else {
            HomeRoute(modifier = Modifier.padding(padding), viewModel = viewModel)
        }
    }
}
