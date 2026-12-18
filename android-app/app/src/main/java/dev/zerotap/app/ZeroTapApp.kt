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
     * Precaución de la demo: todo lo sensible (DataStore) está excluido del backup, así que sin
     * este fichero el backup de la app podría quedar vacío y no haber nada que restaurar.
     * Con un fichero inofensivo siempre existe un conjunto de datos que dispara
     * BackupAgent.onRestoreFinished(). (En una app real ya tendrás otros datos respaldables.)
     */
    private fun ensureBackupAnchor() {
        runCatching {
            val anchor = File(filesDir, "backup_anchor.txt")
            if (!anchor.exists()) anchor.writeText("zero-tap demo")
        }
    }
}
