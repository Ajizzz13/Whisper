package app.whisper.messenger.data

import android.content.Context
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
import app.whisper.messenger.bridge.formatJidLabel
import kotlinx.coroutines.flow.Flow

object ChatCategory {
    const val DIRECT = "direct"
    const val GROUP = "group"
    const val COMMUNITY = "community"
    const val CHANNEL = "channel"
}

@Entity(
    tableName = "chats",
    indices = [Index(value = ["category", "lastMessageAt"])]
)
data class ChatEntity(
    @PrimaryKey val jid: String,
    val displayName: String,
    val isGroup: Boolean,
    val category: String = ChatCategory.DIRECT,
    val parentJid: String = "",
    val isCommunityParent: Boolean = false,
    val isAnnouncement: Boolean = false,
    val avatarUrl: String = "",
    val subtitle: String = "",
    val lastMessage: String,
    val lastMessageAt: Long,
    val lastFromMe: Boolean,
    val lastStatus: String,
    val unreadCount: Int
)

@Entity(
    tableName = "contacts",
    indices = [Index(value = ["name"])]
)
data class ContactEntity(
    @PrimaryKey val jid: String,
    val phone: String = "",
    val name: String = "",
    val pushName: String = "",
    val avatarUrl: String = "",
    val updatedAtMs: Long = 0L
) {
    val bestName: String
        get() = name.ifBlank { pushName }.ifBlank { formatJidLabel(jid) }
}

@Entity(
    tableName = "messages",
    indices = [Index(value = ["chatJid", "timestampMs"])]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatJid: String,
    val senderJid: String,
    val senderName: String,
    val isFromMe: Boolean,
    val body: String,
    val kind: String,
    val timestampMs: Long,
    val status: String
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY lastMessageAt DESC")
    fun observeAll(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE category = :category ORDER BY isCommunityParent DESC, lastMessageAt DESC, displayName ASC")
    fun observeByCategory(category: String): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats")
    suspend fun getAll(): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE jid = :jid LIMIT 1")
    suspend fun getByJid(jid: String): ChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chat: ChatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chats: List<ChatEntity>)

    @Query("UPDATE chats SET unreadCount = 0 WHERE jid = :jid")
    suspend fun clearUnread(jid: String)

    @Query("UPDATE chats SET lastStatus = :status WHERE jid = :jid")
    suspend fun updateLastStatus(jid: String, status: String)

    @Query("UPDATE chats SET avatarUrl = :url WHERE jid = :jid")
    suspend fun updateAvatar(jid: String, url: String)

    @Query("UPDATE chats SET displayName = :name WHERE jid = :jid")
    suspend fun updateDisplayName(jid: String, name: String)

    @Query("UPDATE chats SET subtitle = :subtitle WHERE jid = :jid")
    suspend fun updateSubtitle(jid: String, subtitle: String)

    @Query("DELETE FROM chats")
    suspend fun clearAll()
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY CASE WHEN name != '' THEN 0 ELSE 1 END, LOWER(COALESCE(NULLIF(name, ''), NULLIF(pushName, ''), jid)) ASC")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts")
    suspend fun getAll(): List<ContactEntity>

    @Query("SELECT * FROM contacts WHERE jid = :jid LIMIT 1")
    suspend fun getByJid(jid: String): ContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(contacts: List<ContactEntity>)

    @Query("UPDATE contacts SET avatarUrl = :url WHERE jid = :jid")
    suspend fun updateAvatar(jid: String, url: String)

    @Query("DELETE FROM contacts")
    suspend fun clearAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chatJid = :chatJid ORDER BY timestampMs ASC")
    fun observeChat(chatJid: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE messages SET status = :status WHERE chatJid = :chatJid AND id IN (:ids)")
    suspend fun updateStatuses(chatJid: String, ids: List<String>, status: String)

    @Query("SELECT id FROM messages WHERE chatJid = :chatJid AND isFromMe = 0 AND status != 'read' ORDER BY timestampMs DESC LIMIT 30")
    suspend fun getUnreadIncomingIds(chatJid: String): List<String>

    @Query("SELECT senderJid FROM messages WHERE chatJid = :chatJid AND isFromMe = 0 ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLatestIncomingSender(chatJid: String): String?

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}

@Database(
    entities = [ChatEntity::class, ContactEntity::class, MessageEntity::class],
    version = 2,
    exportSchema = false
)
abstract class WhisperDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun contactDao(): ContactDao
    abstract fun messageDao(): MessageDao

    companion object {
        @Volatile
        private var INSTANCE: WhisperDatabase? = null

        fun getInstance(context: Context): WhisperDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WhisperDatabase::class.java,
                    "whisper_local.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
