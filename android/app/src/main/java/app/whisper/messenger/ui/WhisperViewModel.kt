package app.whisper.messenger.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.whisper.messenger.WhisperApp
import app.whisper.messenger.bridge.WhisperNative
import app.whisper.messenger.bridge.classifyJid
import app.whisper.messenger.bridge.formatJidLabel
import app.whisper.messenger.bridge.phoneToJid
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.DeviceContactsLoader
import app.whisper.messenger.data.MessageEntity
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class WhisperViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WhisperApp
    private val chatDao = app.database.chatDao()
    private val contactDao = app.database.contactDao()
    private val messageDao = app.database.messageDao()
    private val requestedAvatars = ConcurrentHashMap.newKeySet<String>()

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

    private val _hasContactsPermission = MutableStateFlow(DeviceContactsLoader.hasPermission(app))
    val hasContactsPermission: StateFlow<Boolean> = _hasContactsPermission.asStateFlow()

    private val _syncingMetadata = MutableStateFlow(false)
    val syncingMetadata: StateFlow<Boolean> = _syncingMetadata.asStateFlow()

    private val _selectedChatJid = MutableStateFlow<String?>(null)
    val selectedChatJid: StateFlow<String?> = _selectedChatJid.asStateFlow()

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
                    (chat.displayName.startsWith("+") || chat.displayName == chat.jid.substringBefore("@"))
                ) {
                    chatDao.updateDisplayName(contact.jid, contact.name)
                }
            }
        }
    }

    fun requestSyncMetadata(context: Context) {
        if (_syncingMetadata.value) return
        _syncingMetadata.value = true
        requestedAvatars.clear()
        syncDeviceContacts(context)
        viewModelScope.launch(Dispatchers.IO) {
            if (WhisperNative.ensureLoaded()) {
                WhisperNative.nativeSyncMetadata()
            }
            delay(1_200)
            _syncingMetadata.value = false
        }
    }

    fun requestAvatar(jid: String, category: String, isCommunityParent: Boolean) {
        if (category == ChatCategory.CHANNEL || jid.endsWith("@newsletter")) return
        if (requestedAvatars.add(jid)) {
            viewModelScope.launch(Dispatchers.IO) {
                if (WhisperNative.ensureLoaded()) {
                    WhisperNative.nativeFetchAvatar(jid, category, isCommunityParent)
                }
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

    fun sendMessage(chatJid: String, rawText: String) {
        if (chatJid.endsWith("@newsletter")) return
        val text = rawText.trim()
        if (text.isEmpty()) return
        val localId = "local-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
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
                    status = "pending"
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
                    unreadCount = 0
                )
            )
            WhisperNative.nativeSendText(chatJid, localId, text)
        }
    }

    fun retryMessage(message: MessageEntity) {
        if (!message.isFromMe || message.status != "failed") return
        viewModelScope.launch(Dispatchers.IO) {
            messageDao.updateStatus(message.id, "pending")
            WhisperNative.nativeSendText(message.chatJid, message.id, message.body)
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
            _selectedChatJid.value = null
            WhisperEngineHub.setActiveChat(null)
            WhisperNative.nativeLogout()
        }
    }
}
