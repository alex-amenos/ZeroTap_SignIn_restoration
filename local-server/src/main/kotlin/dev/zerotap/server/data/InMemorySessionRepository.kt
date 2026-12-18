package dev.zerotap.server.data

import dev.zerotap.server.domain.repository.SessionRepository
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class InMemorySessionRepository : SessionRepository {
    private val sessions = ConcurrentHashMap<String, String>() // sessionToken -> userId

    override fun create(userId: String): String {
        val token = "sess_" + UUID.randomUUID().toString().replace("-", "")
        sessions[token] = userId
        return token
    }

    override fun userIdFor(token: String): String? = sessions[token]

    override fun countFor(userId: String): Int = sessions.values.count { it == userId }

    override fun clear() = sessions.clear()
}
