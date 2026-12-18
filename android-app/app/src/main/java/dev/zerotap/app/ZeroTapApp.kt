package dev.zerotap.app

import android.app.Application
import dev.zerotap.app.di.appModules
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import java.io.File

class ZeroTapApp : Application() {

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidLogger()
            androidContext(this@ZeroTapApp)
            modules(appModules)
        }
        ensureBackupAnchor()
    }

    /**
     * Demo precaution: everything sensitive (DataStore) is excluded from the backup, so without
     * this file the app's backup could end up empty and there would be nothing to restore.
     * With a harmless file there is always a data set that triggers
     * BackupAgent.onRestoreFinished(). (In a real app you will already have other backup-able data.)
     */
    private fun ensureBackupAnchor() {
        runCatching {
            val anchor = File(filesDir, "backup_anchor.txt")
            if (!anchor.exists()) anchor.writeText("zero-tap demo")
        }
    }
}
