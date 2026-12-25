package app.whisper.messenger.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.whisper.messenger.MainActivity
import app.whisper.messenger.R
import app.whisper.messenger.WhisperApp
import app.whisper.messenger.bridge.WhisperCallback
import app.whisper.messenger.bridge.WhisperEvent
import app.whisper.messenger.bridge.WhisperNative
import app.whisper.messenger.bridge.classifyJid
import app.whisper.messenger.bridge.formatJidLabel
import app.whisper.messenger.bridge.parseWhisperEvent
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.DeviceContactsLoader
import app.whisper.messenger.data.MessageEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ConcurrentHashMap

enum class ConnectionPhase {
    INITIALIZING,
    PAIRING_REQUIRED,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    ERROR
}

data class EngineUiState(
    val phase: ConnectionPhase = ConnectionPhase.INITIALIZING,
    val statusMessage: String = "Menyiapkan core Whisper",
    val qrCode: String? = null,
    val pairCode: String? = null,
    val pairCodeError: String? = null,
    val pairCodeLoading: Boolean = false,
    val selfPn: String? = null,
    val selfName: String = "",
    val historySyncing: Boolean = false,
    val presenceByChat: Map<String, String> = emptyMap(),
    val activeChatJid: String? = null
)

object WhisperEngineHub {
    private val _state = MutableStateFlow(EngineUiState())
    val state: StateFlow<EngineUiState> = _state.asStateFlow()

    internal fun updateState(transform: (EngineUiState) -> EngineUiState) {
        _state.update(transform)
    }

    fun setActiveChat(chatJid: String?) {
        _state.update { it.copy(activeChatJid = chatJid) }
    }

    fun setPairCodeLoading(loading: Boolean) {
        _state.update { it.copy(pairCodeLoading = loading, pairCodeError = null) }
    }
}

class WhisperService : Service(), WhisperCallback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requestedAvatars = ConcurrentHashMap.newKeySet<String>()
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat("Menghubungkan WhatsApp")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                WhisperNative.nativeShutdown()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                started = false
                bootNativeEngine()
            }
            else -> {
                if (!started) {
                    bootNativeEngine()
                }
            }
        }
        return START_STICKY
    }

    private fun bootNativeEngine() {
        started = true
        WhisperEngineHub.updateState {
            it.copy(phase = ConnectionPhase.INITIALIZING, statusMessage = "Memuat modul Rust")
        }

        scope.launch {
            if (!WhisperNative.ensureLoaded()) {
                WhisperEngineHub.updateState {
                    it.copy(
                        phase = ConnectionPhase.ERROR,
                        statusMessage = "Library libwhisper_core.so tidak ditemukan di APK ini."
                    )
                }
                updateForegroundNotification("Gagal memuat core")
                return@launch
            }

            val dataDir = File(filesDir, "wa_session").apply { mkdirs() }
            val ok = WhisperNative.nativeInit(dataDir.absolutePath, this@WhisperService)
            if (!ok && WhisperEngineHub.state.value.phase != ConnectionPhase.ERROR) {
                WhisperEngineHub.updateState {
                    it.copy(
                        phase = ConnectionPhase.ERROR,
                        statusMessage = "Gagal menginisialisasi sesi whatsapp-rust."
                    )
                }
                updateForegroundNotification("Koneksi gagal")
            }
        }
    }

    override fun onNativeEvent(json: String) {
        val event = parseWhisperEvent(json) ?: return
        scope.launch {
            handleEvent(event)
        }
    }

    private fun requestAvatarOnce(jid: String, category: String, isCommunityParent: Boolean) {
        if (category == ChatCategory.CHANNEL || jid.endsWith("@newsletter")) return
        if (requestedAvatars.add(jid)) {
            WhisperNative.nativeFetchAvatar(jid, category, isCommunityParent)
        }
    }

    private suspend fun handleEvent(event: WhisperEvent) {
        val app = application as WhisperApp
        val chatDao = app.database.chatDao()
        val contactDao = app.database.contactDao()
        val messageDao = app.database.messageDao()

        when (event) {
            is WhisperEvent.Status -> {
                when (event.state) {
                    "connecting" -> {
                        WhisperEngineHub.updateState {
                            it.copy(phase = ConnectionPhase.CONNECTING, statusMessage = event.message)
                        }
                        updateForegroundNotification("Menghubungkan")
                    }
                    "disconnected" -> {
                        WhisperEngineHub.updateState {
                            it.copy(
                                phase = ConnectionPhase.DISCONNECTED,
                                statusMessage = event.message,
                                historySyncing = false
                            )
                        }
                        updateForegroundNotification("Terputus, mencoba ulang")
                    }
                }
            }
            is WhisperEvent.QrCode -> {
                WhisperEngineHub.updateState {
                    it.copy(
                        phase = ConnectionPhase.PAIRING_REQUIRED,
                        qrCode = event.code,
                        statusMessage = "Pindai kode QR dari WhatsApp utama"
                    )
                }
                updateForegroundNotification("Menunggu penautan perangkat")
            }
            is WhisperEvent.PairCode -> {
                WhisperEngineHub.updateState {
                    it.copy(
                        phase = ConnectionPhase.PAIRING_REQUIRED,
                        pairCode = event.code,
                        pairCodeError = null,
                        pairCodeLoading = false,
                        statusMessage = "Masukkan kode penautan di WhatsApp utama"
                    )
                }
            }
            is WhisperEvent.PairCodeError -> {
                WhisperEngineHub.updateState {
                    it.copy(
                        pairCodeLoading = false,
                        pairCodeError = event.error.ifBlank { "Gagal membuat kode penautan" }
                    )
                }
            }
            is WhisperEvent.PairSuccess -> {
                WhisperEngineHub.updateState {
                    it.copy(
                        phase = ConnectionPhase.CONNECTING,
                        qrCode = null,
                        pairCode = null,
                        pairCodeLoading = false,
                        selfPn = event.id,
                        statusMessage = "Perangkat tertaut, membuka sesi"
                    )
                }
            }
            is WhisperEvent.Connected -> {
                WhisperEngineHub.updateState {
                    it.copy(
                        phase = ConnectionPhase.CONNECTED,
                        qrCode = null,
                        pairCode = null,
                        pairCodeError = null,
                        pairCodeLoading = false,
                        selfPn = event.pn ?: it.selfPn,
                        selfName = event.pushName,
                        statusMessage = "Terhubung"
                    )
                }
                updateForegroundNotification("Terhubung")
                // Auto-import saved device contacts once connected if permission is already granted.
                if (DeviceContactsLoader.hasPermission(this)) {
                    syncDeviceContactsIntoDb(contactDao, chatDao)
                }
            }
            is WhisperEvent.LoggedOut -> {
                requestedAvatars.clear()
                chatDao.clearAll()
                contactDao.clearAll()
                messageDao.clearAll()
                File(filesDir, "wa_session/whatsapp.db").delete()
                WhisperEngineHub.updateState {
                    EngineUiState(
                        phase = ConnectionPhase.PAIRING_REQUIRED,
                        statusMessage = "Sesi keluar. Tautkan kembali perangkat ini."
                    )
                }
                updateForegroundNotification("Sesi keluar")
            }
            is WhisperEvent.Message -> {
                val isViewingChat = WhisperEngineHub.state.value.activeChatJid == event.chatJid
                val status = if (event.isFromMe) "sent" else "delivered"
                messageDao.upsert(
                    MessageEntity(
                        id = event.id,
                        chatJid = event.chatJid,
                        senderJid = event.senderJid,
                        senderName = event.pushName,
                        isFromMe = event.isFromMe,
                        body = event.body,
                        kind = event.kind,
                        timestampMs = event.timestampMs,
                        status = status
                    )
                )

                val existing = chatDao.getByJid(event.chatJid)
                val resolvedCategory = when {
                    event.chatJid.endsWith("@newsletter") -> ChatCategory.CHANNEL
                    existing?.category == ChatCategory.COMMUNITY -> ChatCategory.COMMUNITY
                    event.category == ChatCategory.COMMUNITY -> ChatCategory.COMMUNITY
                    event.category == ChatCategory.CHANNEL -> ChatCategory.CHANNEL
                    event.category == ChatCategory.GROUP || event.isGroup -> ChatCategory.GROUP
                    else -> classifyJid(event.chatJid)
                }
                val isGroupLike = resolvedCategory == ChatCategory.GROUP ||
                    resolvedCategory == ChatCategory.COMMUNITY

                val contact = if (resolvedCategory == ChatCategory.DIRECT) {
                    contactDao.getByJid(event.chatJid)
                } else {
                    null
                }

                // Never overwrite group, community, or channel titles with a sender pushName.
                val label = when {
                    resolvedCategory == ChatCategory.DIRECT -> {
                        when {
                            contact != null && contact.name.isNotBlank() -> contact.name
                            !event.isFromMe && event.pushName.isNotBlank() -> event.pushName
                            existing != null && !isFallbackLabel(existing.displayName, event.chatJid) -> existing.displayName
                            contact != null && contact.pushName.isNotBlank() -> contact.pushName
                            else -> formatJidLabel(event.chatJid)
                        }
                    }
                    existing != null && !isFallbackLabel(existing.displayName, event.chatJid) -> existing.displayName
                    else -> formatJidLabel(event.chatJid)
                }

                val unread = when {
                    event.isFromMe || isViewingChat -> 0
                    else -> (existing?.unreadCount ?: 0) + 1
                }

                val lastTimestamp = maxOf(event.timestampMs, existing?.lastMessageAt ?: 0L)
                val isNewest = event.timestampMs >= (existing?.lastMessageAt ?: 0L)
                chatDao.upsert(
                    ChatEntity(
                        jid = event.chatJid,
                        displayName = label,
                        isGroup = isGroupLike,
                        category = resolvedCategory,
                        parentJid = existing?.parentJid.orEmpty(),
                        isCommunityParent = existing?.isCommunityParent ?: false,
                        isAnnouncement = existing?.isAnnouncement ?: false,
                        avatarUrl = existing?.avatarUrl.orEmpty().ifBlank { contact?.avatarUrl.orEmpty() },
                        subtitle = existing?.subtitle.orEmpty(),
                        lastMessage = if (isNewest) event.body else existing?.lastMessage.orEmpty(),
                        lastMessageAt = lastTimestamp,
                        lastFromMe = if (isNewest) event.isFromMe else (existing?.lastFromMe ?: false),
                        lastStatus = if (isNewest) status else existing?.lastStatus.orEmpty(),
                        unreadCount = unread
                    )
                )

                // Store direct sender pushName so the contact picker stays populated.
                if (resolvedCategory == ChatCategory.DIRECT && !event.isFromMe && event.pushName.isNotBlank()) {
                    contactDao.upsert(
                        ContactEntity(
                            jid = event.chatJid,
                            phone = event.chatJid.substringBefore("@"),
                            name = contact?.name.orEmpty(),
                            pushName = event.pushName,
                            avatarUrl = contact?.avatarUrl.orEmpty(),
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                }

                if (existing?.avatarUrl.isNullOrBlank()) {
                    requestAvatarOnce(
                        jid = event.chatJid,
                        category = resolvedCategory,
                        isCommunityParent = existing?.isCommunityParent ?: false
                    )
                }

                // Channels stay separated and silent from direct chat notifications.
                if (!event.isFromMe && !isViewingChat && resolvedCategory != ChatCategory.CHANNEL) {
                    postMessageNotification(event.chatJid, label, event.body)
                }
                if (!event.isFromMe && isViewingChat && resolvedCategory != ChatCategory.CHANNEL) {
                    val sender = if (isGroupLike) event.senderJid else ""
                    val idsJson = JSONArray(listOf(event.id)).toString()
                    WhisperNative.nativeMarkRead(event.chatJid, sender, idsJson)
                }
            }
            is WhisperEvent.GroupsMeta -> {
                val existingByJid = chatDao.getAll().associateBy { it.jid }
                val parentNames = mutableMapOf<String, String>()
                existingByJid.values.forEach { chat ->
                    if (chat.isCommunityParent && !isFallbackLabel(chat.displayName, chat.jid)) {
                        parentNames[chat.jid] = chat.displayName
                    }
                }
                event.items.forEach { item ->
                    if (item.isCommunityParent && item.name.isNotBlank()) {
                        parentNames[item.jid] = item.name
                    }
                }

                val upserts = ArrayList<ChatEntity>(event.items.size)
                var fetchCount = 0
                for (item in event.items) {
                    val existing = existingByJid[item.jid]
                    val displayName = item.name.ifBlank {
                        existing?.displayName?.takeUnless { isFallbackLabel(it, item.jid) }
                            ?: formatJidLabel(item.jid)
                    }
                    val category = if (item.category == ChatCategory.COMMUNITY ||
                        item.isCommunityParent ||
                        item.parentJid.isNotBlank()
                    ) {
                        ChatCategory.COMMUNITY
                    } else {
                        ChatCategory.GROUP
                    }
                    val parentName = parentNames[item.parentJid].orEmpty()
                    val subtitle = when {
                        item.isCommunityParent && item.participantCount > 0 ->
                            "Komunitas · ${item.participantCount} anggota"
                        item.isCommunityParent -> "Komunitas"
                        item.isAnnouncement && parentName.isNotBlank() ->
                            "Pengumuman · $parentName"
                        item.isAnnouncement -> "Pengumuman komunitas"
                        parentName.isNotBlank() -> parentName
                        category == ChatCategory.COMMUNITY -> "Grup komunitas"
                        item.participantCount > 0 -> "${item.participantCount} anggota"
                        else -> existing?.subtitle.orEmpty()
                    }
                    val avatarUrl = existing?.avatarUrl.orEmpty()
                    upserts.add(
                        ChatEntity(
                            jid = item.jid,
                            displayName = displayName,
                            isGroup = true,
                            category = category,
                            parentJid = item.parentJid.ifBlank { existing?.parentJid.orEmpty() },
                            isCommunityParent = item.isCommunityParent || (existing?.isCommunityParent ?: false),
                            isAnnouncement = item.isAnnouncement || (existing?.isAnnouncement ?: false),
                            avatarUrl = avatarUrl,
                            subtitle = subtitle,
                            lastMessage = existing?.lastMessage.orEmpty(),
                            lastMessageAt = existing?.lastMessageAt ?: 0L,
                            lastFromMe = existing?.lastFromMe ?: false,
                            lastStatus = existing?.lastStatus.orEmpty(),
                            unreadCount = existing?.unreadCount ?: 0
                        )
                    )
                    if (avatarUrl.isBlank() && fetchCount < 40) {
                        fetchCount++
                        requestAvatarOnce(item.jid, category, item.isCommunityParent)
                    }
                }
                if (upserts.isNotEmpty()) {
                    chatDao.upsertAll(upserts)
                }
            }
            is WhisperEvent.ChannelsMeta -> {
                val existingByJid = chatDao.getAll().associateBy { it.jid }
                val upserts = event.items.map { item ->
                    val existing = existingByJid[item.jid]
                    val displayName = item.name.ifBlank {
                        existing?.displayName?.takeUnless { isFallbackLabel(it, item.jid) }
                            ?: formatJidLabel(item.jid)
                    }
                    val subtitle = when {
                        item.subscriberCount > 0 -> "${formatCompactCount(item.subscriberCount)} pengikut"
                        item.description.isNotBlank() -> item.description.lineSequence().firstOrNull().orEmpty()
                        else -> existing?.subtitle.orEmpty().ifBlank { "Saluran WhatsApp" }
                    }
                    ChatEntity(
                        jid = item.jid,
                        displayName = displayName,
                        isGroup = false,
                        category = ChatCategory.CHANNEL,
                        parentJid = "",
                        isCommunityParent = false,
                        isAnnouncement = false,
                        avatarUrl = item.avatarUrl.ifBlank { existing?.avatarUrl.orEmpty() },
                        subtitle = subtitle,
                        lastMessage = existing?.lastMessage.orEmpty(),
                        lastMessageAt = existing?.lastMessageAt ?: 0L,
                        lastFromMe = false,
                        lastStatus = "",
                        unreadCount = existing?.unreadCount ?: 0
                    )
                }
                if (upserts.isNotEmpty()) {
                    chatDao.upsertAll(upserts)
                }
            }
            is WhisperEvent.ChatsMeta -> {
                val existingByJid = chatDao.getAll().associateBy { it.jid }
                val contactByJid = contactDao.getAll().associateBy { it.jid }
                val parentNames = mutableMapOf<String, String>()
                existingByJid.values.forEach { chat ->
                    if (chat.isCommunityParent && !isFallbackLabel(chat.displayName, chat.jid)) {
                        parentNames[chat.jid] = chat.displayName
                    }
                }
                event.items.forEach { item ->
                    if (item.isCommunityParent && item.name.isNotBlank()) {
                        parentNames[item.jid] = item.name
                    }
                }

                val upserts = ArrayList<ChatEntity>(event.items.size)
                var fetchCount = 0
                for (item in event.items) {
                    val existing = existingByJid[item.jid]
                    val category = when {
                        item.jid.endsWith("@newsletter") -> ChatCategory.CHANNEL
                        existing?.category == ChatCategory.COMMUNITY -> ChatCategory.COMMUNITY
                        item.category == ChatCategory.COMMUNITY ||
                            item.isCommunityParent ||
                            item.parentJid.isNotBlank() -> ChatCategory.COMMUNITY
                        item.category == ChatCategory.GROUP || item.jid.endsWith("@g.us") -> ChatCategory.GROUP
                        else -> ChatCategory.DIRECT
                    }
                    val contact = if (category == ChatCategory.DIRECT) contactByJid[item.jid] else null
                    val bestName = when {
                        contact != null && contact.name.isNotBlank() -> contact.name
                        item.name.isNotBlank() -> item.name
                        existing != null && !isFallbackLabel(existing.displayName, item.jid) -> existing.displayName
                        contact != null && contact.pushName.isNotBlank() -> contact.pushName
                        else -> formatJidLabel(item.jid)
                    }
                    val isParent = item.isCommunityParent || (existing?.isCommunityParent ?: false)
                    val isAnnouncement = item.isAnnouncement || (existing?.isAnnouncement ?: false)
                    val parentJid = item.parentJid.ifBlank { existing?.parentJid.orEmpty() }
                    val parentName = parentNames[parentJid].orEmpty()
                    val subtitle = existing?.subtitle.orEmpty().ifBlank {
                        when {
                            isParent -> "Komunitas"
                            isAnnouncement && parentName.isNotBlank() -> "Pengumuman · $parentName"
                            isAnnouncement -> "Pengumuman komunitas"
                            parentName.isNotBlank() -> parentName
                            category == ChatCategory.CHANNEL -> "Saluran WhatsApp"
                            else -> ""
                        }
                    }
                    val avatarUrl = existing?.avatarUrl.orEmpty().ifBlank { contact?.avatarUrl.orEmpty() }
                    upserts.add(
                        ChatEntity(
                            jid = item.jid,
                            displayName = bestName,
                            isGroup = category == ChatCategory.GROUP || category == ChatCategory.COMMUNITY,
                            category = category,
                            parentJid = parentJid,
                            isCommunityParent = isParent,
                            isAnnouncement = isAnnouncement,
                            avatarUrl = avatarUrl,
                            subtitle = subtitle,
                            lastMessage = existing?.lastMessage.orEmpty(),
                            lastMessageAt = maxOf(item.lastMsgAt, existing?.lastMessageAt ?: 0L),
                            lastFromMe = existing?.lastFromMe ?: false,
                            lastStatus = existing?.lastStatus.orEmpty(),
                            unreadCount = maxOf(item.unreadCount, existing?.unreadCount ?: 0)
                        )
                    )
                    if (avatarUrl.isBlank() && category != ChatCategory.CHANNEL && fetchCount < 30) {
                        fetchCount++
                        requestAvatarOnce(item.jid, category, isParent)
                    }
                }
                if (upserts.isNotEmpty()) {
                    chatDao.upsertAll(upserts)
                }
                WhisperEngineHub.updateState { it.copy(historySyncing = false) }
            }
            is WhisperEvent.ContactsMeta -> {
                val now = System.currentTimeMillis()
                val existingContacts = contactDao.getAll().associateBy { it.jid }
                val existingChats = chatDao.getAll().associateBy { it.jid }
                val mergedContacts = ArrayList<ContactEntity>(event.items.size)
                var fetchCount = 0

                for (item in event.items) {
                    if (item.jid.endsWith("@g.us") || item.jid.endsWith("@newsletter")) continue
                    val prev = existingContacts[item.jid]
                    val name = item.name.ifBlank { prev?.name.orEmpty() }
                    val pushName = item.pushName.ifBlank { prev?.pushName.orEmpty() }
                    val avatarUrl = prev?.avatarUrl.orEmpty()
                    val contact = ContactEntity(
                        jid = item.jid,
                        phone = item.jid.substringBefore("@"),
                        name = name,
                        pushName = pushName,
                        avatarUrl = avatarUrl,
                        updatedAtMs = now
                    )
                    mergedContacts.add(contact)

                    val chat = existingChats[item.jid]
                    if (chat != null &&
                        chat.category == ChatCategory.DIRECT &&
                        (isFallbackLabel(chat.displayName, item.jid) || (name.isNotBlank() && chat.displayName != name))
                    ) {
                        val updatedName = name.ifBlank { pushName }
                        if (updatedName.isNotBlank()) {
                            chatDao.updateDisplayName(item.jid, updatedName)
                        }
                    }

                    if (avatarUrl.isBlank() && chat != null && fetchCount < 25) {
                        fetchCount++
                        requestAvatarOnce(item.jid, ChatCategory.DIRECT, false)
                    }
                }

                if (mergedContacts.isNotEmpty()) {
                    contactDao.upsertAll(mergedContacts)
                }
            }
            is WhisperEvent.Avatar -> {
                chatDao.updateAvatar(event.jid, event.url)
                contactDao.updateAvatar(event.jid, event.url)
            }
            is WhisperEvent.SendOk -> {
                val local = messageDao.getById(event.localId)
                if (local != null && event.messageId.isNotBlank() && event.messageId != event.localId) {
                    messageDao.upsert(local.copy(id = event.messageId, status = "sent"))
                    messageDao.deleteById(event.localId)
                } else {
                    messageDao.updateStatus(event.localId, "sent")
                }
                val existing = chatDao.getByJid(event.chatJid)
                if (existing != null && existing.lastFromMe) {
                    chatDao.updateLastStatus(event.chatJid, "sent")
                }
                WhisperEngineHub.updateState { it.copy(statusMessage = "Terhubung") }
            }
            is WhisperEvent.SendError -> {
                messageDao.updateStatus(event.localId, "failed")
                val existing = chatDao.getByJid(event.chatJid)
                if (existing != null && existing.lastFromMe) {
                    chatDao.updateLastStatus(event.chatJid, "failed")
                }
            }
            is WhisperEvent.Receipt -> {
                if (event.messageIds.isNotEmpty()) {
                    messageDao.updateStatuses(event.chatJid, event.messageIds, event.status)
                    val existing = chatDao.getByJid(event.chatJid)
                    if (existing != null && existing.lastFromMe) {
                        chatDao.updateLastStatus(event.chatJid, event.status)
                    }
                }
            }
            is WhisperEvent.Presence -> {
                WhisperEngineHub.updateState { current ->
                    val next = current.presenceByChat.toMutableMap()
                    if (event.activity == "idle") {
                        next.remove(event.chatJid)
                    } else {
                        next[event.chatJid] = event.activity
                    }
                    current.copy(presenceByChat = next)
                }
            }
            WhisperEvent.HistorySync -> {
                WhisperEngineHub.updateState { it.copy(historySyncing = true) }
            }
            is WhisperEvent.Error -> {
                WhisperEngineHub.updateState {
                    it.copy(phase = ConnectionPhase.ERROR, statusMessage = event.message)
                }
                updateForegroundNotification("Kesalahan koneksi")
            }
        }
    }

    private suspend fun syncDeviceContactsIntoDb(
        contactDao: app.whisper.messenger.data.ContactDao,
        chatDao: app.whisper.messenger.data.ChatDao
    ) {
        val loaded = DeviceContactsLoader.load(this)
        if (loaded.isEmpty()) return
        val existingContacts = contactDao.getAll().associateBy { it.jid }
        val existingChats = chatDao.getAll().associateBy { it.jid }
        val merged = loaded.map { item ->
            val prev = existingContacts[item.jid]
            item.copy(
                name = item.name.ifBlank { prev?.name.orEmpty() },
                pushName = prev?.pushName.orEmpty(),
                avatarUrl = prev?.avatarUrl.orEmpty()
            )
        }
        contactDao.upsertAll(merged)
        merged.forEach { contact ->
            val chat = existingChats[contact.jid]
            if (chat != null &&
                chat.category == ChatCategory.DIRECT &&
                contact.name.isNotBlank() &&
                isFallbackLabel(chat.displayName, contact.jid)
            ) {
                chatDao.updateDisplayName(contact.jid, contact.name)
            }
        }
    }

    private fun startForegroundCompat(text: String) {
        val notification = buildSyncNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                SYNC_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(SYNC_NOTIFICATION_ID, notification)
        }
    }

    private fun updateForegroundNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(SYNC_NOTIFICATION_ID, buildSyncNotification(text))
    }

    private fun buildSyncNotification(text: String): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, WhisperApp.CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pending)
            .build()
    }

    private fun postMessageNotification(chatJid: String, title: String, body: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_CHAT_JID, chatJid)
        }
        val pending = PendingIntent.getActivity(
            this,
            chatJid.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, WhisperApp.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(chatJid.hashCode(), notification)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "app.whisper.messenger.START"
        const val ACTION_STOP = "app.whisper.messenger.STOP"
        const val ACTION_RESTART = "app.whisper.messenger.RESTART"
        const val EXTRA_CHAT_JID = "chat_jid"
        private const val SYNC_NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, WhisperService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun restart(context: Context) {
            val intent = Intent(context, WhisperService::class.java).apply {
                action = ACTION_RESTART
            }
            context.startForegroundService(intent)
        }
    }
}

private fun isFallbackLabel(displayName: String, jid: String): Boolean {
    if (displayName.isBlank()) return true
    if (displayName == jid || displayName == jid.substringBefore("@")) return true
    if (displayName.startsWith("Grup ") || displayName.startsWith("Saluran ")) return true
    if (displayName.startsWith("+") && displayName.drop(1).all { it.isDigit() }) return true
    return false
}

private fun formatCompactCount(count: Long): String {
    return when {
        count >= 1_000_000 -> String.format("%.1f jt", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1f rb", count / 1_000.0)
        else -> count.toString()
    }
}
