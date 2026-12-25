package app.whisper.messenger.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.whisper.messenger.WhisperApp
import app.whisper.messenger.bridge.WhisperNative
import app.whisper.messenger.bridge.bareJid
import app.whisper.messenger.bridge.classifyJid
import app.whisper.messenger.bridge.formatJidLabel
import app.whisper.messenger.bridge.phoneToJid
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.ContactResolver
import app.whisper.messenger.data.DeviceContactsLoader
import app.whisper.messenger.data.MediaFiles
import app.whisper.messenger.data.MessageEntity
import app.whisper.messenger.data.StickerEntity
import app.whisper.messenger.data.StickerMeta
import app.whisper.messenger.data.StickerMetadata
import app.whisper.messenger.data.StoryEntity
import app.whisper.messenger.data.ThemeMode
import app.whisper.messenger.service.EngineUiState
import app.whisper.messenger.service.WhisperEngineHub
import app.whisper.messenger.service.WhisperService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val STORY_TTL_MS = 24L * 60L * 60L * 1000L

class WhisperViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WhisperApp
    private val chatDao = app.database.chatDao()
    private val contactDao = app.database.contactDao()
    private val lidPnDao = app.database.lidPnDao()
    private val messageDao = app.database.messageDao()
    private val storyDao = app.database.storyDao()
    private val stickerDao = app.database.stickerDao()
    private val requestedAvatars = ConcurrentHashMap.newKeySet<String>()
    private val requestedLids = ConcurrentHashMap.newKeySet<String>()

    val engineState: StateFlow<EngineUiState> = WhisperEngineHub.state

    val themeMode: StateFlow<ThemeMode> = app.themePreferences.themeMode.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ThemeMode.SYSTEM
    )

    val allChats: StateFlow<List<ChatEntity>> = chatDao.observeAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val directChats: StateFlow<List<ChatEntity>> = chatDao.observeByCategory(ChatCategory.DIRECT).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val groupChats: StateFlow<List<ChatEntity>> = chatDao.observeByCategory(ChatCategory.GROUP).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val communityChats: StateFlow<List<ChatEntity>> = chatDao.observeByCategory(ChatCategory.COMMUNITY).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val channelChats: StateFlow<List<ChatEntity>> = chatDao.observeByCategory(ChatCategory.CHANNEL).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val contacts: StateFlow<List<ContactEntity>> = contactDao.observeAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val lidToPn: StateFlow<Map<String, String>> = lidPnDao.observeAll()
        .map { list -> list.associate { it.lidJid to it.pnJid } }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyMap()
        )

    val stories: StateFlow<List<StoryEntity>> = storyDao
        .observeRecent(System.currentTimeMillis() - STORY_TTL_MS)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList()
        )

    val stickers: StateFlow<List<StickerEntity>> = stickerDao
        .observeAll()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList()
        )

    private val _hasContactsPermission = MutableStateFlow(DeviceContactsLoader.hasPermission(app))
    val hasContactsPermission: StateFlow<Boolean> = _hasContactsPermission.asStateFlow()

    private val _syncingMetadata = MutableStateFlow(false)
    val syncingMetadata: StateFlow<Boolean> = _syncingMetadata.asStateFlow()

    private val _selectedChatJid = MutableStateFlow<String?>(null)
    val selectedChatJid: StateFlow<String?> = _selectedChatJid.asStateFlow()

    private val _openingUnreadByChat = MutableStateFlow<Map<String, Int>>(emptyMap())
    val openingUnreadByChat: StateFlow<Map<String, Int>> = _openingUnreadByChat.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeMessages: StateFlow<List<MessageEntity>> = _selectedChatJid
        .flatMapLatest { jid ->
            if (jid == null) flowOf(emptyList()) else messageDao.observeChat(jid)
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList()
        )

    fun startService() {
        WhisperService.start(app)
    }

    fun restartService() {
        WhisperService.restart(app)
    }

    fun refreshContactsPermission(context: Context) {
        val granted = DeviceContactsLoader.hasPermission(context)
        _hasContactsPermission.value = granted
        if (granted) {
            syncDeviceContacts(context)
        }
    }

    fun syncDeviceContacts(context: Context) {
        val granted = DeviceContactsLoader.hasPermission(context)
        _hasContactsPermission.value = granted
        if (!granted) return

        viewModelScope.launch(Dispatchers.IO) {
            val loaded = DeviceContactsLoader.load(context)
            if (loaded.isEmpty()) return@launch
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

            val allContactsMap = contactDao.getAll().associateBy { it.jid }
            val lidMap = lidPnDao.getAll().associate { it.lidJid to it.pnJid }
            chatDao.getAll().forEach { chat ->
                if (chat.category != ChatCategory.DIRECT) return@forEach
                val resolved = ContactResolver.resolveContact(chat.jid, allContactsMap, lidMap)
                if (resolved != null && resolved.name.isNotBlank() && resolved.name != chat.displayName) {
                    chatDao.updateDisplayName(chat.jid, resolved.name)
                }
            }
        }
    }

    fun requestSyncMetadata(context: Context) {
        if (_syncingMetadata.value) return
        _syncingMetadata.value = true
        requestedAvatars.clear()
        requestedLids.clear()
        syncDeviceContacts(context)
        viewModelScope.launch(Dispatchers.IO) {
            storyDao.deleteOlderThan(System.currentTimeMillis() - STORY_TTL_MS)
            if (WhisperNative.ensureLoaded()) {
                WhisperNative.nativeSyncMetadata()
            }
            delay(1_200)
            _syncingMetadata.value = false
        }
    }

    fun requestAvatar(jid: String, category: String, isCommunityParent: Boolean) {
        val clean = bareJid(jid)
        if (clean.isBlank() || category == ChatCategory.CHANNEL || clean.endsWith("@newsletter")) return
        if (requestedAvatars.add(clean)) {
            viewModelScope.launch(Dispatchers.IO) {
                if (WhisperNative.ensureLoaded()) {
                    WhisperNative.nativeFetchAvatar(clean, category, isCommunityParent)
                }
            }
        }
    }

    fun requestResolveLid(lid: String) {
        val clean = bareJid(lid)
        if (!clean.endsWith("@lid")) return
        if (requestedLids.add(clean)) {
            viewModelScope.launch(Dispatchers.IO) {
                if (WhisperNative.ensureLoaded()) {
                    WhisperNative.nativeResolveLid(clean)
                }
            }
        }
    }

    fun downloadMessageMedia(message: MessageEntity) {
        if (message.mediaMetaJson.isBlank()) return
        val meta = runCatching { JSONObject(message.mediaMetaJson) }.getOrNull() ?: return
        val destPath = MediaFiles.incomingTargetPath(
            context = app,
            id = message.id,
            kind = message.kind,
            mimeType = meta.optString("mimetype"),
            fileName = meta.optString("file_name")
        )
        WhisperEngineHub.markMediaDownloading(message.id)
        viewModelScope.launch(Dispatchers.IO) {
            if (WhisperNative.ensureLoaded()) {
                WhisperNative.nativeDownloadMedia(message.id, message.mediaMetaJson, destPath, false)
            }
        }
    }

    fun downloadStoryMedia(story: StoryEntity) {
        if (story.mediaMetaJson.isBlank()) return
        val meta = runCatching { JSONObject(story.mediaMetaJson) }.getOrNull() ?: return
        val destPath = MediaFiles.incomingTargetPath(
            context = app,
            id = "story_${story.id}",
            kind = story.kind,
            mimeType = meta.optString("mimetype"),
            fileName = meta.optString("file_name")
        )
        WhisperEngineHub.markMediaDownloading(story.id)
        viewModelScope.launch(Dispatchers.IO) {
            if (WhisperNative.ensureLoaded()) {
                WhisperNative.nativeDownloadMedia(story.id, story.mediaMetaJson, destPath, true)
            }
        }
    }

    fun markStoryViewed(storyId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            storyDao.markViewed(storyId)
        }
    }

    fun sendStatusText(rawText: String, bgArgb: Int) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        val localId = "status-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val recipientJids = linkedSetOf<String>()
            contactDao.getAll().forEach { c ->
                val clean = bareJid(c.jid)
                if (clean.endsWith("@s.whatsapp.net")) recipientJids.add(clean)
            }
            chatDao.getAll().forEach { chat ->
                if (chat.category == ChatCategory.DIRECT) {
                    val clean = bareJid(chat.jid)
                    if (clean.endsWith("@s.whatsapp.net")) recipientJids.add(clean)
                }
            }
            if (recipientJids.isEmpty()) {
                WhisperEngineHub.setStatusNotice("Sinkronkan kontak terlebih dahulu agar status memiliki penerima.")
                return@launch
            }
            storyDao.upsert(
                StoryEntity(
                    id = localId,
                    senderJid = WhisperEngineHub.state.value.selfPn.orEmpty(),
                    senderPn = WhisperEngineHub.state.value.selfPn.orEmpty(),
                    senderName = "Status Saya",
                    isFromMe = true,
                    kind = "text",
                    body = text,
                    bgArgb = bgArgb,
                    timestampMs = now,
                    viewed = true
                )
            )
            if (WhisperNative.ensureLoaded()) {
                WhisperNative.nativeSendStatusText(
                    localId,
                    text,
                    bgArgb,
                    JSONArray(recipientJids.toList()).toString()
                )
            }
        }
    }

    fun clearStatusNotice() {
        WhisperEngineHub.clearStatusNotice()
    }

    fun sendMedia(context: Context, chatJid: String, uri: Uri, kind: String, caption: String = "") {
        if (chatJid.endsWith("@newsletter")) return
        val localId = "local-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val prepared = MediaFiles.prepareOutgoing(context, uri, localId, kind)
            if (prepared == null) {
                WhisperEngineHub.setStatusNotice("Gagal menyiapkan file media.")
                return@launch
            }
            val label = when {
                caption.isNotBlank() -> caption.trim()
                kind == "image" -> "Foto"
                kind == "video" -> "Video"
                kind == "sticker" -> "Stiker"
                kind == "audio" -> "Audio"
                else -> prepared.fileName
            }
            val metaJson = JSONObject().apply {
                put("kind", kind)
                put("mimetype", prepared.mimeType)
                put("file_name", prepared.fileName)
                put("duration_secs", prepared.durationSecs)
            }.toString()
            messageDao.upsert(
                MessageEntity(
                    id = localId,
                    chatJid = chatJid,
                    senderJid = "",
                    senderName = "",
                    isFromMe = true,
                    body = label,
                    kind = kind,
                    timestampMs = now,
                    status = "pending",
                    mediaMetaJson = metaJson,
                    mediaLocalPath = prepared.filePath
                )
            )
            val existing = chatDao.getByJid(chatJid)
            val category = existing?.category ?: classifyJid(chatJid)
            chatDao.upsert(
                ChatEntity(
                    jid = chatJid,
                    displayName = existing?.displayName?.ifBlank { formatJidLabel(chatJid) } ?: formatJidLabel(chatJid),
                    isGroup = existing?.isGroup ?: (category == ChatCategory.GROUP || category == ChatCategory.COMMUNITY),
                    category = category,
                    parentJid = existing?.parentJid.orEmpty(),
                    isCommunityParent = existing?.isCommunityParent ?: false,
                    isAnnouncement = existing?.isAnnouncement ?: false,
                    avatarUrl = existing?.avatarUrl.orEmpty(),
                    subtitle = existing?.subtitle.orEmpty(),
                    lastMessage = label,
                    lastMessageAt = now,
                    lastFromMe = true,
                    lastStatus = "pending",
                    unreadCount = 0,
                    lastScrollMessageId = "",
                    lastScrollOffsetPx = 0
                )
            )
            if (WhisperNative.ensureLoaded()) {
                WhisperNative.nativeSendMedia(
                    chatJid = chatJid,
                    localId = localId,
                    kind = kind,
                    filePath = prepared.filePath,
                    mimeType = prepared.mimeType,
                    fileName = prepared.fileName,
                    caption = caption.trim(),
                    thumbPath = prepared.thumbPath,
                    durationSecs = prepared.durationSecs
                )
            }
        }
    }

    fun requestPairCode(phoneInput: String) {
        val digits = phoneInput.filter { it.isDigit() }
        if (digits.length < 7) {
            WhisperEngineHub.updateState {
                it.copy(pairCodeError = "Masukkan nomor lengkap dengan kode negara (contoh: 628123456789).")
            }
            return
        }
        val normalized = if (digits.startsWith("0")) "62${digits.drop(1)}" else digits
        WhisperEngineHub.setPairCodeLoading(true)
        WhisperNative.nativeRequestPairCode(normalized)
    }

    fun openChat(chatJid: String) {
        _selectedChatJid.value = chatJid
        WhisperEngineHub.setActiveChat(chatJid)
        viewModelScope.launch(Dispatchers.IO) {
            val currentUnread = chatDao.getByJid(chatJid)?.unreadCount ?: 0
            if (currentUnread > 0 && !_openingUnreadByChat.value.containsKey(chatJid)) {
                _openingUnreadByChat.value = _openingUnreadByChat.value + (chatJid to currentUnread)
            }
            chatDao.clearUnread(chatJid)
            if (chatJid.endsWith("@newsletter")) return@launch
            val unreadIds = messageDao.getUnreadIncomingIds(chatJid)
            if (unreadIds.isNotEmpty()) {
                val isGroup = chatJid.endsWith("@g.us")
                val sender = if (isGroup) messageDao.getLatestIncomingSender(chatJid).orEmpty() else ""
                WhisperNative.nativeMarkRead(chatJid, sender, JSONArray(unreadIds).toString())
                messageDao.updateStatuses(chatJid, unreadIds, "read")
            }
        }
    }

    fun saveChatScrollPosition(chatJid: String, messageId: String, offsetPx: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            chatDao.updateScrollPosition(chatJid, messageId, offsetPx)
        }
    }

    fun openChatWithContact(contact: ContactEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = chatDao.getByJid(contact.jid)
            if (existing == null) {
                chatDao.upsert(
                    ChatEntity(
                        jid = contact.jid,
                        displayName = contact.bestName,
                        isGroup = false,
                        category = ChatCategory.DIRECT,
                        avatarUrl = contact.avatarUrl,
                        lastMessage = "",
                        lastMessageAt = System.currentTimeMillis(),
                        lastFromMe = false,
                        lastStatus = "",
                        unreadCount = 0
                    )
                )
            } else if (existing.category == ChatCategory.DIRECT && contact.name.isNotBlank() &&
                existing.displayName != contact.name
            ) {
                chatDao.updateDisplayName(contact.jid, contact.name)
            }
        }
        openChat(contact.jid)
    }

    fun closeChat() {
        val prev = _selectedChatJid.value
        if (prev != null) {
            _openingUnreadByChat.value = _openingUnreadByChat.value - prev
        }
        _selectedChatJid.value = null
        WhisperEngineHub.setActiveChat(null)
    }

    fun startNewChat(phoneInput: String, displayNameInput: String): String? {
        val jid = phoneToJid(phoneInput) ?: return "Nomor tidak valid. Gunakan format 62812xxxx atau 0812xxxx."
        val displayName = displayNameInput.trim().ifEmpty { formatJidLabel(jid) }
        viewModelScope.launch(Dispatchers.IO) {
            val existing = chatDao.getByJid(jid)
            if (existing == null) {
                chatDao.upsert(
                    ChatEntity(
                        jid = jid,
                        displayName = displayName,
                        isGroup = false,
                        category = ChatCategory.DIRECT,
                        lastMessage = "",
                        lastMessageAt = System.currentTimeMillis(),
                        lastFromMe = false,
                        lastStatus = "",
                        unreadCount = 0
                    )
                )
            }
        }
        openChat(jid)
        return null
    }

    fun sendMessage(
        chatJid: String,
        rawText: String,
        quotedMessage: MessageEntity? = null,
        quotedSenderLabel: String = "",
        mentionedJids: List<String> = emptyList()
    ) {
        if (chatJid.endsWith("@newsletter")) return
        val text = rawText.trim()
        if (text.isEmpty()) return
        val localId = "local-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        val quotedId = quotedMessage?.id.orEmpty()
        val quotedSenderJid = if (quotedMessage != null) {
            if (quotedMessage.isFromMe) WhisperEngineHub.state.value.selfPn.orEmpty()
            else quotedMessage.senderJid
        } else {
            ""
        }
        val quotedBody = quotedMessage?.body.orEmpty()
        val cleanMentions = mentionedJids.map { bareJid(it) }.filter { it.isNotBlank() }.distinct()
        val mentionsJson = if (cleanMentions.isEmpty()) "" else JSONArray(cleanMentions).toString()
        viewModelScope.launch(Dispatchers.IO) {
            messageDao.upsert(
                MessageEntity(
                    id = localId,
                    chatJid = chatJid,
                    senderJid = "",
                    senderName = "",
                    isFromMe = true,
                    body = text,
                    kind = "text",
                    timestampMs = now,
                    status = "pending",
                    quotedId = quotedId,
                    quotedSenderJid = quotedSenderJid,
                    quotedSenderName = quotedSenderLabel,
                    quotedBody = quotedBody,
                    mentionedJidsJson = mentionsJson
                )
            )
            val existing = chatDao.getByJid(chatJid)
            val category = existing?.category ?: classifyJid(chatJid)
            chatDao.upsert(
                ChatEntity(
                    jid = chatJid,
                    displayName = existing?.displayName?.ifBlank { formatJidLabel(chatJid) } ?: formatJidLabel(chatJid),
                    isGroup = existing?.isGroup ?: (category == ChatCategory.GROUP || category == ChatCategory.COMMUNITY),
                    category = category,
                    parentJid = existing?.parentJid.orEmpty(),
                    isCommunityParent = existing?.isCommunityParent ?: false,
                    isAnnouncement = existing?.isAnnouncement ?: false,
                    avatarUrl = existing?.avatarUrl.orEmpty(),
                    subtitle = existing?.subtitle.orEmpty(),
                    lastMessage = text,
                    lastMessageAt = now,
                    lastFromMe = true,
                    lastStatus = "pending",
                    unreadCount = 0,
                    lastScrollMessageId = "",
                    lastScrollOffsetPx = 0
                )
            )
            WhisperNative.nativeSendText(
                chatJid = chatJid,
                localId = localId,
                text = text,
                quotedId = quotedId,
                quotedSender = quotedSenderJid,
                quotedText = quotedBody,
                mentionedJidsJson = mentionsJson
            )
        }
    }

    fun sendSavedSticker(chatJid: String, sticker: StickerEntity) {
        if (chatJid.endsWith("@newsletter")) return
        val localId = "local-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val file = java.io.File(sticker.filePath)
            if (!file.exists()) {
                WhisperEngineHub.setStatusNotice("File stiker tidak ditemukan.")
                return@launch
            }
            val metaJson = JSONObject().apply {
                put("kind", "sticker")
                put("mimetype", "image/webp")
                put("file_name", "stiker.webp")
                put("duration_secs", 0)
                put("is_animated", sticker.isAnimated)
            }.toString()
            messageDao.upsert(
                MessageEntity(
                    id = localId,
                    chatJid = chatJid,
                    senderJid = "",
                    senderName = "",
                    isFromMe = true,
                    body = "Stiker",
                    kind = "sticker",
                    timestampMs = now,
                    status = "pending",
                    mediaMetaJson = metaJson,
                    mediaLocalPath = sticker.filePath
                )
            )
            val existing = chatDao.getByJid(chatJid)
            val category = existing?.category ?: classifyJid(chatJid)
            chatDao.upsert(
                ChatEntity(
                    jid = chatJid,
                    displayName = existing?.displayName?.ifBlank { formatJidLabel(chatJid) } ?: formatJidLabel(chatJid),
                    isGroup = existing?.isGroup ?: (category == ChatCategory.GROUP || category == ChatCategory.COMMUNITY),
                    category = category,
                    parentJid = existing?.parentJid.orEmpty(),
                    isCommunityParent = existing?.isCommunityParent ?: false,
                    isAnnouncement = existing?.isAnnouncement ?: false,
                    avatarUrl = existing?.avatarUrl.orEmpty(),
                    subtitle = existing?.subtitle.orEmpty(),
                    lastMessage = "Stiker",
                    lastMessageAt = now,
                    lastFromMe = true,
                    lastStatus = "pending",
                    unreadCount = 0,
                    lastScrollMessageId = "",
                    lastScrollOffsetPx = 0
                )
            )
            if (WhisperNative.ensureLoaded()) {
                WhisperNative.nativeSendMedia(
                    chatJid = chatJid,
                    localId = localId,
                    kind = "sticker",
                    filePath = sticker.filePath,
                    mimeType = "image/webp",
                    fileName = "stiker.webp",
                    caption = "",
                    thumbPath = "",
                    durationSecs = 0
                )
            }
        }
    }

    fun toggleFavoriteSticker(
        stickerId: String,
        srcFilePath: String,
        meta: StickerMeta,
        isAnimated: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = stickerDao.getById(stickerId)
            if (existing != null) {
                stickerDao.deleteById(stickerId)
                WhisperEngineHub.setStatusNotice("Stiker dihapus dari favorit")
                return@launch
            }
            val savedPath = MediaFiles.copyStickerToLibrary(app, srcFilePath, stickerId)
            if (savedPath == null) {
                WhisperEngineHub.setStatusNotice("Gagal menyimpan stiker ke favorit")
                return@launch
            }
            val readMeta = if (meta.packName.isBlank() && meta.author.isBlank()) {
                StickerMetadata.readFromFile(savedPath)
            } else {
                meta
            }
            stickerDao.upsert(
                StickerEntity(
                    id = stickerId,
                    filePath = savedPath,
                    packId = readMeta.packId,
                    packName = readMeta.packName.ifBlank { "Favorit Whisper" },
                    author = readMeta.author.ifBlank { "Tidak diketahui" },
                    emojis = readMeta.emojiSummary,
                    isAnimated = isAnimated,
                    isCustom = false,
                    createdAtMs = System.currentTimeMillis()
                )
            )
            WhisperEngineHub.setStatusNotice("Stiker ditambahkan ke favorit")
        }
    }

    fun removeFavoriteSticker(stickerId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            stickerDao.deleteById(stickerId)
            WhisperEngineHub.setStatusNotice("Stiker dihapus dari favorit")
        }
    }

    fun createCustomSticker(
        context: Context,
        uri: Uri,
        cropSquare: Boolean,
        packName: String,
        author: String,
        emojisText: String,
        sendToChatJid: String?
    ) {
        val stickerId = "stk-${UUID.randomUUID()}"
        val emojisList = emojisText
            .split(" ", ",", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val meta = StickerMeta(
            packId = "whisper-custom",
            packName = packName.trim().ifBlank { "Stiker Whisper" },
            author = author.trim().ifBlank { WhisperEngineHub.state.value.selfName.ifBlank { "Whisper" } },
            emojis = emojisList
        )
        viewModelScope.launch(Dispatchers.IO) {
            val savedPath = MediaFiles.createCustomStickerWebp(
                context = context,
                uri = uri,
                stickerId = stickerId,
                cropSquare = cropSquare,
                meta = meta
            )
            if (savedPath == null) {
                WhisperEngineHub.setStatusNotice("Gagal membuat stiker")
                return@launch
            }
            val entity = StickerEntity(
                id = stickerId,
                filePath = savedPath,
                packId = meta.packId,
                packName = meta.packName,
                author = meta.author,
                emojis = meta.emojiSummary,
                isAnimated = false,
                isCustom = true,
                createdAtMs = System.currentTimeMillis()
            )
            stickerDao.upsert(entity)
            if (!sendToChatJid.isNullOrBlank()) {
                sendSavedSticker(sendToChatJid, entity)
            } else {
                WhisperEngineHub.setStatusNotice("Stiker disimpan ke Favorit")
            }
        }
    }

    fun retryMessage(message: MessageEntity) {
        if (!message.isFromMe || message.status != "failed") return
        viewModelScope.launch(Dispatchers.IO) {
            messageDao.updateStatus(message.id, "pending")
            if (message.kind == "text") {
                WhisperNative.nativeSendText(
                    chatJid = message.chatJid,
                    localId = message.id,
                    text = message.body,
                    quotedId = message.quotedId,
                    quotedSender = message.quotedSenderJid,
                    quotedText = message.quotedBody,
                    mentionedJidsJson = message.mentionedJidsJson
                )
            } else if (message.mediaLocalPath.isNotBlank()) {
                val meta = runCatching { JSONObject(message.mediaMetaJson) }.getOrNull()
                WhisperNative.nativeSendMedia(
                    chatJid = message.chatJid,
                    localId = message.id,
                    kind = message.kind,
                    filePath = message.mediaLocalPath,
                    mimeType = meta?.optString("mimetype").orEmpty(),
                    fileName = meta?.optString("file_name").orEmpty(),
                    caption = message.body.takeUnless {
                        it == "Foto" || it == "Video" || it == "Stiker" || it == "Audio"
                    }.orEmpty(),
                    thumbPath = "",
                    durationSecs = meta?.optInt("duration_secs", 0) ?: 0
                )
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            app.themePreferences.setThemeMode(mode)
        }
    }

    fun logout() {
        viewModelScope.launch(Dispatchers.IO) {
            requestedAvatars.clear()
            requestedLids.clear()
            _selectedChatJid.value = null
            WhisperEngineHub.setActiveChat(null)
            WhisperNative.nativeLogout()
        }
    }
}
