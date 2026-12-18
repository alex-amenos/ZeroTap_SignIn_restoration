package dev.zerotap.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

private fun ApplicationCall.say(message: String) = application.environment.log.info(message)

private fun ApplicationCall.bearerToken(): String? =
    request.headers[HttpHeaders.Authorization]
        ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
        ?.substring(7)?.trim()?.takeIf { it.isNotEmpty() }

private fun ApplicationCall.requireUser(store: InMemoryStore): User =
    store.userForToken(bearerToken())
        ?: throw ApiException(HttpStatusCode.Unauthorized, "unauthorized", "Falta Authorization: Bearer <sessionToken> válido")

private fun mask(token: String) = if (token.length > 12) token.take(10) + "…" else token

private fun preview(json: String, max: Int = 160) =
    json.replace("\n", " ").let { if (it.length > max) it.take(max) + "… (${it.length} chars)" else it }

private suspend inline fun <reified T : Any> ApplicationCall.respondLogged(status: HttpStatusCode, body: T) {
    say("   ← $status  $body")
    respond(status, body)
}

fun Route.authRoutes(store: InMemoryStore, config: ServerConfig) {
    route("/auth") {

        // 1) Login normal ---------------------------------------------------------------
        post("/login") {
            val req = call.receive<LoginRequest>()
            call.say("   → login username='${req.username}'")
            if (req.username.isBlank() || req.password.isBlank()) {
                throw ApiException(HttpStatusCode.BadRequest, "invalid_request", "username y password son obligatorios")
            }
            val user = store.loginOrCreate(req.username, req.password)
            val token = store.newSession(user.userId)
            call.respondLogged(
                HttpStatusCode.OK,
                SessionResponse(user.userId, user.username, token),
            )
        }

        // 2a) Opciones de creación WebAuthn (para CreateRestoreCredentialRequest.requestJson) ---
        get("/restore-credential/options") {
            val user = call.requireUser(store)
            val challenge = store.issueChallenge(ChallengePurpose.REGISTRATION, user.userId)
            val options = buildJsonObject {
                put("challenge", challenge)
                putJsonObject("rp") {
                    put("name", config.rpName)
                    put("id", config.rpId)
                }
                putJsonObject("user") {
                    // user.id debe ser base64url de 1..64 bytes (si no, IllegalArgumentException en el cliente).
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
                // Vacío a propósito: cada login genera una clave nueva; no excluimos las anteriores.
                putJsonArray("excludeCredentials") {}
                putJsonObject("authenticatorSelection") {
                    put("requireResidentKey", true)
                    put("residentKey", "required")
                    put("userVerification", "required")
                }
            }
            call.say("   ← 200 creation options (challenge=${challenge.take(8)}…) para ${user.username}")
            call.respondText(options.asString(), ContentType.Application.Json)
        }

        // 2b) Registrar la credencial de restauración ------------------------------------------
        post("/restore-credential") {
            val user = call.requireUser(store)
            val req = call.receive<RegisterRestoreCredentialRequest>()
            call.say("   → restore-credential user=${user.username} json=${preview(req.registrationResponseJson)}")

            val parsed = WebAuthn.parseRegistration(req.registrationResponseJson)
            val issued = store.consumeChallenge(parsed.clientData.challenge, ChallengePurpose.REGISTRATION)
            if (issued == null || issued.userId != user.userId) {
                throw ApiException(HttpStatusCode.BadRequest, "invalid_challenge", "Challenge desconocido, caducado o ya usado")
            }
            if (parsed.clientData.type != "webauthn.create") {
                throw ApiException(HttpStatusCode.BadRequest, "invalid_type", "clientData.type debe ser webauthn.create")
            }

            store.saveCredential(
                StoredCredential(
                    credentialId = parsed.credentialId,
                    userId = user.userId,
                    publicKeySpki = parsed.publicKeySpki,
                    registrationResponseJson = req.registrationResponseJson,
                ),
            )
            call.say("   · origin=${parsed.clientData.origin} publicKey=${if (parsed.publicKeySpki != null) "sí" else "no"}")
            call.respondLogged(
                HttpStatusCode.Created,
                RegisterRestoreCredentialResponse(parsed.credentialId, user.userId, parsed.publicKeySpki != null),
            )
        }

        // 3a) Opciones de autenticación (para GetRestoreCredentialOption). Sin autenticar. --------
        get("/restore-login/options") {
            val challenge = store.issueChallenge(ChallengePurpose.AUTHENTICATION, null)
            val options = buildJsonObject {
                put("challenge", challenge)
                putJsonArray("allowCredentials") {}
                put("rpId", config.rpId)
            }
            call.say("   ← 200 authentication options (challenge=${challenge.take(8)}…)")
            call.respondText(options.asString(), ContentType.Application.Json)
        }

        // 3b) Restaurar sesión ------------------------------------------------------------------
        post("/restore-login") {
            val req = call.receive<RestoreLoginRequest>()
            call.say("   → restore-login json=${preview(req.authenticationResponseJson)}")

            val a = WebAuthn.parseAssertion(req.authenticationResponseJson)
            val issued = store.consumeChallenge(a.clientData.challenge, ChallengePurpose.AUTHENTICATION)
                ?: throw ApiException(HttpStatusCode.BadRequest, "invalid_challenge", "Challenge desconocido, caducado o ya usado")
            check(issued.purpose == ChallengePurpose.AUTHENTICATION)
            if (a.clientData.type != "webauthn.get") {
                throw ApiException(HttpStatusCode.BadRequest, "invalid_type", "clientData.type debe ser webauthn.get")
            }

            val cred = store.credential(a.credentialId)
                ?: throw ApiException(HttpStatusCode.Unauthorized, "unknown_credential", "credentialId no registrado (¿/auth/reset?)")
            val user = store.user(cred.userId)
                ?: throw ApiException(HttpStatusCode.Unauthorized, "unknown_user", "Usuario inexistente")
            if (a.userHandle != null && a.userHandle != cred.userId) {
                throw ApiException(HttpStatusCode.Unauthorized, "user_mismatch", "userHandle no coincide con el usuario de la credencial")
            }

            val verification = if (cred.publicKeySpki != null) {
                if (!WebAuthn.verifyAssertionSignature(cred.publicKeySpki, a)) {
                    throw ApiException(HttpStatusCode.Unauthorized, "bad_signature", "Firma de la aserción inválida")
                }
                "SIGNATURE_VERIFIED"
            } else {
                call.say("   ! sin publicKey registrada: firma NO verificada (solo demo)")
                "SKIPPED_NO_PUBLIC_KEY"
            }

            cred.lastUsedAt = Instant.now()
            val token = store.newSession(user.userId)
            call.say("   · usuario=${user.username} sessionToken=${mask(token)} verification=$verification")
            call.respondLogged(
                HttpStatusCode.OK,
                SessionResponse(user.userId, user.username, token, verification),
            )
        }

        // 4) Debug --------------------------------------------------------------------------------
        get("/users") {
            call.respond(store.snapshot())
        }

        post("/reset") {
            store.reset()
            call.say("   · store vaciado")
            call.respond(HttpStatusCode.OK, mapOf("status" to "reset"))
        }
    }
}

private fun JsonObject.asString(): String = Json.encodeToString(JsonObject.serializer(), this)
