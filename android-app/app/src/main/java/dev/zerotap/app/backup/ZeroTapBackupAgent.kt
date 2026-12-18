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
 * "Tier 1" restore (background): the system calls onRestoreFinished() when it finishes
 * restoring the app data on a new device / after reinstalling, usually
 * before the user opens the app → the user opens it already signed in (true Zero-Tap).
 *
 * Con android:fullBackupOnly="true" (see manifest) we do not use key-value backup, so
 * onBackup/onRestore are empty (they are abstract and must be implemented).
 *
 * If this fails or never runs, the "Tier 2" fallback remains: AuthViewModel attempts
 * Zero-Tap when the app opens (LoginRoute → AppStarted).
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
        Log.i(TAG, "onRestoreFinished() → attempting Zero-Tap in the background")
        try {
            // The Application class was already created (Koin started). Never throw from here.
            val zeroTap = GlobalContext.get().get<ZeroTapSignInUseCase>()
            // Docs: block until done; otherwise the process may die before finishing.
            val result = runBlocking(Dispatchers.IO) { withTimeout(TIMEOUT_MS) { zeroTap() } }
            result
                .onSuccess { Log.i(TAG, "Background Zero-Tap OK for ${it.username}") }
                .onFailure { Log.w(TAG, "Background Zero-Tap failed: ${it.message}") }
        } catch (t: Throwable) {
            Log.e(TAG, "onRestoreFinished failed", t)
        }
    }

    private companion object {
        const val TAG = "ZeroTap"
        const val TIMEOUT_MS = 30_000L
    }
}
