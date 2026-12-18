package dev.zerotap.server.domain.repository

import dev.zerotap.server.domain.model.StoredCredential

interface CredentialRepository {
    fun save(credential: StoredCredential)

    fun find(credentialId: String): StoredCredential?

    /** Credentials of [userId], oldest first. */
    fun findByUser(userId: String): List<StoredCredential>

    fun clear()
}
