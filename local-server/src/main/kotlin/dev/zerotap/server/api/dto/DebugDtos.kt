package dev.zerotap.server.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class DebugCredential(
    val credentialId: String,
    val createdAt: String,
    val hasPublicKey: Boolean,
    val lastUsedAt: String?,
)

@Serializable
data class DebugUser(
    val userId: String,
    val username: String,
    val activeSessions: Int,
    val credentials: List<DebugCredential>,
)

@Serializable
data class DebugSnapshot(
    val users: List<DebugUser>,
    val pendingChallenges: Int,
)
