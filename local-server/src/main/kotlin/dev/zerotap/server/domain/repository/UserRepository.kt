package dev.zerotap.server.domain.repository

import dev.zerotap.server.domain.model.User

interface UserRepository {
    /**
     * Atomically returns the user for [username] (matched trimmed and lowercase), creating it
     * with [passwordSha256] when absent. An existing user is returned unchanged.
     */
    fun getOrCreate(username: String, passwordSha256: String): User

    fun findById(userId: String): User?

    fun all(): List<User>

    fun clear()
}
