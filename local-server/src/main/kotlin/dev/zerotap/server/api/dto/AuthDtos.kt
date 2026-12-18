package dev.zerotap.server.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class LoginRequest(val username: String, val password: String)

/** Common response of manual login and restore-login. */
@Serializable
data class SessionResponse(
    val userId: String,
    val username: String,
    val sessionToken: String,
    /** Informational only: how the credential was validated (see `Verification`). */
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
