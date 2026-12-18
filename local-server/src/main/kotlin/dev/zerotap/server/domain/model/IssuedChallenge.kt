package dev.zerotap.server.domain.model

import java.time.Instant

enum class ChallengePurpose { REGISTRATION, AUTHENTICATION }

data class IssuedChallenge(
    val value: String,
    val purpose: ChallengePurpose,
    val userId: String?,
    val expiresAt: Instant,
)
