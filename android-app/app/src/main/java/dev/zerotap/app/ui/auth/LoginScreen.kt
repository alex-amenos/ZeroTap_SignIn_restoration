package dev.zerotap.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zerotap.app.ui.theme.ZeroTapTheme
import org.koin.androidx.compose.koinViewModel

/** STATEFUL: conecta ViewModel ↔ UI. Aquí se dispara el intento automático de Zero-Tap. */
@Composable
fun LoginRoute(
    modifier: Modifier = Modifier,
    viewModel: AuthViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.onIntent(AuthIntent.AppStarted) }
    LoginScreen(state = state, onIntent = viewModel::onIntent, modifier = modifier)
}

/** STATELESS: solo pinta el estado y emite intents (fácil de previsualizar y testear). */
@Composable
fun LoginScreen(
    state: AuthState,
    onIntent: (AuthIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Zero-Tap Sign-In", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Al abrir la app se intenta restaurar la sesión automáticamente con la Restore Credentials API.",
            style = MaterialTheme.typography.bodyMedium,
        )

        if (state.isRestoring) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Intentando Zero-Tap…", style = MaterialTheme.typography.labelLarge)
        }
        state.restoreNote?.let {
            Text(it, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodyMedium)
        }

        OutlinedTextField(
            value = state.serverUrl,
            onValueChange = { onIntent(AuthIntent.ServerUrlChanged(it)) },
            label = { Text("URL del servidor local") },
            supportingText = { Text("Emulador: http://10.0.2.2:8080 · USB: adb reverse + http://localhost:8080") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.username,
            onValueChange = { onIntent(AuthIntent.UsernameChanged(it)) },
            label = { Text("Usuario") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = { onIntent(AuthIntent.PasswordChanged(it)) },
            label = { Text("Contraseña") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { onIntent(AuthIntent.SignInClicked) },
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (state.isSigningIn) "Entrando…" else "Sign In") }

        OutlinedButton(
            onClick = { onIntent(AuthIntent.RetryZeroTapClicked) },
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Reintentar Zero-Tap") }

        LogPanel(logs = state.logs, onClear = { onIntent(AuthIntent.ClearLogsClicked) })
    }
}

@Preview(showBackground = true)
@Composable
private fun LoginScreenPreview() {
    ZeroTapTheme {
        LoginScreen(state = AuthState(isRestoring = false, restoreNote = "Zero-Tap: no hay Restore Credential."), onIntent = {})
    }
}
