package app.whisper.messenger.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.whisper.messenger.MainActivity
import app.whisper.messenger.R
import app.whisper.messenger.WhisperApp
import app.whisper.messenger.bridge.WhisperCallback
import app.whisper.messenger.bridge.WhisperEvent
import app.whisper.messenger.bridge.WhisperNative
import app.whisper.messenger.bridge.bareJid
import app.whisper.messenger.bridge.classifyJid
import app.whisper.messenger.bridge.formatJidLabel
import app.whisper.messenger.bridge.parseWhisperEvent
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ChatDao
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.ContactDao
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.ContactResolver
import app.whisper.messenger.data.DeviceContactsLoader
import app.whisper.messenger.data.LidPnDao
import app.whisper.messenger.data.LidPnEntity
import app.whisper.messenger.data.MediaFiles
import app.whisper.messenger.data.MessageEntity
import app.whisper.messenger.data.StoryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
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

data class ChatPresenceInfo(
    val activity: String,
    val senderJid: String,
    val updatedAtMs: Long
)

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
    val presenceByChat: Map<String, ChatPresenceInfo> = emptyMap(),
    val activeChatJid: String? = null,
    val downloadingMediaIds: Set<String> = emptySet(),
    val mediaErrors: Map<String, String> = emptyMap(),
    val statusNotice: String? = null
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

    fun markMediaDownloading(id: String) {
        _state.update {
            it.copy(
                downloadingMediaIds = it.downloadingMediaIds + id,
                mediaErrors = it.mediaErrors - id
            )
        }
    }

    fun clearStatusNotice() {
        _state.update { it.copy(statusNotice = null) }
    }

    fun setStatusNotice(message: String) {
        _state.update { it.copy(statusNotice = message) }
    }
}

private const val AUTO_DOWNLOAD_MAX_BYTES = 5L * 1024L * 1024L
private const val STORY_TTL_MS = 24L * 60L * 60L * 1000L
private const val PRESENCE_TTL_MS = 10_000L

class WhisperService : Service(), WhisperCallback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requestedAvatars = ConcurrentHashMap.newKeySet<String>()
    private val requestedLids = ConcurrentHashMap.newKeySet<String>()
    private val presenceExpiryJobs = ConcurrentHashMap<String, Job>()
    private var started = false
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var reconnectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(SYNC_NOTIFICATION_ID) }
        registerNetworkMonitor()
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        connectivityManager = cm
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (!started) return
                val phase = WhisperEngineHub.state.value.phase
                val sessionDb = File(filesDir, "wa_session/whatsapp.db")
                if ((phase == ConnectionPhase.DISCONNECTED || phase == ConnectionPhase.ERROR) &&
                    sessionDb.exists()
                ) {
                    reconnectJob?.cancel()
                    reconnectJob = scope.launch {
                        // Debounce quick Wi-Fi <-> cellular handoffs before restarting the socket.
                        delay(1_500)
                        val cur = WhisperEngineHub.state.value.phase
                        if (cur == ConnectionPhase.DISCONNECTED || cur == ConnectionPhase.ERROR) {
                            bootNativeEngine()
                        }
                    }
                }
            }

            override fun onLost(network: Network) {
                if (!hasValidatedInternet()) {
                    WhisperEngineHub.updateState {
                        if (it.phase == ConnectionPhase.CONNECTED || it.phase == ConnectionPhase.CONNECTING) {
                            it.copy(
                                phase = ConnectionPhase.DISCONNECTED,
                                statusMessage = "Menunggu koneksi internet latar belakang",
                                historySyncing = false
                            )
                        } else {
                            it
                        }
                    }
                }
            }
        }
        networkCallback = cb
        runCatching { cm.registerNetworkCallback(request, cb) }
    }

    private fun hasValidatedInternet(): Boolean {
        val cm = connectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                WhisperNative.nativeShutdown()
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
        val clean = bareJid(jid)
        if (clean.isBlank() || category == ChatCategory.CHANNEL || clean.endsWith("@newsletter")) return
        if (requestedAvatars.add(clean)) {
            WhisperNative.nativeFetchAvatar(clean, category, isCommunityParent)
        }
    }

    private fun requestLidResolveOnce(lid: String) {
        val clean = bareJid(lid)
        if (!clean.endsWith("@lid")) return
        if (requestedLids.add(clean)) {
            WhisperNative.nativeResolveLid(clean)
        }
    }

    private fun maybeAutoDownloadMedia(id: String, kind: String, mediaMeta: String, isStory: Boolean) {
        if (mediaMeta.isBlank()) return
        if (kind != "image" && kind != "sticker") return
        val meta = runCatching { JSONObject(mediaMeta) }.getOrNull() ?: return
        val length = meta.optLong("file_length", 0L)
        if (length > AUTO_DOWNLOAD_MAX_BYTES) return
        val destPath = MediaFiles.incomingTargetPath(
            context = this,
            id = if (isStory) "story_$id" else id,
            kind = kind,
            mimeType = meta.optString("mimetype"),
            fileName = meta.optString("file_name")
        )
        WhisperEngineHub.markMediaDownloading(id)
        WhisperNative.nativeDownloadMedia(id, mediaMeta, destPath, isStory)
    }

    private suspend fun reconcileDirectChatNames(
        chatDao: ChatDao,
        contactDao: ContactDao,
        lidPnDao: LidPnDao
    ) {
        val contactsByJid = contactDao.getAll().associateBy { it.jid }
        val lidToPn = lidPnDao.getAll().associate { it.lidJid to it.pnJid }
        val chats = chatDao.getAll()
        for (chat in chats) {
            if (chat.category != ChatCategory.DIRECT) continue
            val contact = ContactResolver.resolveContact(chat.jid, contactsByJid, lidToPn)
            val resolvedAvatar = ContactResolver.resolveAvatarUrl(chat.jid, chat.avatarUrl, contactsByJid, lidToPn)
            val targetName = when {
                contact != null && contact.name.isNotBlank() -> contact.name
                ContactResolver.isFallbackLabel(chat.displayName, chat.jid) &&
                    contact != null && contact.pushName.isNotBlank() -> contact.pushName
                else -> ""
            }
            if (targetName.isNotBlank() && targetName != chat.displayName) {
                chatDao.updateDisplayName(chat.jid, targetName)
            }
            if (resolvedAvatar.isNotBlank() && chat.avatarUrl.isBlank()) {
                chatDao.updateAvatar(chat.jid, resolvedAvatar)
            }
            if (chat.jid.endsWith("@lid") && lidToPn[chat.jid] == null) {
                requestLidResolveOnce(chat.jid)
            }
        }
    }

    private suspend fun handleEvent(event: WhisperEvent) {
        val app = application as WhisperApp
        val chatDao = app.database.chatDao()
        val contactDao = app.database.contactDao()
        val lidPnDao = app.database.lidPnDao()
        val messageDao = app.database.messageDao()
        val storyDao = app.database.storyDao()

        when (event) {
            is WhisperEvent.Status -> {
                when (event.state) {
                    "connecting" -> {
                        WhisperEngineHub.updateState {
                            it.copy(phase = ConnectionPhase.CONNECTING, statusMessage = event.message)
                        }
                    }
                    "disconnected" -> {
                        presenceExpiryJobs.values.forEach { it.cancel() }
                        presenceExpiryJobs.clear()
                        WhisperEngineHub.updateState {
                            it.copy(
                                phase = ConnectionPhase.DISCONNECTED,
                                statusMessage = event.message,
                                historySyncing = false,
                                presenceByChat = emptyMap()
                            )
                        }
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
                storyDao.deleteOlderThan(System.currentTimeMillis() - STORY_TTL_MS)
                if (DeviceContactsLoader.hasPermission(this)) {
                    syncDeviceContactsIntoDb(contactDao, chatDao, lidPnDao)
                } else {
                    reconcileDirectChatNames(chatDao, contactDao, lidPnDao)
                }
            }
            is WhisperEvent.LoggedOut -> {
                requestedAvatars.clear()
                requestedLids.clear()
                presenceExpiryJobs.values.forEach { it.cancel() }
                presenceExpiryJobs.clear()
                chatDao.clearAll()
                contactDao.clearAll()
                lidPnDao.clearAll()
                messageDao.clearAll()
                storyDao.clearAll()
                app.database.stickerDao().clearAll()
                File(filesDir, "wa_session/whatsapp.db").delete()
                WhisperEngineHub.updateState {
                    EngineUiState(
                        phase = ConnectionPhase.PAIRING_REQUIRED,
                        statusMessage = "Sesi keluar. Tautkan kembali perangkat ini."
                    )
                }
            }
            is WhisperEvent.LidPnMap -> {
                if (event.items.isNotEmpty()) {
                    lidPnDao.upsertAll(event.items.map { LidPnEntity(lidJid = it.lid, pnJid = it.pn) })
                    reconcileDirectChatNames(chatDao, contactDao, lidPnDao)
                }
            }
            is WhisperEvent.Message -> {
                val isViewingChat = WhisperEngineHub.state.value.activeChatJid == event.chatJid
                val status = if (event.isFromMe) "sent" else "delivered"

                val contactsByJid = contactDao.getAll().associateBy { it.jid }
                val lidToPn = lidPnDao.getAll().associate { it.lidJid to it.pnJid }.toMutableMap()
                if (event.senderJid.endsWith("@lid") && event.senderPn.endsWith("@s.whatsapp.net")) {
                    lidPnDao.upsertAll(listOf(LidPnEntity(lidJid = event.senderJid, pnJid = event.senderPn)))
                    lidToPn[event.senderJid] = event.senderPn
                }

                val senderResolvedName = if (event.isFromMe) {
                    ""
                } else {
                    ContactResolver.resolveDisplayName(
                        rawJid = event.senderPn.ifBlank { event.senderJid },
                        fallbackPushName = event.pushName,
                        contactsByJid = contactsByJid,
                        lidToPn = lidToPn
                    )
                }

                if (!event.isFromMe) {
                    clearPresenceForChatIfSenderMatches(event.chatJid, event.senderJid, event.senderPn)
                }

                val quotedSenderResolved = if (event.quotedId.isNotBlank() && event.quotedSenderJid.isNotBlank()) {
                    val selfPn = WhisperEngineHub.state.value.selfPn.orEmpty()
                    if (selfPn.isNotBlank() && bareJid(event.quotedSenderJid) == bareJid(selfPn)) {
                        "Anda"
                    } else {
                        ContactResolver.resolveDisplayName(
                            rawJid = event.quotedSenderJid,
                            fallbackPushName = "",
                            contactsByJid = contactsByJid,
                            lidToPn = lidToPn
                        )
                    }
                } else {
                    ""
                }

                val existingMsg = messageDao.getById(event.id)
                messageDao.upsert(
                    MessageEntity(
                        id = event.id,
                        chatJid = event.chatJid,
                        senderJid = event.senderPn.ifBlank { event.senderJid },
                        senderName = senderResolvedName,
                        isFromMe = event.isFromMe,
                        body = event.body,
                        kind = event.kind,
                        timestampMs = event.timestampMs,
                        status = status,
                        mediaMetaJson = event.mediaMeta,
                        mediaLocalPath = existingMsg?.mediaLocalPath.orEmpty(),
                        quotedId = event.quotedId,
                        quotedSenderJid = event.quotedSenderJid,
                        quotedSenderName = quotedSenderResolved,
                        quotedBody = event.quotedBody,
                        mentionedJidsJson = event.mentionedJidsJson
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

                val resolvedContact = if (resolvedCategory == ChatCategory.DIRECT) {
                    ContactResolver.resolveContact(event.chatJid, contactsByJid, lidToPn)
                } else {
                    null
                }

                val label = when {
                    resolvedCategory == ChatCategory.DIRECT -> {
                        when {
                            resolvedContact != null && resolvedContact.name.isNotBlank() -> resolvedContact.name
                            !event.isFromMe && event.pushName.isNotBlank() -> event.pushName
                            existing != null && !ContactResolver.isFallbackLabel(existing.displayName, event.chatJid) ->
                                existing.displayName
                            resolvedContact != null && resolvedContact.pushName.isNotBlank() -> resolvedContact.pushName
                            else -> formatJidLabel(ContactResolver.resolvePnJid(event.chatJid, lidToPn))
                        }
                    }
                    existing != null && !ContactResolver.isFallbackLabel(existing.displayName, event.chatJid) ->
                        existing.displayName
                    else -> formatJidLabel(event.chatJid)
                }

                val unread = when {
                    event.isFromMe || isViewingChat -> 0
                    else -> (existing?.unreadCount ?: 0) + 1
                }

                val lastTimestamp = maxOf(event.timestampMs, existing?.lastMessageAt ?: 0L)
                val isNewest = event.timestampMs >= (existing?.lastMessageAt ?: 0L)
                val avatarUrl = existing?.avatarUrl.orEmpty().ifBlank {
                    ContactResolver.resolveAvatarUrl(event.chatJid, "", contactsByJid, lidToPn)
                }
                chatDao.upsert(
                    ChatEntity(
                        jid = event.chatJid,
                        displayName = label,
                        isGroup = isGroupLike,
                        category = resolvedCategory,
                        parentJid = existing?.parentJid.orEmpty(),
                        isCommunityParent = existing?.isCommunityParent ?: false,
                        isAnnouncement = existing?.isAnnouncement ?: false,
                        avatarUrl = avatarUrl,
                        subtitle = existing?.subtitle.orEmpty(),
                        lastMessage = if (isNewest) event.body else existing?.lastMessage.orEmpty(),
                        lastMessageAt = lastTimestamp,
                        lastFromMe = if (isNewest) event.isFromMe else (existing?.lastFromMe ?: false),
                        lastStatus = if (isNewest) status else existing?.lastStatus.orEmpty(),
                        unreadCount = unread,
                        lastScrollMessageId = existing?.lastScrollMessageId.orEmpty(),
                        lastScrollOffsetPx = existing?.lastScrollOffsetPx ?: 0
                    )
                )

                val senderKey = event.senderPn.ifBlank { event.senderJid }
                if (!event.isFromMe && senderKey.isNotBlank() &&
                    !senderKey.endsWith("@g.us") && !senderKey.endsWith("@newsletter")
                ) {
                    val prevContact = contactsByJid[senderKey]
                    if (event.pushName.isNotBlank()) {
                        contactDao.upsert(
                            ContactEntity(
                                jid = senderKey,
                                phone = if (senderKey.endsWith("@s.whatsapp.net")) senderKey.substringBefore("@") else "",
                                name = prevContact?.name.orEmpty(),
                                pushName = event.pushName,
                                avatarUrl = prevContact?.avatarUrl.orEmpty(),
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                    }
                    if (prevContact?.avatarUrl.isNullOrBlank()) {
                        requestAvatarOnce(senderKey, ChatCategory.DIRECT, false)
                    }
                    if (senderKey.endsWith("@lid") && lidToPn[senderKey] == null) {
                        requestLidResolveOnce(senderKey)
                    }
                }

                if (avatarUrl.isBlank()) {
                    requestAvatarOnce(
                        jid = event.chatJid,
                        category = resolvedCategory,
                        isCommunityParent = existing?.isCommunityParent ?: false
                    )
                }

                if (existingMsg?.mediaLocalPath.isNullOrBlank()) {
                    maybeAutoDownloadMedia(event.id, event.kind, event.mediaMeta, isStory = false)
                }

                if (!event.isFromMe && !isViewingChat && resolvedCategory != ChatCategory.CHANNEL) {
                    postMessageNotification(event.chatJid, label, event.body)
                }
                if (!event.isFromMe && isViewingChat && resolvedCategory != ChatCategory.CHANNEL) {
                    val sender = if (isGroupLike) event.senderJid else ""
                    val idsJson = JSONArray(listOf(event.id)).toString()
                    WhisperNative.nativeMarkRead(event.chatJid, sender, idsJson)
                }
            }
            is WhisperEvent.Story -> {
                val now = System.currentTimeMillis()
                val cutoff = now - STORY_TTL_MS
                if (event.timestampMs > 0L && event.timestampMs < cutoff) return
                val contactsByJid = contactDao.getAll().associateBy { it.jid }
                val lidToPn = lidPnDao.getAll().associate { it.lidJid to it.pnJid }.toMutableMap()
                if (event.senderJid.endsWith("@lid") && event.senderPn.endsWith("@s.whatsapp.net")) {
                    lidPnDao.upsertAll(listOf(LidPnEntity(lidJid = event.senderJid, pnJid = event.senderPn)))
                    lidToPn[event.senderJid] = event.senderPn
                }
                val senderKey = event.senderPn.ifBlank { ContactResolver.resolvePnJid(event.senderJid, lidToPn) }
                val resolvedName = if (event.isFromMe) {
                    "Status Saya"
                } else {
                    ContactResolver.resolveDisplayName(
                        rawJid = senderKey,
                        fallbackPushName = event.pushName,
                        contactsByJid = contactsByJid,
                        lidToPn = lidToPn
                    )
                }
                val prev = storyDao.getById(event.id)
                storyDao.upsert(
                    StoryEntity(
                        id = event.id,
                        senderJid = event.senderJid,
                        senderPn = event.senderPn.ifBlank { if (senderKey.endsWith("@s.whatsapp.net")) senderKey else "" },
                        senderName = resolvedName,
                        isFromMe = event.isFromMe,
                        kind = event.kind,
                        body = event.body,
                        mediaMetaJson = event.mediaMeta,
                        mediaLocalPath = prev?.mediaLocalPath.orEmpty(),
                        bgArgb = event.bgArgb,
                        timestampMs = if (event.timestampMs > 0L) event.timestampMs else now,
                        viewed = prev?.viewed ?: event.isFromMe
                    )
                )
                storyDao.deleteOlderThan(cutoff)
                if (!event.isFromMe && senderKey.isNotBlank()) {
                    if (contactsByJid[senderKey]?.avatarUrl.isNullOrBlank()) {
                        requestAvatarOnce(senderKey, ChatCategory.DIRECT, false)
                    }
                    if (senderKey.endsWith("@lid") && lidToPn[senderKey] == null) {
                        requestLidResolveOnce(senderKey)
                    }
                }
                if (prev?.mediaLocalPath.isNullOrBlank()) {
                    maybeAutoDownloadMedia(event.id, event.kind, event.mediaMeta, isStory = true)
                }
            }
            is WhisperEvent.MediaReady -> {
                if (event.isStory) {
                    storyDao.updateMediaLocalPath(event.messageId, event.path)
                } else {
                    messageDao.updateMediaLocalPath(event.messageId, event.path)
                }
                WhisperEngineHub.updateState {
                    it.copy(
                        downloadingMediaIds = it.downloadingMediaIds - event.messageId,
                        mediaErrors = it.mediaErrors - event.messageId
                    )
                }
            }
            is WhisperEvent.MediaError -> {
                WhisperEngineHub.updateState {
                    it.copy(
                        downloadingMediaIds = it.downloadingMediaIds - event.messageId,
                        mediaErrors = it.mediaErrors + (event.messageId to event.error)
                    )
                }
            }
            is WhisperEvent.StatusSendOk -> {
                val local = storyDao.getById(event.localId)
                if (local != null && event.messageId.isNotBlank() && event.messageId != event.localId) {
                    storyDao.upsert(local.copy(id = event.messageId))
                    storyDao.deleteById(event.localId)
                }
                WhisperEngineHub.setStatusNotice("Status terkirim")
            }
            is WhisperEvent.StatusSendError -> {
                storyDao.deleteById(event.localId)
                WhisperEngineHub.setStatusNotice(event.error.ifBlank { "Gagal mengirim status" })
            }
            is WhisperEvent.GroupsMeta -> {
                val existingByJid = chatDao.getAll().associateBy { it.jid }
                val parentNames = mutableMapOf<String, String>()
                existingByJid.values.forEach { chat ->
                    if (chat.isCommunityParent && !ContactResolver.isFallbackLabel(chat.displayName, chat.jid)) {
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
                        existing?.displayName?.takeUnless { ContactResolver.isFallbackLabel(it, item.jid) }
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
                            unreadCount = existing?.unreadCount ?: 0,
                            lastScrollMessageId = existing?.lastScrollMessageId.orEmpty(),
                            lastScrollOffsetPx = existing?.lastScrollOffsetPx ?: 0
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
                        existing?.displayName?.takeUnless { ContactResolver.isFallbackLabel(it, item.jid) }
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
                        unreadCount = existing?.unreadCount ?: 0,
                        lastScrollMessageId = existing?.lastScrollMessageId.orEmpty(),
                        lastScrollOffsetPx = existing?.lastScrollOffsetPx ?: 0
                    )
                }
                if (upserts.isNotEmpty()) {
                    chatDao.upsertAll(upserts)
                }
            }
            is WhisperEvent.ChatsMeta -> {
                val existingByJid = chatDao.getAll().associateBy { it.jid }
                val contactByJid = contactDao.getAll().associateBy { it.jid }
                val lidToPn = lidPnDao.getAll().associate { it.lidJid to it.pnJid }
                val parentNames = mutableMapOf<String, String>()
                existingByJid.values.forEach { chat ->
                    if (chat.isCommunityParent && !ContactResolver.isFallbackLabel(chat.displayName, chat.jid)) {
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
                    val contact = if (category == ChatCategory.DIRECT) {
                        ContactResolver.resolveContact(item.jid, contactByJid, lidToPn)
                    } else {
                        null
                    }
                    val bestName = when {
                        contact != null && contact.name.isNotBlank() -> contact.name
                        item.name.isNotBlank() -> item.name
                        existing != null && !ContactResolver.isFallbackLabel(existing.displayName, item.jid) ->
                            existing.displayName
                        contact != null && contact.pushName.isNotBlank() -> contact.pushName
                        else -> formatJidLabel(ContactResolver.resolvePnJid(item.jid, lidToPn))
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
                    val avatarUrl = ContactResolver.resolveAvatarUrl(
                        rawJid = item.jid,
                        chatAvatarUrl = existing?.avatarUrl.orEmpty(),
                        contactsByJid = contactByJid,
                        lidToPn = lidToPn
                    )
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
                            unreadCount = maxOf(item.unreadCount, existing?.unreadCount ?: 0),
                            lastScrollMessageId = existing?.lastScrollMessageId.orEmpty(),
                            lastScrollOffsetPx = existing?.lastScrollOffsetPx ?: 0
                        )
                    )
                    if (avatarUrl.isBlank() && category != ChatCategory.CHANNEL && fetchCount < 30) {
                        fetchCount++
                        requestAvatarOnce(item.jid, category, isParent)
                    }
                    if (category == ChatCategory.DIRECT && item.jid.endsWith("@lid") && lidToPn[item.jid] == null) {
                        requestLidResolveOnce(item.jid)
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
                    val phone = if (item.jid.endsWith("@s.whatsapp.net")) item.jid.substringBefore("@") else prev?.phone.orEmpty()
                    mergedContacts.add(
                        ContactEntity(
                            jid = item.jid,
                            phone = phone,
                            name = name,
                            pushName = pushName,
                            avatarUrl = avatarUrl,
                            updatedAtMs = now
                        )
                    )

                    if (avatarUrl.isBlank() && existingChats[item.jid] != null && fetchCount < 25) {
                        fetchCount++
                        requestAvatarOnce(item.jid, ChatCategory.DIRECT, false)
                    }
                }

                if (mergedContacts.isNotEmpty()) {
                    contactDao.upsertAll(mergedContacts)
                    reconcileDirectChatNames(chatDao, contactDao, lidPnDao)
                }
            }
            is WhisperEvent.Avatar -> {
                chatDao.updateAvatar(event.jid, event.url)
                contactDao.updateAvatar(event.jid, event.url)
                if (event.jid.endsWith("@s.whatsapp.net")) {
                    lidPnDao.getLidsForPn(event.jid).forEach { lid ->
                        chatDao.updateAvatar(lid, event.url)
                        contactDao.updateAvatar(lid, event.url)
                    }
                } else if (event.jid.endsWith("@lid")) {
                    lidPnDao.getPnForLid(event.jid)?.let { pn ->
                        chatDao.updateAvatar(pn, event.url)
                        contactDao.updateAvatar(pn, event.url)
                    }
                }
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
                val chatJid = event.chatJid
                if (chatJid.isBlank()) return
                presenceExpiryJobs.remove(chatJid)?.cancel()
                if (event.activity == "idle" || event.activity.isBlank()) {
                    WhisperEngineHub.updateState { current ->
                        if (chatJid !in current.presenceByChat) current
                        else current.copy(presenceByChat = current.presenceByChat - chatJid)
                    }
                } else {
                    val stamp = System.currentTimeMillis()
                    val senderJid = event.senderJid.ifBlank { chatJid }
                    val info = ChatPresenceInfo(
                        activity = event.activity,
                        senderJid = senderJid,
                        updatedAtMs = stamp
                    )
                    WhisperEngineHub.updateState { current ->
                        current.copy(presenceByChat = current.presenceByChat + (chatJid to info))
                    }
                    if (senderJid.endsWith("@lid")) {
                        requestLidResolveOnce(senderJid)
                    }
                    presenceExpiryJobs[chatJid] = scope.launch {
                        delay(PRESENCE_TTL_MS)
                        WhisperEngineHub.updateState { current ->
                            val cur = current.presenceByChat[chatJid]
                            if (cur != null && cur.updatedAtMs == stamp) {
                                current.copy(presenceByChat = current.presenceByChat - chatJid)
                            } else {
                                current
                            }
                        }
                        presenceExpiryJobs.remove(chatJid)
                    }
                }
            }
            WhisperEvent.HistorySync -> {
                WhisperEngineHub.updateState { it.copy(historySyncing = true) }
            }
            is WhisperEvent.Error -> {
                WhisperEngineHub.updateState {
                    it.copy(phase = ConnectionPhase.ERROR, statusMessage = event.message)
                }
            }
        }
    }

    private fun clearPresenceForChatIfSenderMatches(chatJid: String, senderJid: String, senderPn: String) {
        val current = WhisperEngineHub.state.value.presenceByChat[chatJid] ?: return
        val curSender = bareJid(current.senderJid)
        val matches = curSender.isBlank() ||
            curSender == bareJid(chatJid) ||
            curSender == bareJid(senderJid) ||
            (senderPn.isNotBlank() && curSender == bareJid(senderPn))
        if (matches) {
            presenceExpiryJobs.remove(chatJid)?.cancel()
            WhisperEngineHub.updateState { state ->
                if (chatJid !in state.presenceByChat) state
                else state.copy(presenceByChat = state.presenceByChat - chatJid)
            }
        }
    }

    private suspend fun syncDeviceContactsIntoDb(
        contactDao: ContactDao,
        chatDao: ChatDao,
        lidPnDao: LidPnDao
    ) {
        val loaded = DeviceContactsLoader.load(this)
        if (loaded.isEmpty()) return
        val existingContacts = contactDao.getAll().associateBy { it.jid }
        val merged = loaded.map { item ->
            val prev = existingContacts[item.jid]
            item.copy(
                name = item.name.ifBlank { prev?.name.orEmpty() },
                pushName = prev?.pushName.orEmpty(),
                avatarUrl = prev?.avatarUrl.orEmpty()
            )
        }
        contactDao.upsertAll(merged)
        reconcileDirectChatNames(chatDao, contactDao, lidPnDao)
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
            .setColor(0xFF008069.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(chatJid.hashCode(), notification)
    }

    override fun onDestroy() {
        reconnectJob?.cancel()
        presenceExpiryJobs.values.forEach { it.cancel() }
        presenceExpiryJobs.clear()
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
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
            runCatching { context.startService(intent) }
        }

        fun restart(context: Context) {
            val intent = Intent(context, WhisperService::class.java).apply {
                action = ACTION_RESTART
            }
            runCatching { context.startService(intent) }
        }
    }
}

private fun formatCompactCount(count: Long): String {
    return when {
        count >= 1_000_000 -> String.format("%.1f jt", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1f rb", count / 1_000.0)
        else -> count.toString()
    }
}
