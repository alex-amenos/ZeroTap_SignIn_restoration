package dev.zerotap.server

import dev.zerotap.server.api.authRoutes
import dev.zerotap.server.api.debugRoutes
import dev.zerotap.server.api.installErrorHandling
import dev.zerotap.server.config.ServerConfig
import dev.zerotap.server.data.InMemoryChallengeRepository
import dev.zerotap.server.data.InMemoryCredentialRepository
import dev.zerotap.server.data.InMemorySessionRepository
import dev.zerotap.server.data.InMemoryUserRepository
import dev.zerotap.server.domain.service.AuthService
import dev.zerotap.server.domain.service.DebugService
import dev.zerotap.server.domain.service.RestoreCredentialService
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.event.Level

/**
 * Listens on 0.0.0.0:8080 → from the Android emulator: http://10.0.2.2:8080
 * Optional variables: PORT, RP_ID, RP_NAME.
 */
fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0", module = Application::module)
        .start(wait = true)
}

fun Application.module() {
    val config = ServerConfig.fromEnv()

    // Data layer
    val users = InMemoryUserRepository()
    val sessions = InMemorySessionRepository()
    val credentials = InMemoryCredentialRepository()
    val challenges = InMemoryChallengeRepository()

    // Domain layer
    val authService = AuthService(users, sessions)
    val restoreService = RestoreCredentialService(users, sessions, credentials, challenges, config)
    val debugService = DebugService(users, sessions, credentials, challenges)

    config.demoUsers.forEach { authService.seedUser(it.username, it.password) }

    install(ContentNegotiation) {
        json(Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true })
    }

    install(CallLogging) {
        level = Level.INFO
        format { call ->
            "${call.request.httpMethod.value} ${call.request.uri} -> ${call.response.status()}"
        }
    }

    installErrorHandling()

    // HTTP layer
    routing {
        get("/") {
            call.respond(mapOf("service" to "zerotap-local-server", "status" to "ok", "rpId" to config.rpId))
        }
        authRoutes(authService, restoreService)
        debugRoutes(debugService)
    }

    if (config.demoUsers.isNotEmpty()) {
        environment.log.info("Demo users (username / password): " + config.demoUsers.joinToString { "${it.username} / ${it.password}" })
    }
    environment.log.info("ZeroTap local server ready — rpId='${config.rpId}'. Emulator: http://10.0.2.2:8080")
}
