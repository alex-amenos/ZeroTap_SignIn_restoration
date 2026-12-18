package dev.zerotap.server

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.event.Level

/**
 * Escucha en 0.0.0.0:8080 → desde el emulador Android: http://10.0.2.2:8080
 * Variables opcionales: PORT, RP_ID, RP_NAME.
 */
fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0", module = Application::module)
        .start(wait = true)
}

fun Application.module() {
    val config = ServerConfig.fromEnv()
    val store = InMemoryStore()

    install(ContentNegotiation) {
        json(Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true })
    }

    install(CallLogging) {
        level = Level.INFO
        format { call ->
            "${call.request.httpMethod.value} ${call.request.uri} -> ${call.response.status()}"
        }
    }

    install(StatusPages) {
        exception<ApiException> { call, e ->
            call.application.environment.log.warn("   ✗ ${e.status.value} ${e.code}: ${e.message}")
            call.respond(e.status, ErrorResponse(e.code, e.message))
        }
        exception<BadRequestException> { call, e ->
            call.application.environment.log.warn("   ✗ 400 bad_request: ${e.message}")
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", e.message ?: "Petición inválida"))
        }
        exception<Throwable> { call, e ->
            call.application.environment.log.error("   ✗ 500", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("internal_error", e.message ?: "Error interno"))
        }
    }

    routing {
        get("/") {
            call.respond(mapOf("service" to "zerotap-local-server", "status" to "ok", "rpId" to config.rpId))
        }
        authRoutes(store, config)
    }

    environment.log.info("ZeroTap local server listo — rpId='${config.rpId}'. Emulador: http://10.0.2.2:8080")
}
