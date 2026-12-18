package dev.zerotap.server.domain.model

import java.time.Instant

class StoredCredential(
    val credentialId: String,
    val userId: String,
    /** Public key in SPKI/DER format if the client included it in the registration response. */
    val publicKeySpki: ByteArray?,
    val registrationResponseJson: String,
    val createdAt: Instant = Instant.now(),
    @Volatile var lastUsedAt: Instant? = null,
)
