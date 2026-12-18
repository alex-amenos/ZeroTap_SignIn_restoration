package dev.zerotap.server.domain.service

import dev.zerotap.server.config.ServerConfig
import dev.zerotap.server.domain.DomainError
import dev.zerotap.server.domain.model.ChallengePurpose
import dev.zerotap.server.domain.model.IssuedChallenge
import dev.zerotap.server.domain.model.StoredCredential
import dev.zerotap.server.domain.model.User
import dev.zerotap.server.domain.repository.ChallengeRepository
import dev.zerotap.server.domain.repository.CredentialRepository
import dev.zerotap.server.domain.repository.SessionRepository
import dev.zerotap.server.domain.repository.UserRepository
import dev.zerotap.server.webauthn.WebAuthn
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Duration
import java.time.Instant

data class Registration(
    val credentialId: String,
    val userId: String,
    val publicKeyStored: Boolean,
    val origin: String?,
)

/** How the assertion of a restore-login was checked. */
enum class Verification { SIGNATURE_VERIFIED, SKIPPED_NO_PUBLIC_KEY }

data class RestoreResult(val user: User, val sessionToken: String, val verification: Verification)

/** Restore Credential flow: WebAuthn options, registration and Zero-Tap restore-login. */
class RestoreCredentialService(
    private val users: UserRepository,
    private val sessions: SessionRepository,
    private val credentials: CredentialRepository,
    private val challenges: ChallengeRepository,
    private val config: ServerConfig,
) {
    /** WebAuthn creation options, used by the app as `CreateRestoreCredentialRequest.requestJson`. */
    fun creationOptions(user: User): JsonObject {
        val challenge = issueChallenge(ChallengePurpose.REGISTRATION, user.userId)
        return buildJsonObject {
            put("challenge", challenge)
            putJsonObject("rp") {
                put("name", config.rpName)
                put("id", config.rpId)
            }
            putJsonObject("user") {
                // user.id must be base64url of 1..64 bytes (otherwise IllegalArgumentException on the client).
                put("id", WebAuthn.b64(user.userId.toByteArray(Charsets.UTF_8)))
                put("name", user.username)
                put("displayName", user.username)
            }
            putJsonArray("pubKeyCredParams") {
                addJsonObject {
                    put("type", "public-key")
                    put("alg", -7) // ES256
                }
            }
            put("attestation", "none")
            // Empty on purpose: each login generates a new key; we do not exclude previous ones.
            putJsonArray("excludeCredentials") {}
            putJsonObject("authenticatorSelection") {
                put("requireResidentKey", true)
                put("residentKey", "required")
                put("userVerification", "required")
            }
        }
    }

    /** WebAuthn authentication options, used by the app as `GetRestoreCredentialOption`. Unauthenticated. */
    fun authenticationOptions(): JsonObject {
        val challenge = issueChallenge(ChallengePurpose.AUTHENTICATION, null)
        return buildJsonObject {
            put("challenge", challenge)
            putJsonArray("allowCredentials") {}
            put("rpId", config.rpId)
        }
    }

    /** Stores the credential the device just created for [user]. */
    fun register(user: User, registrationResponseJson: String): Registration {
        val parsed = WebAuthn.parseRegistration(registrationResponseJson)
        val issued = challenges.consume(parsed.clientData.challenge, ChallengePurpose.REGISTRATION)
        if (issued == null || issued.userId != user.userId) {
            throw DomainError.BadRequest("invalid_challenge", CHALLENGE_MESSAGE)
        }
        if (parsed.clientData.type != "webauthn.create") {
            throw DomainError.BadRequest("invalid_type", "clientData.type must be webauthn.create")
        }
        credentials.save(
            StoredCredential(
                credentialId = parsed.credentialId,
                userId = user.userId,
                publicKeySpki = parsed.publicKeySpki,
                registrationResponseJson = registrationResponseJson,
            ),
        )
        return Registration(parsed.credentialId, user.userId, parsed.publicKeySpki != null, parsed.clientData.origin)
    }

    /** Exchanges a signed assertion for a new session (Zero-Tap sign-in). */
    fun restoreLogin(authenticationResponseJson: String): RestoreResult {
        val a = WebAuthn.parseAssertion(authenticationResponseJson)
        challenges.consume(a.clientData.challenge, ChallengePurpose.AUTHENTICATION)
            ?: throw DomainError.BadRequest("invalid_challenge", CHALLENGE_MESSAGE)
        if (a.clientData.type != "webauthn.get") {
            throw DomainError.BadRequest("invalid_type", "clientData.type must be webauthn.get")
        }

        val cred = credentials.find(a.credentialId)
            ?: throw DomainError.Unauthorized("unknown_credential", "credentialId not registered (was /auth/reset called?)")
        val user = users.findById(cred.userId)
            ?: throw DomainError.Unauthorized("unknown_user", "User does not exist")
        if (a.userHandle != null && a.userHandle != cred.userId) {
            throw DomainError.Unauthorized("user_mismatch", "userHandle does not match the credential's user")
        }

        val verification = if (cred.publicKeySpki != null) {
            if (!WebAuthn.verifyAssertionSignature(cred.publicKeySpki, a)) {
                throw DomainError.Unauthorized("bad_signature", "Invalid assertion signature")
            }
            Verification.SIGNATURE_VERIFIED
        } else {
            Verification.SKIPPED_NO_PUBLIC_KEY
        }

        cred.lastUsedAt = Instant.now()
        return RestoreResult(user, sessions.create(user.userId), verification)
    }

    private fun issueChallenge(purpose: ChallengePurpose, userId: String?): String {
        val value = WebAuthn.randomChallenge()
        challenges.save(IssuedChallenge(value, purpose, userId, Instant.now().plus(CHALLENGE_TTL)))
        return value
    }

    private companion object {
        val CHALLENGE_TTL: Duration = Duration.ofMinutes(5)
        const val CHALLENGE_MESSAGE = "Challenge unknown, expired or already used"
    }
}
