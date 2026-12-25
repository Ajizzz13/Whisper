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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        viewModel.startService()
        handleDeepLink(intent)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val engine by viewModel.engineState.collectAsStateWithLifecycle()
            val chats by viewModel.chats.collectAsStateWithLifecycle()
            val selectedJid by viewModel.selectedChatJid.collectAsStateWithLifecycle()
            val messages by viewModel.activeMessages.collectAsStateWithLifecycle()

            LaunchedEffect(selectedJid) {
                if (selectedJid != null) {
                    viewModel.openChat(selectedJid!!)
                }
            }

            WhisperTheme(themeMode = themeMode) {
                val activeChat = chats.firstOrNull { it.jid == selectedJid }
                when {
                    engine.phase == ConnectionPhase.PAIRING_REQUIRED ||
                        (engine.phase == ConnectionPhase.INITIALIZING && chats.isEmpty()) ||
                        (engine.phase == ConnectionPhase.ERROR && chats.isEmpty()) -> {
                        PairingScreen(
                            state = engine,
                            onRequestPairCode = viewModel::requestPairCode,
                            onRetry = viewModel::restartService
                        )
                    }
                    selectedJid != null -> {
                        BackHandler { viewModel.closeChat() }
                        val jid = selectedJid!!
                        ChatScreen(
                            chatTitle = activeChat?.displayName ?: formatJidLabel(jid),
                            chatJid = jid,
                            presence = engine.presenceByChat[jid],
                            connectionPhase = engine.phase,
                            messages = messages,
                            onBack = viewModel::closeChat,
                            onSend = { text -> viewModel.sendMessage(jid, text) },
                            onRetryMessage = viewModel::retryMessage
                        )
                    }
                    else -> {
                        ChatListScreen(
                            engine = engine,
                            chats = chats,
                            themeMode = themeMode,
                            onOpenChat = viewModel::openChat,
                            onStartNewChat = viewModel::startNewChat,
                            onThemeChange = viewModel::setThemeMode,
                            onReconnect = viewModel::restartService,
                            onLogout = viewModel::logout
                        )
                    }
                }
            }
        }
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
