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
 * Manual login + creation/registration of the Restore Credential.
 * If the credential part fails, the login remains valid (reported in the outcome).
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
        // 1) server → WebAuthn creation options
        val requestJson = auth.getRestoreCreationOptions(token).getOrElse { return Result.failure(it) }
        // 2) CredentialManager.createCredential(CreateRestoreCredentialRequest)
        val registrationResponseJson = restoreStore.create(requestJson).getOrElse { return Result.failure(it) }
        // 3) server ← registrationResponseJson
        auth.registerRestoreCredential(token, registrationResponseJson).getOrElse { return Result.failure(it) }
        restoreStore.markSynced()
        logs.i(TAG, "Restore Credential created and registered on the server ✔")
        return Result.success(Unit)
    }
}

/** Zero-Tap: server options → getCredential(GetRestoreCredentialOption) → restore-login. */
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
            // Official docs: if the server rejects the credential (401), delete it from the device.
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

/** Full logout: deletes the local session AND the Restore Credential. */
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

/** Deletes only the local session; the Restore Credential is left intact so Zero-Tap can be tested. */
class SimulateSessionLossUseCase(
    private val sessions: SessionRepository,
    private val logs: LogRepository,
) {
    suspend operator fun invoke() {
        sessions.clearSession()
        logs.w(TAG, "Local session deleted (DataStore). Restore Credential kept.")
    }
}
