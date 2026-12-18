package dev.zerotap.app.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.os.ParcelFileDescriptor
import android.util.Log
import dev.zerotap.app.domain.usecase.ZeroTapSignInUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.koin.core.context.GlobalContext

/**
 * Restauración "Tier 1" (segundo plano): el sistema llama a onRestoreFinished() cuando termina
 * de restaurar los datos de la app en un dispositivo nuevo / tras reinstalar, normalmente
 * antes de que el usuario abra la app → el usuario la abre ya autenticado (Zero-Tap real).
 *
 * Con android:fullBackupOnly="true" (ver manifest) no usamos backup clave-valor, por eso
 * onBackup/onRestore están vacíos (son abstractos, hay que implementarlos).
 *
 * Si esto falla o no llega a ejecutarse, queda el fallback "Tier 2": AuthViewModel intenta
 * Zero-Tap al abrir la app (LoginRoute → AppStarted).
 */
class ZeroTapBackupAgent : BackupAgent() {

    override fun onBackup(
        oldState: ParcelFileDescriptor?,
        data: BackupDataOutput?,
        newState: ParcelFileDescriptor?,
    ) = Unit

    override fun onRestore(
        data: BackupDataInput?,
        appVersionCode: Int,
        newState: ParcelFileDescriptor?,
    ) = Unit

    override fun onRestoreFinished() {
        super.onRestoreFinished()
        Log.i(TAG, "onRestoreFinished() → intentando Zero-Tap en segundo plano")
        try {
            // La clase Application ya se creó (Koin iniciado). Nunca lanzar desde aquí.
            val zeroTap = GlobalContext.get().get<ZeroTapSignInUseCase>()
            // Doc: bloquear hasta terminar; si no, el proceso puede morir antes de acabar.
            val result = runBlocking(Dispatchers.IO) { withTimeout(TIMEOUT_MS) { zeroTap() } }
            result
                .onSuccess { Log.i(TAG, "Zero-Tap en segundo plano OK para ${it.username}") }
                .onFailure { Log.w(TAG, "Zero-Tap en segundo plano falló: ${it.message}") }
        } catch (t: Throwable) {
            Log.e(TAG, "onRestoreFinished falló", t)
        }
    }

    private companion object {
        const val TAG = "ZeroTap"
        const val TIMEOUT_MS = 30_000L
    }
}
