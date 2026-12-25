package app.whisper.messenger.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.whisper.messenger.WhisperApp
import app.whisper.messenger.bridge.WhisperNative
import app.whisper.messenger.bridge.formatJidLabel
import app.whisper.messenger.bridge.phoneToJid
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.MessageEntity
import app.whisper.messenger.data.ThemeMode
import app.whisper.messenger.service.EngineUiState
import app.whisper.messenger.service.WhisperEngineHub
import app.whisper.messenger.service.WhisperService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

class WhisperViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WhisperApp
    private val chatDao = app.database.chatDao()
    private val messageDao = app.database.messageDao()

    val engineState: StateFlow<EngineUiState> = WhisperEngineHub.state

    val themeMode: StateFlow<ThemeMode> = app.themePreferences.themeMode.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ThemeMode.SYSTEM
    )

    val chats: StateFlow<List<ChatEntity>> = chatDao.observeAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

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
            val unreadIds = messageDao.getUnreadIncomingIds(chatJid)
            if (unreadIds.isNotEmpty()) {
                val isGroup = chatJid.endsWith("@g.us")
                val sender = if (isGroup) messageDao.getLatestIncomingSender(chatJid).orEmpty() else ""
                WhisperNative.nativeMarkRead(chatJid, sender, JSONArray(unreadIds).toString())
                messageDao.updateStatuses(chatJid, unreadIds, "read")
            }
        }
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
            chatDao.upsert(
                ChatEntity(
                    jid = chatJid,
                    displayName = existing?.displayName?.ifBlank { formatJidLabel(chatJid) } ?: formatJidLabel(chatJid),
                    isGroup = chatJid.endsWith("@g.us"),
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
            _selectedChatJid.value = null
            WhisperEngineHub.setActiveChat(null)
            WhisperNative.nativeLogout()
        }
    }
}
