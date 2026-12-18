package dev.zerotap.server.api

import dev.zerotap.server.api.dto.ErrorResponse
import dev.zerotap.server.domain.DomainError
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond

/** Maps domain errors and framework failures to the `{error, message}` JSON body. */
fun Application.installErrorHandling() {
    install(StatusPages) {
        exception<DomainError> { call, e ->
            val status = when (e) {
                is DomainError.BadRequest -> HttpStatusCode.BadRequest
                is DomainError.Unauthorized -> HttpStatusCode.Unauthorized
            }
            call.application.environment.log.warn("   ✗ ${status.value} ${e.code}: ${e.message}")
            call.respond(status, ErrorResponse(e.code, e.message))
        }
        exception<BadRequestException> { call, e ->
            call.application.environment.log.warn("   ✗ 400 bad_request: ${e.message}")
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", e.message ?: "Invalid request"))
        }
        exception<Throwable> { call, e ->
            call.application.environment.log.error("   ✗ 500", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("internal_error", e.message ?: "Internal error"))
        }
    }
}
