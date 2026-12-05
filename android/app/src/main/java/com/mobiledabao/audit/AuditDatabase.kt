package com.mobiledabao.audit

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

enum class EvidenceConfidence {
    CONFIRMED,
    OBSERVED,
    SUSPECTED,
    NOT_VERIFIED
}

@Entity(tableName = "audit_records")
data class AuditRecordEntity(
    @PrimaryKey val auditId: String,
    val timestampEpochMs: Long,
    val module: String,
    val deviceIdentity: String?,
    val testName: String,
    val testStatus: String,
    val observedEvidence: String,
    val resultSource: String,
    val confidence: String,
    val limitations: String,
    val recommendation: String,
    val appVersion: String,
    val firmwareVersion: String?
)

@Entity(tableName = "log_events")
data class LogEventEntity(
    @PrimaryKey val id: String,
    val timestampEpochMs: Long,
    val level: String,
    val module: String,
    val event: String,
    val detail: String?
)

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_records ORDER BY timestampEpochMs DESC")
    fun observeAll(): Flow<List<AuditRecordEntity>>

    @Query("SELECT * FROM audit_records WHERE module = :module ORDER BY timestampEpochMs DESC")
    fun observeByModule(module: String): Flow<List<AuditRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: AuditRecordEntity)

    @Query("DELETE FROM audit_records")
    suspend fun clearAll()
}

@Dao
interface LogEventDao {
    @Query("SELECT * FROM log_events ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<LogEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: LogEventEntity)

    @Query("DELETE FROM log_events")
    suspend fun clearAll()
}

@Database(
    entities = [AuditRecordEntity::class, LogEventEntity::class],
    version = 1,
    exportSchema = true
)
abstract class MobileDabaoDatabase : RoomDatabase() {
    abstract fun auditDao(): AuditDao
    abstract fun logEventDao(): LogEventDao
}
