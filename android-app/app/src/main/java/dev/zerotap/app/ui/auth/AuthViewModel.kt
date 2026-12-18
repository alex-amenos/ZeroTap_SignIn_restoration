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
        // Logs live in a repository; here they are only mirrored into the state.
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

    // ------------------------------------------------------------------ startup
    private fun onAppStarted() {
        if (started) return // avoids repeating after recomposition / configuration change
        started = true
        viewModelScope.launch {
            val url = sessions.serverUrl() // suspend: outside the reduce lambda
            reduce { copy(serverUrl = url) }
            val local = sessions.currentSession()
            if (local != null) {
                logs.i(TAG, "Local session found (${local.authMethod}) → Zero-Tap not needed")
                reduce { copy(session = local, isRestoring = false) }
            } else {
                logs.i(TAG, "No local session → attempting automatic Zero-Tap Sign-In")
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
                emitEffect(AuthEffect.ShowMessage("Session restored with Zero-Tap, no taps needed"))
            }
            .onFailure { error ->
                reduce { copy(isRestoring = false, restoreNote = error.toNote()) }
            }
    }

    // ------------------------------------------------------------------ manual login
    private fun onSignIn() {
        val s = state.value
        if (s.isBusy) return
        if (s.username.isBlank() || s.password.isBlank()) {
            emitEffect(AuthEffect.ShowMessage("Enter your username and password"))
            return
        }
        viewModelScope.launch {
            reduce { copy(isSigningIn = true) }
            signIn(s.username.trim(), s.password)
                .onSuccess { outcome ->
                    reduce { copy(session = outcome.session, isSigningIn = false, restoreNote = null) }
                    val msg = if (outcome.restoreCredentialError == null) {
                        "Login OK · Restore Credential saved"
                    } else {
                        "Login OK, but the Restore Credential failed (see logs)"
                    }
                    emitEffect(AuthEffect.ShowMessage(msg))
                }
                .onFailure { error ->
                    reduce { copy(isSigningIn = false) }
                    emitEffect(AuthEffect.ShowMessage(error.message ?: "Login error"))
                }
        }
    }

    // ------------------------------------------------------------------ home
    private fun onSimulateLoss() {
        viewModelScope.launch {
            simulateSessionLoss()
            reduce { copy(session = null, isRestoring = false, restoreNote = "Local session deleted. Tap “Retry Zero-Tap” or restart the app.") }
        }
    }

    private fun onLogout() {
        viewModelScope.launch {
            logout().onFailure { emitEffect(AuthEffect.ShowMessage("Local logout OK; could not delete the Restore Credential: ${it.message}")) }
            reduce { copy(session = null, isRestoring = false, restoreNote = null) }
        }
    }

    // ------------------------------------------------------------------ settings
    private fun onServerUrlChanged(value: String) {
        reduce { copy(serverUrl = value) }
        viewModelScope.launch { sessions.setServerUrl(value) }
    }

    private fun Throwable.toNote(): String = when (this) {
        is AuthError.NoRestoreCredential -> "Zero-Tap: no Restore Credential on this device. Sign in manually."
        is AuthError.CredentialUnavailable -> "Zero-Tap unavailable (Play services). Sign in manually."
        is AuthError.Network -> "Zero-Tap: could not reach the server. Check the URL."
        is AuthError.Server -> "Zero-Tap: the server rejected it ($code). Sign in manually."
        else -> "Zero-Tap failed: ${message ?: this::class.java.simpleName}"
    }

    private companion object {
        const val TAG = "AuthVM"
    }
}
