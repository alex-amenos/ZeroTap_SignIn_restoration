package dev.zerotap.server

import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class User(val userId: String, val username: String, val passwordSha256: String)

class StoredCredential(
    val credentialId: String,
    val userId: String,
    /** Public key in SPKI/DER format if the client included it in the registration response. */
    val publicKeySpki: ByteArray?,
    val registrationResponseJson: String,
    val createdAt: Instant = Instant.now(),
    @Volatile var lastUsedAt: Instant? = null,
)

enum class ChallengePurpose { REGISTRATION, AUTHENTICATION }

data class IssuedChallenge(
    val value: String,
    val purpose: ChallengePurpose,
    val userId: String?,
    val expiresAt: Instant,
)

/** 100% in-memory storage. All collections are thread-safe. */
class InMemoryStore {
    private val usersById = ConcurrentHashMap<String, User>()
    private val userIdByName = ConcurrentHashMap<String, String>()
    private val sessions = ConcurrentHashMap<String, String>() // sessionToken -> userId
    private val credentials = ConcurrentHashMap<String, StoredCredential>() // credentialId -> cred
    private val challenges = ConcurrentHashMap<String, IssuedChallenge>()

    // ----- users -----

    /** Demo: a user's first login creates it; later ones require the same password. */
    fun loginOrCreate(username: String, password: String): User {
        val key = username.trim().lowercase()
        val hash = sha256(password)
        val userId = userIdByName.computeIfAbsent(key) {
            val id = UUID.randomUUID().toString()
            usersById[id] = User(id, username.trim(), hash)
            id
        }
        val user = usersById.getValue(userId)
        if (user.passwordSha256 != hash) {
            throw ApiException(io.ktor.http.HttpStatusCode.Unauthorized, "bad_credentials", "Contraseña incorrecta")
        }
        return user
    }

    fun user(userId: String): User? = usersById[userId]

    // ----- sessions -----

    fun newSession(userId: String): String {
        val token = "sess_" + UUID.randomUUID().toString().replace("-", "")
        sessions[token] = userId
        return token
    }

    fun userForToken(token: String?): User? = token?.let { sessions[it] }?.let { usersById[it] }

    // ----- credentials -----

    fun saveCredential(c: StoredCredential) {
        credentials[c.credentialId] = c
    }

    fun credential(id: String): StoredCredential? = credentials[id]

    fun credentialsOf(userId: String): List<StoredCredential> =
        credentials.values.filter { it.userId == userId }.sortedBy { it.createdAt }

    // ----- challenges -----

    fun issueChallenge(purpose: ChallengePurpose, userId: String?): String {
        purgeExpired()
        val value = WebAuthn.randomChallenge()
        challenges[value] = IssuedChallenge(value, purpose, userId, Instant.now().plus(CHALLENGE_TTL))
        return value
    }

    /** A challenge is valid only once (it is removed when consumed). */
    fun consumeChallenge(value: String, purpose: ChallengePurpose): IssuedChallenge? {
        val c = challenges.remove(value) ?: return null
        if (c.purpose != purpose || Instant.now().isAfter(c.expiresAt)) return null
        return c
    }

    private fun purgeExpired() {
        val now = Instant.now()
        challenges.values.removeIf { now.isAfter(it.expiresAt) }
    }

    // ----- debug -----

    fun snapshot(): DebugSnapshot {
        val users = usersById.values.sortedBy { it.username }.map { u ->
            DebugUser(
                userId = u.userId,
                username = u.username,
                activeSessions = sessions.values.count { it == u.userId },
                credentials = credentialsOf(u.userId).map {
                    DebugCredential(
                        credentialId = it.credentialId,
                        createdAt = it.createdAt.toString(),
                        hasPublicKey = it.publicKeySpki != null,
                        lastUsedAt = it.lastUsedAt?.toString(),
                    )
                },
            )
        }
        return DebugSnapshot(users, challenges.size)
    }

    fun reset() {
        usersById.clear(); userIdByName.clear(); sessions.clear(); credentials.clear(); challenges.clear()
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        val CHALLENGE_TTL: Duration = Duration.ofMinutes(5)
    }
}
