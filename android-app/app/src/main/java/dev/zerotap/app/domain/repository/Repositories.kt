package dev.zerotap.app.domain.repository

import dev.zerotap.app.domain.model.LogEntry
import dev.zerotap.app.domain.model.LogLevel
import dev.zerotap.app.domain.model.Session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Backend (local server). */
interface AuthRepository {
    suspend fun login(username: String, password: String): Result<Session>

    /** WebAuthn creation JSON → CreateRestoreCredentialRequest(requestJson). */
    suspend fun getRestoreCreationOptions(sessionToken: String): Result<String>

    /** Sends CreateRestoreCredentialResponse.responseJson (= registrationResponseJson). */
    suspend fun registerRestoreCredential(sessionToken: String, registrationResponseJson: String): Result<Unit>

    /** WebAuthn authentication JSON → GetRestoreCredentialOption(authenticationJson). */
    suspend fun getRestoreAuthenticationOptions(): Result<String>

    /** Sends RestoreCredential.authenticationResponseJson and receives a new session. */
    suspend fun restoreLogin(authenticationResponseJson: String): Result<Session>
}

/** Local persistence (DataStore). */
interface SessionRepository {
    val session: Flow<Session?>
    suspend fun currentSession(): Session?
    suspend fun save(session: Session)

    /** Deletes ONLY the session; keeps the server URL. */
    suspend fun clearSession()
    suspend fun serverUrl(): String
    suspend fun setServerUrl(url: String)
}

/** Facade over androidx.credentials for Restore Credentials. */
interface RestoreCredentialStore {
    /** CreateRestoreCredentialRequest → returns responseJson (registrationResponseJson). */
    suspend fun create(requestJson: String): Result<String>

    /** GetRestoreCredentialOption → returns authenticationResponseJson. */
    suspend fun get(authenticationJson: String): Result<String>

    /** ClearCredentialStateRequest(TYPE_CLEAR_RESTORE_CREDENTIAL) + deletes the local marker. */
    suspend fun clear(): Result<Unit>

    /** Marker `has_synced_restore_credential` in noBackupFilesDir. */
    fun markSynced()
    fun isMarkedSynced(): Boolean
}

/** Live logs shown in the UI panel (and in Logcat with the "ZeroTap" tag). */
interface LogRepository {
    val entries: StateFlow<List<LogEntry>>
    fun log(level: LogLevel, tag: String, message: String)
    fun clear()
}

fun LogRepository.d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)
fun LogRepository.i(tag: String, message: String) = log(LogLevel.INFO, tag, message)
fun LogRepository.w(tag: String, message: String) = log(LogLevel.WARN, tag, message)
fun LogRepository.e(tag: String, message: String) = log(LogLevel.ERROR, tag, message)
