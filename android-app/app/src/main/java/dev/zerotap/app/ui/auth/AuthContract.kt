package dev.zerotap.app.ui.auth

import dev.zerotap.app.domain.model.DEFAULT_SERVER_URL
import dev.zerotap.app.domain.model.LogEntry
import dev.zerotap.app.domain.model.Session
import dev.zerotap.app.ui.mvi.UiEffect
import dev.zerotap.app.ui.mvi.UiIntent
import dev.zerotap.app.ui.mvi.UiState

/** Estado inmutable de toda la feature de autenticación (Login + Home). */
data class AuthState(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val username: String = "demo",
    val password: String = "demo123",
    /** null = no autenticado → se muestra Login; != null → Home. */
    val session: Session? = null,
    /** true mientras corre el intento automático (o manual) de Zero-Tap. */
    val isRestoring: Boolean = true,
    val isSigningIn: Boolean = false,
    /** Resultado del último intento de Zero-Tap (para mostrarlo bajo el botón). */
    val restoreNote: String? = null,
    val logs: List<LogEntry> = emptyList(),
) : UiState {
    val isBusy: Boolean get() = isRestoring || isSigningIn
}

/** Acciones del usuario (y disparadores del ciclo de vida). */
sealed interface AuthIntent : UiIntent {
    /** Lo envía LoginRoute/AppRoot al componerse: intenta Zero-Tap si no hay sesión local. */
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

/** Eventos de una sola vez. */
sealed interface AuthEffect : UiEffect {
    data class ShowMessage(val message: String) : AuthEffect
}
