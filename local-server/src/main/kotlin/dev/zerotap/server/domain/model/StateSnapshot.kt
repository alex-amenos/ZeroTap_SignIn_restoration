package dev.zerotap.server.domain.model

/** Read-only view of the in-memory state, used by the debug endpoints. */
data class StateSnapshot(
    val users: List<UserSnapshot>,
    val pendingChallenges: Int,
)

data class UserSnapshot(
    val user: User,
    val activeSessions: Int,
    val credentials: List<StoredCredential>,
)
