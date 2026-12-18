package dev.zerotap.app.data.credential

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetRestoreCredentialOption
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException
import dev.zerotap.app.domain.model.AuthError
import dev.zerotap.app.domain.repository.LogRepository
import dev.zerotap.app.domain.repository.RestoreCredentialStore
import dev.zerotap.app.domain.repository.d
import dev.zerotap.app.domain.repository.e
import dev.zerotap.app.domain.repository.i
import dev.zerotap.app.domain.repository.w
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Restore Credentials helper on top of androidx.credentials.
 *
 * REQUIREMENTS (official doc "Implement Restore Credentials"):
 *  - androidx.credentials:credentials(+ -play-services-auth) >= 1.5.0
 *  - Android 9 (API 28)+ and Google Play services >= 24.22 (242200000)
 *  - For testing: "Google Play" image, Google account and screen lock (PIN/pattern/password);
 *    without them createCredential(cloud) throws E2eeUnavailableException.
 *
 * applicationContext is used: Restore Credentials show no UI, so no
 * Activity is needed (and it can be called from BackupAgent.onRestoreFinished).
 */
class RestoreCredentialManager(
    context: Context,
    private val credentialManager: CredentialManager,
    private val logs: LogRepository,
) : RestoreCredentialStore {

    private val context: Context = context.applicationContext

    // ---------------------------------------------------------------- CREATE
    override suspend fun create(requestJson: String): Result<String> {
        logs.d(TAG, "createCredential(CreateRestoreCredentialRequest, isCloudBackupEnabled=true)")
        return try {
            val response = try {
                credentialManager.createCredential(context, CreateRestoreCredentialRequest(requestJson))
            } catch (e: E2eeUnavailableException) {
                // No cloud backup / no screen lock → device-to-device restore only.
                logs.w(TAG, "E2EE cloud unavailable → retrying with isCloudBackupEnabled=false (D2D)")
                credentialManager.createCredential(
                    context,
                    CreateRestoreCredentialRequest(requestJson, isCloudBackupEnabled = false),
                )
            }
            val json = (response as? CreateRestoreCredentialResponse)?.responseJson
                ?: return Result.failure(AuthError.Unknown(IllegalStateException("Respuesta inesperada: ${response::class.java.simpleName}")))
            logs.i(TAG, "CreateRestoreCredentialResponse received (${json.length} chars)")
            Result.success(json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CreateCredentialProviderConfigurationException) {
            logs.e(TAG, "Provider unavailable (Play services < 24.22?): ${e.message}")
            Result.failure(AuthError.CredentialUnavailable(e))
        } catch (e: Exception) {
            // Includes CreateRestoreCredentialDomException, IllegalArgumentException (invalid requestJson/user.id), etc.
            logs.e(TAG, "createCredential failed: ${e::class.java.simpleName}: ${e.message}")
            Result.failure(AuthError.Credential(e))
        }
    }

    // ---------------------------------------------------------------- GET
    override suspend fun get(authenticationJson: String): Result<String> {
        logs.d(TAG, "getCredential(GetRestoreCredentialOption)")
        return try {
            // IMPORTANT: GetRestoreCredentialOption CANNOT be combined with other CredentialOption
            // (IllegalArgumentException).
            val request = GetCredentialRequest(listOf(GetRestoreCredentialOption(authenticationJson)))
            val response = credentialManager.getCredential(context, request)
            val credential = response.credential
            if (credential is RestoreCredential) {
                logs.i(TAG, "RestoreCredential retrieved (${credential.authenticationResponseJson.length} chars)")
                Result.success(credential.authenticationResponseJson)
            } else {
                Result.failure(AuthError.Unknown(IllegalStateException("Tipo inesperado: ${credential::class.java.simpleName}")))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            logs.w(TAG, "No Restore Credential on this device (NoCredentialException)")
            Result.failure(AuthError.NoRestoreCredential())
        } catch (e: GetCredentialProviderConfigurationException) {
            logs.e(TAG, "Provider unavailable (Play services < 24.22?): ${e.message}")
            Result.failure(AuthError.CredentialUnavailable(e))
        } catch (e: Exception) {
            logs.e(TAG, "getCredential failed: ${e::class.java.simpleName}: ${e.message}")
            Result.failure(AuthError.Credential(e))
        }
    }

    // ---------------------------------------------------------------- CLEAR
    override suspend fun clear(): Result<Unit> {
        logs.d(TAG, "clearCredentialState(TYPE_CLEAR_RESTORE_CREDENTIAL)")
        return try {
            // 1) the active provider's session state  2) the Restore Credential itself
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
            credentialManager.clearCredentialState(
                ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL),
            )
            syncMarker().delete()
            logs.i(TAG, "Restore Credential deleted")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logs.e(TAG, "clearCredentialState failed: ${e::class.java.simpleName}: ${e.message}")
            Result.failure(AuthError.Credential(e))
        }
    }

    // ---------------------------------------------------------------- marker
    // In noBackupFilesDir on purpose: it must NOT be copied by Auto Backup (if it were restored, the
    // new device would believe it already synced the credential).
    override fun markSynced() {
        runCatching { syncMarker().writeText(System.currentTimeMillis().toString()) }
    }

    override fun isMarkedSynced(): Boolean = syncMarker().exists()

    private fun syncMarker() = File(context.noBackupFilesDir, MARKER_FILE)

    private companion object {
        const val TAG = "CredentialManager"
        const val MARKER_FILE = "has_synced_restore_credential"
    }
}
