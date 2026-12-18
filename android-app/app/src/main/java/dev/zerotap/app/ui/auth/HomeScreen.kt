package dev.zerotap.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zerotap.app.domain.model.AuthMethod
import dev.zerotap.app.domain.model.Session
import dev.zerotap.app.ui.theme.ZeroTapTheme
import org.koin.androidx.compose.koinViewModel

/** STATEFUL. */
@Composable
fun HomeRoute(
    modifier: Modifier = Modifier,
    viewModel: AuthViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeScreen(state = state, onIntent = viewModel::onIntent, modifier = modifier)
}

/** STATELESS. */
@Composable
fun HomeScreen(
    state: AuthState,
    onIntent: (AuthIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val session = state.session ?: return

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Autenticado ✔", style = MaterialTheme.typography.headlineMedium)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow("username", session.username)
                InfoRow("userId", session.userId)
                InfoRow("sessionToken", session.sessionToken)
                InfoRow("método", session.authMethod.name)
            }
        }

        LogPanel(logs = state.logs, onClear = { onIntent(AuthIntent.ClearLogsClicked) })

        OutlinedButton(
            onClick = { onIntent(AuthIntent.SimulateSessionLossClicked) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Simular pérdida de sesión local") }

        Button(
            onClick = { onIntent(AuthIntent.LogoutClicked) },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Cerrar sesión (Logout completo)") }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    ZeroTapTheme {
        HomeScreen(
            state = AuthState(
                isRestoring = false,
                session = Session("u-123", "demo", "sess_abcdef0123456789", AuthMethod.ZERO_TAP_RESTORED),
            ),
            onIntent = {},
        )
    }
}
