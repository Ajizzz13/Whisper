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
import app.whisper.messenger.bridge.formatJidLabel
import app.whisper.messenger.bridge.parseWhisperEvent
import app.whisper.messenger.data.ChatEntity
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

    private suspend fun handleEvent(event: WhisperEvent) {
        val app = application as WhisperApp
        val chatDao = app.database.chatDao()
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
            }
            is WhisperEvent.LoggedOut -> {
                chatDao.clearAll()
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
                val label = when {
                    !event.isGroup && !event.isFromMe && event.pushName.isNotBlank() -> event.pushName
                    existing != null && existing.displayName.isNotBlank() -> existing.displayName
                    else -> formatJidLabel(event.chatJid)
                }
                val unread = when {
                    event.isFromMe || isViewingChat -> 0
                    else -> (existing?.unreadCount ?: 0) + 1
                }
                chatDao.upsert(
                    ChatEntity(
                        jid = event.chatJid,
                        displayName = label,
                        isGroup = event.isGroup,
                        lastMessage = event.body,
                        lastMessageAt = event.timestampMs,
                        lastFromMe = event.isFromMe,
                        lastStatus = status,
                        unreadCount = unread
                    )
                )

                if (!event.isFromMe && !isViewingChat) {
                    postMessageNotification(event.chatJid, label, event.body)
                }
                if (!event.isFromMe && isViewingChat) {
                    val sender = if (event.isGroup) event.senderJid else ""
                    val idsJson = JSONArray(listOf(event.id)).toString()
                    WhisperNative.nativeMarkRead(event.chatJid, sender, idsJson)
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
