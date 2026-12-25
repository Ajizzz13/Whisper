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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    val unreadCount: Int,
    val lastScrollMessageId: String = "",
    val lastScrollOffsetPx: Int = 0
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
    tableName = "lid_pn_map",
    indices = [Index(value = ["pnJid"])]
)
data class LidPnEntity(
    @PrimaryKey val lidJid: String,
    val pnJid: String
)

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
    val status: String,
    val mediaMetaJson: String = "",
    val mediaLocalPath: String = "",
    val quotedId: String = "",
    val quotedSenderJid: String = "",
    val quotedSenderName: String = "",
    val quotedBody: String = "",
    val mentionedJidsJson: String = ""
)

@Entity(
    tableName = "stickers",
    indices = [Index(value = ["createdAtMs"])]
)
data class StickerEntity(
    @PrimaryKey val id: String,
    val filePath: String,
    val packId: String = "",
    val packName: String = "",
    val author: String = "",
    val emojis: String = "",
    val isAnimated: Boolean = false,
    val isCustom: Boolean = false,
    val createdAtMs: Long = 0L
)

@Entity(
    tableName = "stories",
    indices = [Index(value = ["senderJid", "timestampMs"])]
)
data class StoryEntity(
    @PrimaryKey val id: String,
    val senderJid: String,
    val senderPn: String = "",
    val senderName: String = "",
    val isFromMe: Boolean = false,
    val kind: String = "text",
    val body: String = "",
    val mediaMetaJson: String = "",
    val mediaLocalPath: String = "",
    val bgArgb: Int = 0,
    val timestampMs: Long = 0L,
    val viewed: Boolean = false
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

    @Query("UPDATE chats SET lastScrollMessageId = :messageId, lastScrollOffsetPx = :offsetPx WHERE jid = :jid")
    suspend fun updateScrollPosition(jid: String, messageId: String, offsetPx: Int)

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
interface LidPnDao {
    @Query("SELECT * FROM lid_pn_map")
    fun observeAll(): Flow<List<LidPnEntity>>

    @Query("SELECT * FROM lid_pn_map")
    suspend fun getAll(): List<LidPnEntity>

    @Query("SELECT pnJid FROM lid_pn_map WHERE lidJid = :lidJid LIMIT 1")
    suspend fun getPnForLid(lidJid: String): String?

    @Query("SELECT lidJid FROM lid_pn_map WHERE pnJid = :pnJid")
    suspend fun getLidsForPn(pnJid: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LidPnEntity>)

    @Query("DELETE FROM lid_pn_map")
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

    @Query("UPDATE messages SET mediaLocalPath = :path WHERE id = :id")
    suspend fun updateMediaLocalPath(id: String, path: String)

    @Query("SELECT id FROM messages WHERE chatJid = :chatJid AND isFromMe = 0 AND status != 'read' ORDER BY timestampMs DESC LIMIT 30")
    suspend fun getUnreadIncomingIds(chatJid: String): List<String>

    @Query("SELECT senderJid FROM messages WHERE chatJid = :chatJid AND isFromMe = 0 ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLatestIncomingSender(chatJid: String): String?

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}

@Dao
interface StoryDao {
    @Query("SELECT * FROM stories WHERE timestampMs >= :cutoffMs ORDER BY timestampMs DESC")
    fun observeRecent(cutoffMs: Long): Flow<List<StoryEntity>>

    @Query("SELECT * FROM stories WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): StoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(story: StoryEntity)

    @Query("DELETE FROM stories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE stories SET mediaLocalPath = :path WHERE id = :id")
    suspend fun updateMediaLocalPath(id: String, path: String)

    @Query("UPDATE stories SET viewed = 1 WHERE id = :id")
    suspend fun markViewed(id: String)

    @Query("DELETE FROM stories WHERE timestampMs < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query("DELETE FROM stories")
    suspend fun clearAll()
}

@Dao
interface StickerDao {
    @Query("SELECT * FROM stickers ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<StickerEntity>>

    @Query("SELECT * FROM stickers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): StickerEntity?

    @Query("SELECT * FROM stickers WHERE filePath = :filePath LIMIT 1")
    suspend fun getByFilePath(filePath: String): StickerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(sticker: StickerEntity)

    @Query("DELETE FROM stickers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM stickers")
    suspend fun clearAll()
}

@Database(
    entities = [
        ChatEntity::class,
        ContactEntity::class,
        LidPnEntity::class,
        MessageEntity::class,
        StoryEntity::class,
        StickerEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class WhisperDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun contactDao(): ContactDao
    abstract fun lidPnDao(): LidPnDao
    abstract fun messageDao(): MessageDao
    abstract fun storyDao(): StoryDao
    abstract fun stickerDao(): StickerDao

    companion object {
        @Volatile
        private var INSTANCE: WhisperDatabase? = null

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chats ADD COLUMN lastScrollMessageId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chats ADD COLUMN lastScrollOffsetPx INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN quotedId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN quotedSenderJid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN quotedSenderName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN quotedBody TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN mentionedJidsJson TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS stickers (
                        id TEXT NOT NULL PRIMARY KEY,
                        filePath TEXT NOT NULL,
                        packId TEXT NOT NULL DEFAULT '',
                        packName TEXT NOT NULL DEFAULT '',
                        author TEXT NOT NULL DEFAULT '',
                        emojis TEXT NOT NULL DEFAULT '',
                        isAnimated INTEGER NOT NULL DEFAULT 0,
                        isCustom INTEGER NOT NULL DEFAULT 0,
                        createdAtMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_stickers_createdAtMs ON stickers(createdAtMs)")
            }
        }

        fun getInstance(context: Context): WhisperDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WhisperDatabase::class.java,
                    "whisper_local.db"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
