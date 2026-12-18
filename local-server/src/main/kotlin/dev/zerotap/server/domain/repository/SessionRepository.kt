package dev.zerotap.server.domain.repository

interface SessionRepository {
    /** Creates a session for [userId] and returns its opaque token. */
    fun create(userId: String): String

    fun userIdFor(token: String): String?

    /** Number of live sessions of [userId]. */
    fun countFor(userId: String): Int

    fun clear()
}
