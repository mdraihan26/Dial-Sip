package com.example.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "call_history")
data class CallLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val callId: String,
    val number: String,
    val displayName: String,
    val direction: String, // "INCOMING", "OUTGOING", "MISSED", "REJECTED"
    val timestampMs: Long,
    val durationSec: Int,
    val codec: String = "PCMU",
    val isSpam: Boolean = false,
    val endReason: String = "",
    val recordingPath: String? = null
)

@Entity(tableName = "contacts")
data class LocalContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val number: String,
    val label: String = "SIP",
    val photoUri: String? = null,
    val isFavorite: Boolean = false,
    val isDeviceSynced: Boolean = false
)

@Entity(tableName = "blocked_numbers")
data class BlockedNumberEntity(
    @PrimaryKey val number: String,
    val label: String = "",
    val reason: String = "Blocked", // "Blocked" or "Spam"
    val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "spam_reports")
data class SpamReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val number: String,
    val category: String,
    val reportedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface CallLogDao {
    @Query("SELECT * FROM call_history ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<CallLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: CallLogEntity)

    @Query("DELETE FROM call_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM call_history")
    suspend fun clearAll()
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY isFavorite DESC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<LocalContactEntity>>

    @Query("SELECT * FROM contacts WHERE isFavorite = 1 ORDER BY name COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<LocalContactEntity>>

    @Query("SELECT * FROM contacts")
    suspend fun getAllOnce(): List<LocalContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(contact: LocalContactEntity): Long

    @Query("UPDATE contacts SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("DELETE FROM contacts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM contacts WHERE isDeviceSynced = 1")
    suspend fun clearDeviceSynced()
}

@Dao
interface BlockSpamDao {
    @Query("SELECT * FROM blocked_numbers ORDER BY addedAtMs DESC")
    fun observeBlocked(): Flow<List<BlockedNumberEntity>>

    @Query("SELECT * FROM spam_reports ORDER BY reportedAtMs DESC")
    fun observeSpamReports(): Flow<List<SpamReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun blockNumber(entity: BlockedNumberEntity)

    @Query("DELETE FROM blocked_numbers WHERE number = :number")
    suspend fun unblockNumber(number: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpamReport(report: SpamReportEntity)
}

@Database(
    entities = [
        CallLogEntity::class,
        LocalContactEntity::class,
        BlockedNumberEntity::class,
        SpamReportEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class DialSipDatabase : RoomDatabase() {
    abstract fun callLogDao(): CallLogDao
    abstract fun contactDao(): ContactDao
    abstract fun blockSpamDao(): BlockSpamDao
}
