package dev.zerotap.server.domain.service

import dev.zerotap.server.domain.DomainError
import dev.zerotap.server.domain.model.User
import dev.zerotap.server.domain.repository.SessionRepository
import dev.zerotap.server.domain.repository.UserRepository
import java.security.MessageDigest

data class LoginResult(val user: User, val sessionToken: String)

/** Manual login and session lookup. */
class AuthService(
    private val users: UserRepository,
    private val sessions: SessionRepository,
) {
    /** Demo: a user's first login creates it; later ones require the same password. */
    fun login(username: String, password: String): LoginResult {
        if (username.isBlank() || password.isBlank()) {
            throw DomainError.BadRequest("invalid_request", "username and password are required")
        }
        val hash = sha256(password)
        val user = users.getOrCreate(username, hash)
        if (user.passwordSha256 != hash) {
            throw DomainError.Unauthorized("bad_credentials", "Wrong password")
        }
        return LoginResult(user, sessions.create(user.userId))
    }

    /** Creates the user if it does not exist yet. An existing user keeps its password. Used at startup. */
    fun seedUser(username: String, password: String) {
        users.getOrCreate(username, sha256(password))
    }

    /** Resolves a session token to its user, or throws `unauthorized`. */
    fun requireUser(token: String?): User =
        token?.let { sessions.userIdFor(it) }?.let { users.findById(it) }
            ?: throw DomainError.Unauthorized("unauthorized", "Missing or invalid Authorization: Bearer <sessionToken>")

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
