package dev.zerotap.app.ui.auth

import dev.zerotap.app.domain.model.DEFAULT_SERVER_URL
import dev.zerotap.app.domain.model.LogEntry
import dev.zerotap.app.domain.model.Session
import dev.zerotap.app.ui.mvi.UiEffect
import dev.zerotap.app.ui.mvi.UiIntent
import dev.zerotap.app.ui.mvi.UiState

/** Immutable state of the whole authentication feature (Login + Home). */
data class AuthState(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val username: String = "demo",
    val password: String = "demo123",
    /** null = not authenticated → Login is shown; != null → Home. */
    val session: Session? = null,
    /** true while the automatic (or manual) Zero-Tap attempt is running. */
    val isRestoring: Boolean = true,
    val isSigningIn: Boolean = false,
    /** Result of the last Zero-Tap attempt (shown under the button). */
    val restoreNote: String? = null,
    val logs: List<LogEntry> = emptyList(),
) : UiState {
    val isBusy: Boolean get() = isRestoring || isSigningIn
}

/** User actions (and lifecycle triggers). */
sealed interface AuthIntent : UiIntent {
    /** Sent by LoginRoute/AppRoot on composition: attempts Zero-Tap if there is no local session. */
    data object AppStarted : AuthIntent
    data class ServerUrlChanged(val value: String) : AuthIntent
    data class UsernameChanged(val value: String) : AuthIntent
    data class PasswordChanged(val value: String) : AuthIntent
    data object SignInClicked : AuthIntent
    data object RetryZeroTapClicked : AuthIntent
    data object SimulateSessionLossClicked : AuthIntent
    data object LogoutClicked : AuthIntent
    data object ClearLogsClicked : AuthIntent
}

/** One-shot events. */
sealed interface AuthEffect : UiEffect {
    data class ShowMessage(val message: String) : AuthEffect
}
