package com.mobiledabao.core.logging

import android.util.Log
import com.mobiledabao.core.model.LogicalModuleId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class LogLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR
}

data class StructuredLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val level: LogLevel,
    val module: LogicalModuleId,
    val event: String,
    val detail: String? = null
)

interface LogSink {
    fun append(entry: StructuredLogEntry)
}

class StructuredLogger(
    private val logcatEnabled: Boolean = true,
    private val externalSink: LogSink? = null
) {
    private val _entries = MutableStateFlow<List<StructuredLogEntry>>(emptyList())
    val entries: StateFlow<List<StructuredLogEntry>> = _entries.asStateFlow()

    fun log(
        level: LogLevel,
        module: LogicalModuleId,
        event: String,
        detail: String? = null
    ) {
        val entry = StructuredLogEntry(
            level = level,
            module = module,
            event = event,
            detail = detail
        )
        _entries.update { current ->
            (listOf(entry) + current).take(MAX_IN_MEMORY_LOGS)
        }
        externalSink?.append(entry)

        if (logcatEnabled) {
            val tag = "MD_${module.name}"
            val msg = if (detail.isNullOrBlank()) event else "$event | $detail"
            when (level) {
                LogLevel.DEBUG -> Log.d(tag, msg)
                LogLevel.INFO -> Log.i(tag, msg)
                LogLevel.WARN -> Log.w(tag, msg)
                LogLevel.ERROR -> Log.e(tag, msg)
            }
        }
    }

    fun info(module: LogicalModuleId, event: String, detail: String? = null) =
        log(LogLevel.INFO, module, event, detail)

    fun warn(module: LogicalModuleId, event: String, detail: String? = null) =
        log(LogLevel.WARN, module, event, detail)

    fun error(module: LogicalModuleId, event: String, detail: String? = null) =
        log(LogLevel.ERROR, module, event, detail)

    fun clearInMemory() {
        _entries.value = emptyList()
    }

    companion object {
        private const val MAX_IN_MEMORY_LOGS = 200
    }
}
