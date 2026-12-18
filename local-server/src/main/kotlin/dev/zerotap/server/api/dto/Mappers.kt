package dev.zerotap.server.api.dto

import dev.zerotap.server.domain.model.StateSnapshot
import dev.zerotap.server.domain.service.LoginResult
import dev.zerotap.server.domain.service.Registration
import dev.zerotap.server.domain.service.RestoreResult

fun LoginResult.toDto() = SessionResponse(user.userId, user.username, sessionToken)

fun RestoreResult.toDto() = SessionResponse(user.userId, user.username, sessionToken, verification.name)

fun Registration.toDto() = RegisterRestoreCredentialResponse(credentialId, userId, publicKeyStored)

fun StateSnapshot.toDto() = DebugSnapshot(
    users = users.map { u ->
        DebugUser(
            userId = u.user.userId,
            username = u.user.username,
            activeSessions = u.activeSessions,
            credentials = u.credentials.map {
                DebugCredential(
                    credentialId = it.credentialId,
                    createdAt = it.createdAt.toString(),
                    hasPublicKey = it.publicKeySpki != null,
                    lastUsedAt = it.lastUsedAt?.toString(),
                )
            },
        )
    },
    pendingChallenges = pendingChallenges,
)
