package dev.zerotap.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.zerotap.app.domain.model.AuthMethod
import dev.zerotap.app.domain.model.DEFAULT_SERVER_URL
import dev.zerotap.app.domain.model.Session
import dev.zerotap.app.domain.repository.SessionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// File: files/datastore/session.preferences_pb  → excluded from the backup (see data_extraction_rules.xml).
private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "session")

class SessionRepositoryImpl(context: Context) : SessionRepository {
    private val store = context.applicationContext.sessionDataStore

    override val session: Flow<Session?> = store.data.map { it.toSession() }

    override suspend fun currentSession(): Session? = session.first()

    override suspend fun save(session: Session) {
        store.edit {
            it[USER_ID] = session.userId
            it[USERNAME] = session.username
            it[TOKEN] = session.sessionToken
            it[AUTH_METHOD] = session.authMethod.name
        }
    }

    override suspend fun clearSession() {
        store.edit {
            it.remove(USER_ID); it.remove(USERNAME); it.remove(TOKEN); it.remove(AUTH_METHOD)
        }
    }

    override suspend fun serverUrl(): String = store.data.first()[SERVER_URL] ?: DEFAULT_SERVER_URL

    override suspend fun setServerUrl(url: String) {
        store.edit { it[SERVER_URL] = url }
    }

    private fun Preferences.toSession(): Session? {
        val userId = this[USER_ID] ?: return null
        val token = this[TOKEN] ?: return null
        return Session(
            userId = userId,
            username = this[USERNAME].orEmpty(),
            sessionToken = token,
            authMethod = this[AUTH_METHOD]
                ?.let { runCatching { AuthMethod.valueOf(it) }.getOrNull() }
                ?: AuthMethod.MANUAL_LOGIN,
        )
    }

    private companion object {
        val USER_ID = stringPreferencesKey("user_id")
        val USERNAME = stringPreferencesKey("username")
        val TOKEN = stringPreferencesKey("session_token")
        val AUTH_METHOD = stringPreferencesKey("auth_method")
        val SERVER_URL = stringPreferencesKey("server_url")
    }
}
