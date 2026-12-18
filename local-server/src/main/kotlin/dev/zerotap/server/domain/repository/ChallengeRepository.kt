package dev.zerotap.server.domain.repository

import dev.zerotap.server.domain.model.ChallengePurpose
import dev.zerotap.server.domain.model.IssuedChallenge

interface ChallengeRepository {
    /** Stores [challenge], dropping expired ones first. */
    fun save(challenge: IssuedChallenge)

    /**
     * Single use: removes the challenge, and returns it only when its purpose is [purpose]
     * and it has not expired.
     */
    fun consume(value: String, purpose: ChallengePurpose): IssuedChallenge?

    fun pendingCount(): Int

    fun clear()
}
