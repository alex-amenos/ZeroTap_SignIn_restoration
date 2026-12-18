package dev.zerotap.server.data

import dev.zerotap.server.domain.model.StoredCredential
import dev.zerotap.server.domain.repository.CredentialRepository
import java.util.concurrent.ConcurrentHashMap

class InMemoryCredentialRepository : CredentialRepository {
    private val credentials = ConcurrentHashMap<String, StoredCredential>() // credentialId -> cred

    override fun save(credential: StoredCredential) {
        credentials[credential.credentialId] = credential
    }

    override fun find(credentialId: String): StoredCredential? = credentials[credentialId]

    override fun findByUser(userId: String): List<StoredCredential> =
        credentials.values.filter { it.userId == userId }.sortedBy { it.createdAt }

    override fun clear() = credentials.clear()
}
