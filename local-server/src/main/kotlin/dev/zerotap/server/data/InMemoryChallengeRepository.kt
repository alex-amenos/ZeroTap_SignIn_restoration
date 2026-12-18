package dev.zerotap.server.data

import dev.zerotap.server.domain.model.ChallengePurpose
import dev.zerotap.server.domain.model.IssuedChallenge
import dev.zerotap.server.domain.repository.ChallengeRepository
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class InMemoryChallengeRepository : ChallengeRepository {
    private val challenges = ConcurrentHashMap<String, IssuedChallenge>()

    override fun save(challenge: IssuedChallenge) {
        purgeExpired()
        challenges[challenge.value] = challenge
    }

    override fun consume(value: String, purpose: ChallengePurpose): IssuedChallenge? {
        val c = challenges.remove(value) ?: return null
        if (c.purpose != purpose || Instant.now().isAfter(c.expiresAt)) return null
        return c
    }

    override fun pendingCount(): Int = challenges.size

    override fun clear() = challenges.clear()

    private fun purgeExpired() {
        val now = Instant.now()
        challenges.values.removeIf { now.isAfter(it.expiresAt) }
    }
}
