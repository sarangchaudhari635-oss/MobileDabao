package com.mobiledabao.audit

import com.mobiledabao.core.error.AppError
import com.mobiledabao.core.error.ErrorHandler
import com.mobiledabao.core.logging.LogSink
import com.mobiledabao.core.logging.StructuredLogEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class AuditRepository(
    private val auditDao: AuditDao,
    private val logEventDao: LogEventDao,
    private val errorHandler: ErrorHandler
) : LogSink {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val auditRecords: Flow<List<AuditRecordEntity>> = auditDao.observeAll()
    val persistedLogs: Flow<List<LogEventEntity>> = logEventDao.observeRecent()

    override fun append(entry: StructuredLogEntry) {
        ioScope.launch {
            try {
                logEventDao.insert(
                    LogEventEntity(
                        id = entry.id,
                        timestampEpochMs = entry.timestampEpochMs,
                        level = entry.level.name,
                        module = entry.module.name,
                        event = entry.event,
                        detail = entry.detail
                    )
                )
            } catch (t: Throwable) {
                errorHandler.report(
                    AppError.Database("Failed to persist structured log event", t.message)
                )
            }
        }
    }

    suspend fun clearLogs() {
        try {
            logEventDao.clearAll()
        } catch (t: Throwable) {
            errorHandler.report(AppError.Database("Failed to clear logs", t.message))
        }
    }
}
