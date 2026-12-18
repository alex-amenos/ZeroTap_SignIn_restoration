package dev.zerotap.server

import io.ktor.http.HttpStatusCode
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
 * Utilidades WebAuthn mínimas para la demo.
 *
 * Las Restore Credentials son claves WebAuthn-compatibles (ES256 / P-256):
 *  - Registro  : el cliente devuelve un `RegistrationResponseJSON`.
 *  - Restauración: el cliente devuelve un `AuthenticationResponseJSON` (aserción firmada).
 *
 * Qué valida esta demo:
 *  - challenge emitido por el servidor, de un solo uso y con caducidad;
 *  - `clientDataJSON.type` correcto;
 *  - credentialId registrado y `userHandle` coherente con el usuario;
 *  - firma ES256 de la aserción SI en el registro llegó `response.publicKey` (SPKI);
 *    si no, se registra "SKIPPED_NO_PUBLIC_KEY" (no se parsea attestationObject/CBOR).
 *
 * NO valida (producción): origin / rpIdHash, signCount, flags UP/UV, attestation.
 * Para producción usa una librería WebAuthn de servidor.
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
        val userHandle: String?, // userId en texto (se envió como bytes UTF-8 en user.id)
    )

    fun parseRegistration(responseJson: String): ParsedRegistration {
        val root = parseObject(responseJson)
        val response = root["response"]?.jsonObject ?: bad("Falta 'response' en registrationResponseJson")
        val id = root.str("id") ?: root.str("rawId") ?: bad("Falta 'id' (credentialId)")
        val clientData = parseClientData(response.str("clientDataJSON") ?: bad("Falta response.clientDataJSON"))
        val spki = response.str("publicKey")?.let { runCatching { unb64(it) }.getOrNull() }
        return ParsedRegistration(id, clientData, spki)
    }

    fun parseAssertion(responseJson: String): ParsedAssertion {
        val root = parseObject(responseJson)
        val response = root["response"]?.jsonObject ?: bad("Falta 'response' en authenticationResponseJson")
        val id = root.str("id") ?: root.str("rawId") ?: bad("Falta 'id' (credentialId)")
        val clientData = parseClientData(response.str("clientDataJSON") ?: bad("Falta response.clientDataJSON"))
        val authData = unb64(response.str("authenticatorData") ?: bad("Falta response.authenticatorData"))
        val signature = unb64(response.str("signature") ?: bad("Falta response.signature"))
        val userHandle = response.str("userHandle")?.let { String(unb64(it), Charsets.UTF_8) }
        return ParsedAssertion(id, clientData, authData, signature, userHandle)
    }

    /** Verifica la firma ES256 (DER) de una aserción WebAuthn con una clave pública SPKI. */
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
        val raw = try { unb64(b64Json) } catch (e: IllegalArgumentException) { bad("clientDataJSON no es base64url") }
        val obj = parseObject(String(raw, Charsets.UTF_8))
        return ClientData(
            type = obj.str("type") ?: bad("clientDataJSON sin 'type'"),
            challenge = obj.str("challenge") ?: bad("clientDataJSON sin 'challenge'"),
            origin = obj.str("origin"),
            raw = raw,
        )
    }

    private fun parseObject(text: String): JsonObject = try {
        json.parseToJsonElement(text).jsonObject
    } catch (e: Exception) {
        bad("JSON inválido")
    }

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun bad(message: String): Nothing =
        throw ApiException(HttpStatusCode.BadRequest, "invalid_credential_json", message)
}
