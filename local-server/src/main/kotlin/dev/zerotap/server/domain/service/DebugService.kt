package dev.zerotap.server.domain.service

import dev.zerotap.server.domain.model.StateSnapshot
import dev.zerotap.server.domain.model.UserSnapshot
import dev.zerotap.server.domain.repository.ChallengeRepository
import dev.zerotap.server.domain.repository.CredentialRepository
import dev.zerotap.server.domain.repository.SessionRepository
import dev.zerotap.server.domain.repository.UserRepository

/** Debug helpers: inspect and wipe the in-memory state. */
class DebugService(
    private val users: UserRepository,
    private val sessions: SessionRepository,
    private val credentials: CredentialRepository,
    private val challenges: ChallengeRepository,
) {
    fun snapshot(): StateSnapshot = StateSnapshot(
        users = users.all().sortedBy { it.username }.map { u ->
            UserSnapshot(u, sessions.countFor(u.userId), credentials.findByUser(u.userId))
        },
        pendingChallenges = challenges.pendingCount(),
    )

    fun reset() {
        users.clear()
        sessions.clear()
        credentials.clear()
        challenges.clear()
    }
}
