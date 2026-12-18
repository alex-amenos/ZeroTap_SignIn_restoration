package dev.zerotap.server.webauthn

import dev.zerotap.server.domain.DomainError
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Minimal WebAuthn utilities for the demo.
 *
 * Restore Credentials are WebAuthn-compatible keys (ES256 / P-256):
 *  - Registration: the client returns a `RegistrationResponseJSON`.
 *  - Restore     : the client returns an `AuthenticationResponseJSON` (signed assertion).
 *
 * What this demo validates:
 *  - challenge issued by the server, single-use and expiring;
 *  - `clientDataJSON.type` is correct;
 *  - registered credentialId and `userHandle` consistent with the user;
 *  - ES256 signature of the assertion IF `response.publicKey` (SPKI) arrived at registration;
 *    otherwise "SKIPPED_NO_PUBLIC_KEY" is recorded (attestationObject/CBOR is not parsed).
 *
 * Does NOT validate (production): origin / rpIdHash, signCount, flags UP/UV, attestation.
 * For production use a server-side WebAuthn library.
 */
object WebAuthn {
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun unb64(s: String): ByteArray = Base64.getUrlDecoder().decode(s)

    fun randomChallenge(): String = b64(ByteArray(32).also { random.nextBytes(it) })

    class ClientData(val type: String, val challenge: String, val origin: String?, val raw: ByteArray)

    class ParsedRegistration(
        val credentialId: String,
        val clientData: ClientData,
        val publicKeySpki: ByteArray?,
    )

    class ParsedAssertion(
        val credentialId: String,
        val clientData: ClientData,
        val authenticatorData: ByteArray,
        val signature: ByteArray,
        val userHandle: String?, // userId as text (sent as UTF-8 bytes in user.id)
    )

    fun parseRegistration(responseJson: String): ParsedRegistration {
        val root = parseObject(responseJson)
        val response = root["response"]?.jsonObject ?: bad("Missing 'response' in registrationResponseJson")
        val id = root.str("id") ?: root.str("rawId") ?: bad("Missing 'id' (credentialId)")
        val clientData = parseClientData(response.str("clientDataJSON") ?: bad("Missing response.clientDataJSON"))
        val spki = response.str("publicKey")?.let { runCatching { unb64(it) }.getOrNull() }
        return ParsedRegistration(id, clientData, spki)
    }

    fun parseAssertion(responseJson: String): ParsedAssertion {
        val root = parseObject(responseJson)
        val response = root["response"]?.jsonObject ?: bad("Missing 'response' in authenticationResponseJson")
        val id = root.str("id") ?: root.str("rawId") ?: bad("Missing 'id' (credentialId)")
        val clientData = parseClientData(response.str("clientDataJSON") ?: bad("Missing response.clientDataJSON"))
        val authData = unb64(response.str("authenticatorData") ?: bad("Missing response.authenticatorData"))
        val signature = unb64(response.str("signature") ?: bad("Missing response.signature"))
        val userHandle = response.str("userHandle")?.let { String(unb64(it), Charsets.UTF_8) }
        return ParsedAssertion(id, clientData, authData, signature, userHandle)
    }

    /** Verifies the ES256 (DER) signature of a WebAuthn assertion with an SPKI public key. */
    fun verifyAssertionSignature(spki: ByteArray, a: ParsedAssertion): Boolean = try {
        val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
        val clientDataHash = MessageDigest.getInstance("SHA-256").digest(a.clientData.raw)
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(publicKey)
            update(a.authenticatorData)
            update(clientDataHash)
            verify(a.signature)
        }
    } catch (e: Exception) {
        false
    }

    private fun parseClientData(b64Json: String): ClientData {
        val raw = try { unb64(b64Json) } catch (e: IllegalArgumentException) { bad("clientDataJSON is not base64url") }
        val obj = parseObject(String(raw, Charsets.UTF_8))
        return ClientData(
            type = obj.str("type") ?: bad("clientDataJSON has no 'type'"),
            challenge = obj.str("challenge") ?: bad("clientDataJSON has no 'challenge'"),
            origin = obj.str("origin"),
            raw = raw,
        )
    }

    private fun parseObject(text: String): JsonObject = try {
        json.parseToJsonElement(text).jsonObject
    } catch (e: Exception) {
        bad("Invalid JSON")
    }

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun bad(message: String): Nothing =
        throw DomainError.BadRequest("invalid_credential_json", message)
}
