package dev.zerotap.server.domain

/**
 * Business-level failure with a stable machine-readable [code]. The HTTP layer decides
 * the status: [BadRequest] maps to 400 and [Unauthorized] to 401.
 */
sealed class DomainError(val code: String, override val message: String) : RuntimeException(message) {
    class BadRequest(code: String, message: String) : DomainError(code, message)
    class Unauthorized(code: String, message: String) : DomainError(code, message)
}
