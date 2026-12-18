package dev.zerotap.server.api

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal fun ApplicationCall.say(message: String) = application.environment.log.info(message)

internal fun ApplicationCall.bearerToken(): String? =
    request.headers[HttpHeaders.Authorization]
        ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
        ?.substring(7)?.trim()?.takeIf { it.isNotEmpty() }

internal fun mask(token: String) = if (token.length > 12) token.take(10) + "…" else token

internal fun preview(json: String, max: Int = 160) =
    json.replace("\n", " ").let { if (it.length > max) it.take(max) + "… (${it.length} chars)" else it }

internal suspend inline fun <reified T : Any> ApplicationCall.respondLogged(status: HttpStatusCode, body: T) {
    say("   ← $status  $body")
    respond(status, body)
}

internal fun JsonObject.asString(): String = Json.encodeToString(JsonObject.serializer(), this)
