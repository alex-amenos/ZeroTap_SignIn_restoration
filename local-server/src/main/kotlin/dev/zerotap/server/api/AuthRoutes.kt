package dev.zerotap.server.api

import dev.zerotap.server.api.dto.LoginRequest
import dev.zerotap.server.api.dto.RegisterRestoreCredentialRequest
import dev.zerotap.server.api.dto.RestoreLoginRequest
import dev.zerotap.server.api.dto.toDto
import dev.zerotap.server.domain.service.AuthService
import dev.zerotap.server.domain.service.RestoreCredentialService
import dev.zerotap.server.domain.service.Verification
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun JsonObject.challengeValue(): String = getValue("challenge").jsonPrimitive.content

fun Route.authRoutes(auth: AuthService, restore: RestoreCredentialService) {
    route("/auth") {

        // 1) Regular login ---------------------------------------------------------------
        post("/login") {
            val req = call.receive<LoginRequest>()
            call.say("   → login username='${req.username}'")
            val result = auth.login(req.username, req.password)
            call.respondLogged(HttpStatusCode.OK, result.toDto())
        }

        // 2a) WebAuthn creation options (for CreateRestoreCredentialRequest.requestJson) ---
        get("/restore-credential/options") {
            val user = auth.requireUser(call.bearerToken())
            val options = restore.creationOptions(user)
            call.say("   ← 200 creation options (challenge=${options.challengeValue().take(8)}…) for ${user.username}")
            call.respondText(options.asString(), ContentType.Application.Json)
        }

        // 2b) Register the restore credential ------------------------------------------
        post("/restore-credential") {
            val user = auth.requireUser(call.bearerToken())
            val req = call.receive<RegisterRestoreCredentialRequest>()
            call.say("   → restore-credential user=${user.username} json=${preview(req.registrationResponseJson)}")
            val registration = restore.register(user, req.registrationResponseJson)
            call.say("   · origin=${registration.origin} publicKey=${if (registration.publicKeyStored) "yes" else "no"}")
            call.respondLogged(HttpStatusCode.Created, registration.toDto())
        }

        // 3a) Authentication options (for GetRestoreCredentialOption). Unauthenticated. --------
        get("/restore-login/options") {
            val options = restore.authenticationOptions()
            call.say("   ← 200 authentication options (challenge=${options.challengeValue().take(8)}…)")
            call.respondText(options.asString(), ContentType.Application.Json)
        }

        // 3b) Restore session ------------------------------------------------------------------
        post("/restore-login") {
            val req = call.receive<RestoreLoginRequest>()
            call.say("   → restore-login json=${preview(req.authenticationResponseJson)}")
            val result = restore.restoreLogin(req.authenticationResponseJson)
            if (result.verification == Verification.SKIPPED_NO_PUBLIC_KEY) {
                call.say("   ! no publicKey registered: signature NOT verified (demo only)")
            }
            call.say("   · user=${result.user.username} sessionToken=${mask(result.sessionToken)} verification=${result.verification}")
            call.respondLogged(HttpStatusCode.OK, result.toDto())
        }
    }
}
