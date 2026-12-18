package dev.zerotap.app.domain.model

const val DEFAULT_SERVER_URL = "http://10.0.2.2:8080"

enum class AuthMethod { MANUAL_LOGIN, ZERO_TAP_RESTORED }

data class Session(
    val userId: String,
    val username: String,
    val sessionToken: String,
    val authMethod: AuthMethod,
)

/** Result of a manual login: the session is valid even if saving the Restore Credential fails. */
data class SignInOutcome(
    val session: Session,
    val restoreCredentialError: AuthError?,
)

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

data class LogEntry(
    val id: Long,
    val timeMillis: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
)

/** Typed network and CredentialManager errors (propagated inside kotlin.Result). */
sealed class AuthError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: Throwable) : AuthError("Sin conexión con el servidor: ${cause.message}", cause)
    class Server(val code: Int, val body: String) : AuthError("Servidor respondió $code: $body")

    /** No Restore Credential on this device (NoCredentialException). */
    class NoRestoreCredential : AuthError("No hay Restore Credential en este dispositivo")

    /** No suitable Google Play services (<24.22) or provider unavailable. */
    class CredentialUnavailable(cause: Throwable) :
        AuthError("Credential Manager / Play services no disponible: ${cause.message}", cause)

    class Credential(cause: Throwable) :
        AuthError("Error de CredentialManager (${cause::class.java.simpleName}): ${cause.message}", cause)

    class Unknown(cause: Throwable) : AuthError("Error inesperado: ${cause.message}", cause)
}
