package dev.zerotap.server

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

// ---------- DTOs de la API ----------

@Serializable
data class LoginRequest(val username: String, val password: String)

/** Respuesta común de login manual y de restore-login. */
@Serializable
data class SessionResponse(
    val userId: String,
    val username: String,
    val sessionToken: String,
    /** Solo informativo: cómo se validó la credencial (ver CredentialVerifier). */
    val verification: String? = null,
)

/** `registrationResponseJson` = CreateRestoreCredentialResponse.responseJson del cliente. */
@Serializable
data class RegisterRestoreCredentialRequest(val registrationResponseJson: String)

@Serializable
data class RegisterRestoreCredentialResponse(
    val credentialId: String,
    val userId: String,
    val publicKeyStored: Boolean,
)

/** `authenticationResponseJson` = RestoreCredential.authenticationResponseJson del cliente. */
@Serializable
data class RestoreLoginRequest(val authenticationResponseJson: String)

@Serializable
data class ErrorResponse(val error: String, val message: String)

@Serializable
data class DebugCredential(
    val credentialId: String,
    val createdAt: String,
    val hasPublicKey: Boolean,
    val lastUsedAt: String?,
)

@Serializable
data class DebugUser(
    val userId: String,
    val username: String,
    val activeSessions: Int,
    val credentials: List<DebugCredential>,
)

@Serializable
data class DebugSnapshot(
    val users: List<DebugUser>,
    val pendingChallenges: Int,
)

// ---------- Modelo interno ----------

class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
) : RuntimeException(message)

data class ServerConfig(
    /** rpId que se anuncia en las opciones WebAuthn. */
    val rpId: String,
    val rpName: String,
) {
    companion object {
        fun fromEnv() = ServerConfig(
            rpId = System.getenv("RP_ID") ?: "localhost",
            rpName = System.getenv("RP_NAME") ?: "ZeroTap Local Demo",
        )
    }
}
