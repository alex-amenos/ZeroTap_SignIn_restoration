package dev.zerotap.server

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

// ---------- API DTOs ----------

@Serializable
data class LoginRequest(val username: String, val password: String)

/** Common response of manual login and restore-login. */
@Serializable
data class SessionResponse(
    val userId: String,
    val username: String,
    val sessionToken: String,
    /** Informational only: how the credential was validated (see CredentialVerifier). */
    val verification: String? = null,
)

/** `registrationResponseJson` = CreateRestoreCredentialResponse.responseJson from the client. */
@Serializable
data class RegisterRestoreCredentialRequest(val registrationResponseJson: String)

@Serializable
data class RegisterRestoreCredentialResponse(
    val credentialId: String,
    val userId: String,
    val publicKeyStored: Boolean,
)

/** `authenticationResponseJson` = RestoreCredential.authenticationResponseJson from the client. */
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

// ---------- Internal model ----------

class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
) : RuntimeException(message)

data class ServerConfig(
    /** rpId announced in the WebAuthn options. */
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
