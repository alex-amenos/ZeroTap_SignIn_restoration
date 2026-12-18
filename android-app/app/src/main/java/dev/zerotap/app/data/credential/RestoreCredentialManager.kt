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
 * Helper de Restore Credentials sobre androidx.credentials.
 *
 * REQUISITOS (doc oficial "Implement Restore Credentials"):
 *  - androidx.credentials:credentials(+ -play-services-auth) >= 1.5.0
 *  - Android 9 (API 28)+ y Google Play services >= 24.22 (242200000)
 *  - En pruebas: imagen "Google Play", cuenta Google y bloqueo de pantalla (PIN/patrón/contraseña);
 *    sin ellos createCredential(cloud) lanza E2eeUnavailableException.
 *
 * Se usa applicationContext: las Restore Credentials no muestran UI, así que no hace falta una
 * Activity (y permite llamarlo desde BackupAgent.onRestoreFinished).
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
                // Sin backup en la nube / sin bloqueo de pantalla → solo restauración device-to-device.
                logs.w(TAG, "E2EE cloud no disponible → reintento con isCloudBackupEnabled=false (D2D)")
                credentialManager.createCredential(
                    context,
                    CreateRestoreCredentialRequest(requestJson, isCloudBackupEnabled = false),
                )
            }
            val json = (response as? CreateRestoreCredentialResponse)?.responseJson
                ?: return Result.failure(AuthError.Unknown(IllegalStateException("Respuesta inesperada: ${response::class.java.simpleName}")))
            logs.i(TAG, "CreateRestoreCredentialResponse recibido (${json.length} chars)")
            Result.success(json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CreateCredentialProviderConfigurationException) {
            logs.e(TAG, "Proveedor no disponible (¿Play services < 24.22?): ${e.message}")
            Result.failure(AuthError.CredentialUnavailable(e))
        } catch (e: Exception) {
            // Incluye CreateRestoreCredentialDomException, IllegalArgumentException (requestJson/user.id inválido), etc.
            logs.e(TAG, "createCredential falló: ${e::class.java.simpleName}: ${e.message}")
            Result.failure(AuthError.Credential(e))
        }
    }

    // ---------------------------------------------------------------- GET
    override suspend fun get(authenticationJson: String): Result<String> {
        logs.d(TAG, "getCredential(GetRestoreCredentialOption)")
        return try {
            // IMPORTANTE: GetRestoreCredentialOption NO se puede combinar con otras CredentialOption
            // (IllegalArgumentException).
            val request = GetCredentialRequest(listOf(GetRestoreCredentialOption(authenticationJson)))
            val response = credentialManager.getCredential(context, request)
            val credential = response.credential
            if (credential is RestoreCredential) {
                logs.i(TAG, "RestoreCredential obtenida (${credential.authenticationResponseJson.length} chars)")
                Result.success(credential.authenticationResponseJson)
            } else {
                Result.failure(AuthError.Unknown(IllegalStateException("Tipo inesperado: ${credential::class.java.simpleName}")))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            logs.w(TAG, "No hay Restore Credential en este dispositivo (NoCredentialException)")
            Result.failure(AuthError.NoRestoreCredential())
        } catch (e: GetCredentialProviderConfigurationException) {
            logs.e(TAG, "Proveedor no disponible (¿Play services < 24.22?): ${e.message}")
            Result.failure(AuthError.CredentialUnavailable(e))
        } catch (e: Exception) {
            logs.e(TAG, "getCredential falló: ${e::class.java.simpleName}: ${e.message}")
            Result.failure(AuthError.Credential(e))
        }
    }

    // ---------------------------------------------------------------- CLEAR
    override suspend fun clear(): Result<Unit> {
        logs.d(TAG, "clearCredentialState(TYPE_CLEAR_RESTORE_CREDENTIAL)")
        return try {
            // 1) estado de sesión del proveedor activo  2) la Restore Credential en sí
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
            credentialManager.clearCredentialState(
                ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL),
            )
            syncMarker().delete()
            logs.i(TAG, "Restore Credential eliminada")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logs.e(TAG, "clearCredentialState falló: ${e::class.java.simpleName}: ${e.message}")
            Result.failure(AuthError.Credential(e))
        }
    }

    // ---------------------------------------------------------------- marcador
    // En noBackupFilesDir a propósito: NO debe copiarse con Auto Backup (si se restaurase, el
    // dispositivo nuevo creería que ya sincronizó la credencial).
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
