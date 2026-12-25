package app.whisper.messenger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.whisper.messenger.bridge.classifyJid
import app.whisper.messenger.bridge.formatJidLabel
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.service.WhisperService
import app.whisper.messenger.ui.WhisperViewModel
import app.whisper.messenger.ui.screens.ChatListScreen
import app.whisper.messenger.ui.screens.ChatScreen
import app.whisper.messenger.ui.screens.PairingScreen
import app.whisper.messenger.ui.theme.WhisperTheme

class MainActivity : ComponentActivity() {
    private val viewModel: WhisperViewModel by viewModels()

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val contactsPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshContactsPermission(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        viewModel.refreshContactsPermission(this)
        viewModel.startService()
        handleDeepLink(intent)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val engine by viewModel.engineState.collectAsStateWithLifecycle()
            val allChats by viewModel.allChats.collectAsStateWithLifecycle()
            val directChats by viewModel.directChats.collectAsStateWithLifecycle()
            val groupChats by viewModel.groupChats.collectAsStateWithLifecycle()
            val communityChats by viewModel.communityChats.collectAsStateWithLifecycle()
            val channelChats by viewModel.channelChats.collectAsStateWithLifecycle()
            val contacts by viewModel.contacts.collectAsStateWithLifecycle()
            val hasContactsPermission by viewModel.hasContactsPermission.collectAsStateWithLifecycle()
            val syncingMetadata by viewModel.syncingMetadata.collectAsStateWithLifecycle()
            val selectedJid by viewModel.selectedChatJid.collectAsStateWithLifecycle()
            val messages by viewModel.activeMessages.collectAsStateWithLifecycle()

            LaunchedEffect(selectedJid) {
                if (selectedJid != null) {
                    viewModel.openChat(selectedJid!!)
                }
            }

            WhisperTheme(themeMode = themeMode) {
                val activeChat = allChats.firstOrNull { it.jid == selectedJid }
                when {
                    engine.phase == ConnectionPhase.PAIRING_REQUIRED ||
                        (engine.phase == ConnectionPhase.INITIALIZING && allChats.isEmpty()) ||
                        (engine.phase == ConnectionPhase.ERROR && allChats.isEmpty()) -> {
                        PairingScreen(
                            state = engine,
                            onRequestPairCode = viewModel::requestPairCode,
                            onRetry = viewModel::restartService
                        )
                    }
                    selectedJid != null -> {
                        BackHandler { viewModel.closeChat() }
                        val jid = selectedJid!!
                        val category = activeChat?.category ?: classifyJid(jid)
                        val isCommunityParent = activeChat?.isCommunityParent ?: false
                        ChatScreen(
                            chatTitle = activeChat?.displayName ?: formatJidLabel(jid),
                            chatJid = jid,
                            category = category,
                            isCommunityParent = isCommunityParent,
                            avatarUrl = activeChat?.avatarUrl.orEmpty(),
                            metaSubtitle = activeChat?.subtitle.orEmpty(),
                            presence = engine.presenceByChat[jid],
                            connectionPhase = engine.phase,
                            messages = messages,
                            onBack = viewModel::closeChat,
                            onRequestAvatar = {
                                viewModel.requestAvatar(jid, category, isCommunityParent)
                            },
                            onSend = { text -> viewModel.sendMessage(jid, text) },
                            onRetryMessage = viewModel::retryMessage
                        )
                    }
                    else -> {
                        ChatListScreen(
                            engine = engine,
                            directChats = directChats,
                            groupChats = groupChats,
                            communityChats = communityChats,
                            channelChats = channelChats,
                            contacts = contacts,
                            hasContactsPermission = hasContactsPermission,
                            syncingMetadata = syncingMetadata,
                            themeMode = themeMode,
                            onOpenChat = viewModel::openChat,
                            onOpenContact = viewModel::openChatWithContact,
                            onStartNewChat = viewModel::startNewChat,
                            onRequestContactsPermission = {
                                contactsPermission.launch(Manifest.permission.READ_CONTACTS)
                            },
                            onSyncMetadata = { viewModel.requestSyncMetadata(this) },
                            onRequestAvatar = viewModel::requestAvatar,
                            onThemeChange = viewModel::setThemeMode,
                            onReconnect = viewModel::restartService,
                            onLogout = viewModel::logout
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshContactsPermission(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val jid = intent?.getStringExtra(WhisperService.EXTRA_CHAT_JID)
        if (!jid.isNullOrBlank()) {
            viewModel.openChat(jid)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
