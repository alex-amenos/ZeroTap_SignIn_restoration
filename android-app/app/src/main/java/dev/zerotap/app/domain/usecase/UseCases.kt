package dev.zerotap.app.domain.usecase

import dev.zerotap.app.domain.model.AuthError
import dev.zerotap.app.domain.model.Session
import dev.zerotap.app.domain.model.SignInOutcome
import dev.zerotap.app.domain.repository.AuthRepository
import dev.zerotap.app.domain.repository.LogRepository
import dev.zerotap.app.domain.repository.RestoreCredentialStore
import dev.zerotap.app.domain.repository.SessionRepository
import dev.zerotap.app.domain.repository.i
import dev.zerotap.app.domain.repository.w

private const val TAG = "UseCase"

/**
 * Login manual + creación/registro de la Restore Credential.
 * Si falla la parte de la credencial, el login sigue siendo válido (se informa en el outcome).
 */
class SignInUseCase(
    private val auth: AuthRepository,
    private val sessions: SessionRepository,
    private val restoreStore: RestoreCredentialStore,
    private val logs: LogRepository,
) {
    suspend operator fun invoke(username: String, password: String): Result<SignInOutcome> {
        val session = auth.login(username, password).getOrElse { return Result.failure(it) }
        sessions.save(session)
        logs.i(TAG, "Manual login OK → saving Restore Credential…")

        val restoreError = registerRestoreCredential(session.sessionToken).exceptionOrNull()?.let {
            it as? AuthError ?: AuthError.Unknown(it)
        }
        restoreError?.let { logs.w(TAG, "Login OK but Restore Credential failed: ${it.message}") }
        return Result.success(SignInOutcome(session, restoreError))
    }

    private suspend fun registerRestoreCredential(token: String): Result<Unit> {
        // 1) servidor → opciones WebAuthn de creación
        val requestJson = auth.getRestoreCreationOptions(token).getOrElse { return Result.failure(it) }
        // 2) CredentialManager.createCredential(CreateRestoreCredentialRequest)
        val registrationResponseJson = restoreStore.create(requestJson).getOrElse { return Result.failure(it) }
        // 3) servidor ← registrationResponseJson
        auth.registerRestoreCredential(token, registrationResponseJson).getOrElse { return Result.failure(it) }
        restoreStore.markSynced()
        logs.i(TAG, "Restore Credential created and registered on the server ✔")
        return Result.success(Unit)
    }
}

/** Zero-Tap: opciones del servidor → getCredential(GetRestoreCredentialOption) → restore-login. */
class ZeroTapSignInUseCase(
    private val auth: AuthRepository,
    private val sessions: SessionRepository,
    private val restoreStore: RestoreCredentialStore,
    private val logs: LogRepository,
) {
    suspend operator fun invoke(): Result<Session> {
        val authenticationJson = auth.getRestoreAuthenticationOptions().getOrElse { return Result.failure(it) }
        val responseJson = restoreStore.get(authenticationJson).getOrElse { return Result.failure(it) }

        val session = auth.restoreLogin(responseJson).getOrElse { error ->
            // Doc oficial: si el servidor rechaza la credencial (401), bórrala del dispositivo.
            if (error is AuthError.Server && error.code == 401) {
                logs.w(TAG, "Server rejected the credential (401) → deleting local Restore Credential")
                restoreStore.clear()
            }
            return Result.failure(error)
        }
        sessions.save(session)
        logs.i(TAG, "Zero-Tap OK: session restored for ${session.username}")
        return Result.success(session)
    }
}

/** Logout completo: borra sesión local Y la Restore Credential. */
class LogoutUseCase(
    private val sessions: SessionRepository,
    private val restoreStore: RestoreCredentialStore,
    private val logs: LogRepository,
) {
    suspend operator fun invoke(): Result<Unit> {
        val cleared = restoreStore.clear()
        sessions.clearSession()
        logs.i(TAG, "Full logout (local session + Restore Credential deleted)")
        return cleared
    }
}

/** Borra solo la sesión local; la Restore Credential queda intacta para poder probar Zero-Tap. */
class SimulateSessionLossUseCase(
    private val sessions: SessionRepository,
    private val logs: LogRepository,
) {
    suspend operator fun invoke() {
        sessions.clearSession()
        logs.w(TAG, "Local session deleted (DataStore). Restore Credential kept.")
    }
}
