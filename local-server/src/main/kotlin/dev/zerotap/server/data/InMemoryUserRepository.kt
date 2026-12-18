package dev.zerotap.server.data

import dev.zerotap.server.domain.model.User
import dev.zerotap.server.domain.repository.UserRepository
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class InMemoryUserRepository : UserRepository {
    private val usersById = ConcurrentHashMap<String, User>()
    private val userIdByName = ConcurrentHashMap<String, String>()

    override fun getOrCreate(username: String, passwordSha256: String): User {
        val key = username.trim().lowercase()
        val userId = userIdByName.computeIfAbsent(key) {
            val id = UUID.randomUUID().toString()
            usersById[id] = User(id, username.trim(), passwordSha256)
            id
        }
        return usersById.getValue(userId)
    }

    override fun findById(userId: String): User? = usersById[userId]

    override fun all(): List<User> = usersById.values.toList()

    override fun clear() {
        usersById.clear()
        userIdByName.clear()
    }
}
