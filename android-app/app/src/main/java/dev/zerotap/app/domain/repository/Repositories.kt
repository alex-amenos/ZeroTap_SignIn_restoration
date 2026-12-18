package dev.zerotap.app.domain.repository

import dev.zerotap.app.domain.model.LogEntry
import dev.zerotap.app.domain.model.LogLevel
import dev.zerotap.app.domain.model.Session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Backend (servidor local). */
interface AuthRepository {
    suspend fun login(username: String, password: String): Result<Session>

    /** JSON WebAuthn de creación → CreateRestoreCredentialRequest(requestJson). */
    suspend fun getRestoreCreationOptions(sessionToken: String): Result<String>

    /** Envía CreateRestoreCredentialResponse.responseJson (= registrationResponseJson). */
    suspend fun registerRestoreCredential(sessionToken: String, registrationResponseJson: String): Result<Unit>

    /** JSON WebAuthn de autenticación → GetRestoreCredentialOption(authenticationJson). */
    suspend fun getRestoreAuthenticationOptions(): Result<String>

    /** Envía RestoreCredential.authenticationResponseJson y recibe una sesión nueva. */
    suspend fun restoreLogin(authenticationResponseJson: String): Result<Session>
}

/** Persistencia local (DataStore). */
interface SessionRepository {
    val session: Flow<Session?>
    suspend fun currentSession(): Session?
    suspend fun save(session: Session)

    /** Borra SOLO la sesión; conserva la URL del servidor. */
    suspend fun clearSession()
    suspend fun serverUrl(): String
    suspend fun setServerUrl(url: String)
}

/** Fachada sobre androidx.credentials para las Restore Credentials. */
interface RestoreCredentialStore {
    /** CreateRestoreCredentialRequest → devuelve responseJson (registrationResponseJson). */
    suspend fun create(requestJson: String): Result<String>

    /** GetRestoreCredentialOption → devuelve authenticationResponseJson. */
    suspend fun get(authenticationJson: String): Result<String>

    /** ClearCredentialStateRequest(TYPE_CLEAR_RESTORE_CREDENTIAL) + borra el marcador local. */
    suspend fun clear(): Result<Unit>

    /** Marcador `has_synced_restore_credential` en noBackupFilesDir. */
    fun markSynced()
    fun isMarkedSynced(): Boolean
}

/** Logs en vivo que se muestran en el panel de la UI (y en Logcat con el tag "ZeroTap"). */
interface LogRepository {
    val entries: StateFlow<List<LogEntry>>
    fun log(level: LogLevel, tag: String, message: String)
    fun clear()
}

fun LogRepository.d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)
fun LogRepository.i(tag: String, message: String) = log(LogLevel.INFO, tag, message)
fun LogRepository.w(tag: String, message: String) = log(LogLevel.WARN, tag, message)
fun LogRepository.e(tag: String, message: String) = log(LogLevel.ERROR, tag, message)
