package com.oneinbox.app.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import android.content.Context
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY ts DESC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages ORDER BY ts DESC")
    suspend fun all(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun get(id: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE id IN (:ids)")
    suspend fun getMany(ids: List<String>): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE source = :source AND externalId = :externalId LIMIT 1")
    suspend fun byExternal(source: String, externalId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE appId = :appId AND ts BETWEEN :from AND :to")
    suspend fun inWindow(appId: String, from: Long, to: Long): List<MessageEntity>

    @Upsert
    suspend fun upsert(items: List<MessageEntity>)

    @Query("UPDATE messages SET status = :status, back = 0 WHERE id IN (:ids)")
    suspend fun setStatus(ids: List<String>, status: String)

    @Query("UPDATE messages SET snoozeUntil = :until, back = 0 WHERE id IN (:ids)")
    suspend fun setSnooze(ids: List<String>, until: Long?)

    @Query("UPDATE messages SET snoozeUntil = NULL, back = 1, status = 'waiting' WHERE snoozeUntil IS NOT NULL AND snoozeUntil <= :now")
    suspend fun wakeSnoozed(now: Long): Int

    @Query("SELECT MIN(snoozeUntil) FROM messages WHERE snoozeUntil IS NOT NULL")
    suspend fun nextSnooze(): Long?

    @Query("UPDATE messages SET back = 0 WHERE id = :id")
    suspend fun clearBack(id: String)

    @Query("UPDATE messages SET draft = :draft WHERE id = :id")
    suspend fun setDraft(id: String, draft: String)

    @Query("UPDATE messages SET inviteResponse = :response, status = 'replied' WHERE id = :id")
    suspend fun setRsvp(id: String, response: String)

    @Query("DELETE FROM messages WHERE ts < :before AND status != 'waiting' AND snoozeUntil IS NULL")
    suspend fun prune(before: Long): Int

    @Query("DELETE FROM messages WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)

    @Query("DELETE FROM messages WHERE account = :account AND source = :source")
    suspend fun deleteAccount(account: String, source: String)
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rules ORDER BY position")
    fun observe(): Flow<List<RuleEntity>>

    @Upsert
    suspend fun upsert(rule: RuleEntity)

    @Query("DELETE FROM rules WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)
}

@Dao
interface SentDao {
    @Query("SELECT * FROM sent ORDER BY due")
    fun observe(): Flow<List<SentEntity>>

    @Query("SELECT * FROM sent WHERE state = 'OPEN' AND due <= :now")
    suspend fun due(now: Long): List<SentEntity>

    @Query("SELECT * FROM sent WHERE id = :id")
    suspend fun get(id: String): SentEntity?

    @Upsert
    suspend fun upsert(item: SentEntity)
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts")
    fun observe(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts")
    suspend fun all(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun get(id: String): AccountEntity?

    @Upsert
    suspend fun upsert(a: AccountEntity)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE accounts SET health = :health WHERE id = :id")
    suspend fun setHealth(id: String, health: String)

    @Query("UPDATE accounts SET lastSync = :ts, health = 'ok' WHERE id = :id")
    suspend fun synced(id: String, ts: Long)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox WHERE sendAt <= :now ORDER BY sendAt")
    suspend fun due(now: Long): List<OutboxEntity>

    @Query("SELECT MIN(sendAt) FROM outbox")
    suspend fun next(): Long?

    @Upsert
    suspend fun upsert(o: OutboxEntity)

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface KvDao {
    @Query("SELECT value FROM kv WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(e: KvEntity)
}

@Database(
    entities = [MessageEntity::class, RuleEntity::class, SentEntity::class, AccountEntity::class, OutboxEntity::class, KvEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messages(): MessageDao
    abstract fun rules(): RuleDao
    abstract fun sent(): SentDao
    abstract fun accounts(): AccountDao
    abstract fun outbox(): OutboxDao
    abstract fun kv(): KvDao

    companion object {
        fun create(context: Context) =
            Room.databaseBuilder(context, AppDatabase::class.java, "oneinbox.db").build()
    }
}
