package dev.zerotap.app.ui.auth

import androidx.lifecycle.viewModelScope
import dev.zerotap.app.domain.model.AuthError
import dev.zerotap.app.domain.repository.LogRepository
import dev.zerotap.app.domain.repository.SessionRepository
import dev.zerotap.app.domain.repository.i
import dev.zerotap.app.domain.usecase.LogoutUseCase
import dev.zerotap.app.domain.usecase.SignInUseCase
import dev.zerotap.app.domain.usecase.SimulateSessionLossUseCase
import dev.zerotap.app.domain.usecase.ZeroTapSignInUseCase
import dev.zerotap.app.ui.mvi.MviViewModel
import kotlinx.coroutines.launch

class AuthViewModel(
    private val signIn: SignInUseCase,
    private val zeroTapSignIn: ZeroTapSignInUseCase,
    private val logout: LogoutUseCase,
    private val simulateSessionLoss: SimulateSessionLossUseCase,
    private val sessions: SessionRepository,
    private val logs: LogRepository,
) : MviViewModel<AuthState, AuthIntent, AuthEffect>(AuthState()) {

    private var started = false

    init {
        // Los logs viven en un repositorio; aquí solo se reflejan en el estado.
        viewModelScope.launch { logs.entries.collect { list -> reduce { copy(logs = list) } } }
    }

    override fun handleIntent(intent: AuthIntent) {
        when (intent) {
            AuthIntent.AppStarted -> onAppStarted()
            is AuthIntent.ServerUrlChanged -> onServerUrlChanged(intent.value)
            is AuthIntent.UsernameChanged -> reduce { copy(username = intent.value) }
            is AuthIntent.PasswordChanged -> reduce { copy(password = intent.value) }
            AuthIntent.SignInClicked -> onSignIn()
            AuthIntent.RetryZeroTapClicked -> onRetryZeroTap()
            AuthIntent.SimulateSessionLossClicked -> onSimulateLoss()
            AuthIntent.LogoutClicked -> onLogout()
            AuthIntent.ClearLogsClicked -> logs.clear()
        }
    }

    // ------------------------------------------------------------------ arranque
    private fun onAppStarted() {
        if (started) return // evita repetir tras recomposición / cambio de configuración
        started = true
        viewModelScope.launch {
            val url = sessions.serverUrl() // suspend: fuera del lambda de reduce
            reduce { copy(serverUrl = url) }
            val local = sessions.currentSession()
            if (local != null) {
                logs.i(TAG, "Sesión local encontrada (${local.authMethod}) → no hace falta Zero-Tap")
                reduce { copy(session = local, isRestoring = false) }
            } else {
                logs.i(TAG, "Sin sesión local → intentando Zero-Tap Sign-In automático")
                runZeroTap()
            }
        }
    }

    private fun onRetryZeroTap() {
        if (state.value.isBusy) return
        viewModelScope.launch { runZeroTap() }
    }

    private suspend fun runZeroTap() {
        reduce { copy(isRestoring = true, restoreNote = null) }
        zeroTapSignIn()
            .onSuccess { session ->
                reduce { copy(session = session, isRestoring = false, restoreNote = null) }
                emitEffect(AuthEffect.ShowMessage("Sesión restaurada con Zero-Tap, sin tocar nada"))
            }
            .onFailure { error ->
                reduce { copy(isRestoring = false, restoreNote = error.toNote()) }
            }
    }

    // ------------------------------------------------------------------ login manual
    private fun onSignIn() {
        val s = state.value
        if (s.isBusy) return
        if (s.username.isBlank() || s.password.isBlank()) {
            emitEffect(AuthEffect.ShowMessage("Introduce usuario y contraseña"))
            return
        }
        viewModelScope.launch {
            reduce { copy(isSigningIn = true) }
            signIn(s.username.trim(), s.password)
                .onSuccess { outcome ->
                    reduce { copy(session = outcome.session, isSigningIn = false, restoreNote = null) }
                    val msg = if (outcome.restoreCredentialError == null) {
                        "Login correcto · Restore Credential guardada"
                    } else {
                        "Login correcto, pero la Restore Credential falló (ver logs)"
                    }
                    emitEffect(AuthEffect.ShowMessage(msg))
                }
                .onFailure { error ->
                    reduce { copy(isSigningIn = false) }
                    emitEffect(AuthEffect.ShowMessage(error.message ?: "Error de login"))
                }
        }
    }

    // ------------------------------------------------------------------ home
    private fun onSimulateLoss() {
        viewModelScope.launch {
            simulateSessionLoss()
            reduce { copy(session = null, isRestoring = false, restoreNote = "Sesión local borrada. Pulsa «Reintentar Zero-Tap» o reinicia la app.") }
        }
    }

    private fun onLogout() {
        viewModelScope.launch {
            logout().onFailure { emitEffect(AuthEffect.ShowMessage("Logout local OK; no se pudo borrar la Restore Credential: ${it.message}")) }
            reduce { copy(session = null, isRestoring = false, restoreNote = null) }
        }
    }

    // ------------------------------------------------------------------ ajustes
    private fun onServerUrlChanged(value: String) {
        reduce { copy(serverUrl = value) }
        viewModelScope.launch { sessions.setServerUrl(value) }
    }

    private fun Throwable.toNote(): String = when (this) {
        is AuthError.NoRestoreCredential -> "Zero-Tap: no hay Restore Credential en este dispositivo. Inicia sesión manualmente."
        is AuthError.CredentialUnavailable -> "Zero-Tap no disponible (Play services). Inicia sesión manualmente."
        is AuthError.Network -> "Zero-Tap: no se pudo contactar con el servidor. Revisa la URL."
        is AuthError.Server -> "Zero-Tap: el servidor lo rechazó ($code). Inicia sesión manualmente."
        else -> "Zero-Tap falló: ${message ?: this::class.java.simpleName}"
    }

    private companion object {
        const val TAG = "AuthVM"
    }
}
