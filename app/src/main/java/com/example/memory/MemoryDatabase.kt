package com.example.memory

import android.content.Context
import android.util.Log
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(
    tableName = "memories",
    indices = [
        Index(value = ["userId", "isActive"]),
        Index(value = ["userId", "category", "isActive"]),
        Index(value = ["userId", "topicKey", "isActive"]),
        Index(value = ["userId", "contentHash"])
    ]
)
data class MemoryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val category: String,
    val contentCipher: String,
    val summaryCipher: String,
    val topicKey: String,
    val contentHash: String,
    val semanticVectorEncoded: String,
    val conceptTags: String,
    val importanceScore: Float,
    val confidenceScore: Float,
    val isUserConfirmed: Boolean,
    val isActive: Boolean,
    val supersededById: String? = null,
    val source: String,
    val conversationId: String,
    val retryCount: Int = 0,
    val pendingSync: Boolean = false,
    val integrityChecksum: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val lastAccessedMillis: Long
)

@Entity(
    tableName = "conversation_summaries",
    indices = [
        Index(value = ["userId", "conversationId"], unique = true),
        Index(value = ["userId", "updatedAtMillis"])
    ]
)
data class ConversationSummaryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val conversationId: String,
    val payloadCipher: String,
    val conceptTags: String,
    val semanticVectorEncoded: String,
    val messageCount: Int,
    val integrityChecksum: String,
    val updatedAtMillis: Long
)

@Dao
interface MemoryDao {

    @Query("SELECT * FROM memories WHERE userId = :userId AND isActive = 1 ORDER BY importanceScore DESC, updatedAtMillis DESC LIMIT :limit")
    suspend fun getActiveMemoriesForUser(userId: String, limit: Int = 250): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE userId = :userId ORDER BY updatedAtMillis DESC LIMIT :limit")
    suspend fun getAllMemoriesForUser(userId: String, limit: Int = 400): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE userId = :userId AND topicKey = :topicKey AND isActive = 1")
    suspend fun getActiveByTopicKey(userId: String, topicKey: String): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE userId = :userId AND contentHash = :contentHash AND isActive = 1 LIMIT 1")
    suspend fun findActiveByHash(userId: String, contentHash: String): MemoryEntity?

    @Query("SELECT * FROM memories WHERE userId = :userId AND isActive = 1 AND category IN (:categories) ORDER BY importanceScore DESC, updatedAtMillis DESC LIMIT :limit")
    suspend fun getActiveByCategories(userId: String, categories: List<String>, limit: Int = 40): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(entity: MemoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemories(entities: List<MemoryEntity>)

    @Query("UPDATE memories SET isActive = 0, supersededById = :supersededById, updatedAtMillis = :updatedAtMillis WHERE userId = :userId AND id IN (:ids)")
    suspend fun markSuperseded(userId: String, ids: List<String>, supersededById: String, updatedAtMillis: Long)

    @Query("UPDATE memories SET lastAccessedMillis = :accessedAtMillis WHERE userId = :userId AND id IN (:ids)")
    suspend fun touchAccessed(userId: String, ids: List<String>, accessedAtMillis: Long)

    @Query("DELETE FROM memories WHERE userId = :userId AND id IN (:ids)")
    suspend fun deleteMemoriesByIds(userId: String, ids: List<String>)

    @Transaction
    suspend fun supersedeAndInsert(
        userId: String,
        oldIds: List<String>,
        newEntity: MemoryEntity
    ) {
        if (oldIds.isNotEmpty()) {
            markSuperseded(userId, oldIds, newEntity.id, newEntity.updatedAtMillis)
        }
        upsertMemory(newEntity)
    }

    @Query("SELECT * FROM conversation_summaries WHERE userId = :userId ORDER BY updatedAtMillis DESC LIMIT :limit")
    suspend fun getRecentConversationSummaries(userId: String, limit: Int = 20): List<ConversationSummaryEntity>

    @Query("SELECT * FROM conversation_summaries WHERE userId = :userId AND conversationId = :conversationId LIMIT 1")
    suspend fun getConversationSummary(userId: String, conversationId: String): ConversationSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversationSummary(entity: ConversationSummaryEntity)

    @Query("DELETE FROM conversation_summaries WHERE userId = :userId AND id IN (:ids)")
    suspend fun deleteSummariesByIds(userId: String, ids: List<String>)

    @Query("DELETE FROM memories WHERE userId = :userId")
    suspend fun deleteAllMemoriesForUser(userId: String)

    @Query("DELETE FROM conversation_summaries WHERE userId = :userId")
    suspend fun deleteAllSummariesForUser(userId: String)

    @Query("SELECT COUNT(*) FROM memories WHERE userId = :userId AND isActive = 1")
    suspend fun countActiveMemories(userId: String): Int

    @Query("SELECT COUNT(*) FROM memories WHERE userId = :userId")
    suspend fun countAllMemories(userId: String): Int
}

@Database(
    entities = [
        MemoryEntity::class,
        ConversationSummaryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MyraMemoryDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao

    companion object {
        const val DB_NAME = "myra_long_term_memory.db"
        private const val TAG = "MyraMemoryDatabase"

        /**
         * Placeholder explicit migration list for future schema upgrades without
         * destructive data wipe. Never enables fallbackToDestructiveMigration().
         */
        val ALL_MIGRATIONS: Array<Migration> = emptyArray()

        fun build(context: Context): MyraMemoryDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                MyraMemoryDatabase::class.java,
                DB_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(*ALL_MIGRATIONS)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        try {
                            db.query("PRAGMA quick_check").use { cursor ->
                                if (cursor.moveToFirst()) {
                                    val result = cursor.getString(0)
                                    if (!result.equals("ok", ignoreCase = true)) {
                                        Log.w(TAG, "SQLite quick_check reported: $result")
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Database open check warning: ${e.message}")
                        }
                    }
                })
                .build()
        }
    }
}
