package dev.zerotap.app.data.repository

import android.util.Log
import dev.zerotap.app.domain.model.LogEntry
import dev.zerotap.app.domain.model.LogLevel
import dev.zerotap.app.domain.repository.LogRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** Buffer circular en memoria (máx. 300 líneas) + espejo en Logcat bajo el tag "ZeroTap". */
class InMemoryLogRepository : LogRepository {
    private val ids = AtomicLong()
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    override val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    override fun log(level: LogLevel, tag: String, message: String) {
        val priority = when (level) {
            LogLevel.DEBUG -> Log.DEBUG
            LogLevel.INFO -> Log.INFO
            LogLevel.WARN -> Log.WARN
            LogLevel.ERROR -> Log.ERROR
        }
        Log.println(priority, LOGCAT_TAG, "[$tag] $message")
        val entry = LogEntry(ids.incrementAndGet(), System.currentTimeMillis(), level, tag, message)
        _entries.update { (it + entry).takeLast(MAX_ENTRIES) }
    }

    override fun clear() {
        _entries.value = emptyList()
    }

    private companion object {
        const val LOGCAT_TAG = "ZeroTap"
        const val MAX_ENTRIES = 300
    }
}
