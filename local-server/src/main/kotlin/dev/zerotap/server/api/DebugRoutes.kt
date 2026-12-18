package dev.zerotap.server.api

import dev.zerotap.server.api.dto.toDto
import dev.zerotap.server.domain.service.DebugService
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/** Debug endpoints: no authentication, local use only. */
fun Route.debugRoutes(debug: DebugService) {
    route("/auth") {
        get("/users") {
            call.respond(debug.snapshot().toDto())
        }

        post("/reset") {
            debug.reset()
            call.say("   · store cleared")
            call.respond(HttpStatusCode.OK, mapOf("status" to "reset"))
        }
    }
}
