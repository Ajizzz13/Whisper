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
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.whisper.messenger.bridge.classifyJid
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ContactResolver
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
            val lidToPn by viewModel.lidToPn.collectAsStateWithLifecycle()
            val stories by viewModel.stories.collectAsStateWithLifecycle()
            val hasContactsPermission by viewModel.hasContactsPermission.collectAsStateWithLifecycle()
            val syncingMetadata by viewModel.syncingMetadata.collectAsStateWithLifecycle()
            val selectedJid by viewModel.selectedChatJid.collectAsStateWithLifecycle()
            val messages by viewModel.activeMessages.collectAsStateWithLifecycle()

            val contactsByJid = remember(contacts) { contacts.associateBy { it.jid } }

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
                        val resolvedTitle = if (category == ChatCategory.DIRECT) {
                            ContactResolver.resolveDisplayName(
                                rawJid = jid,
                                fallbackPushName = activeChat?.displayName
                                    ?.takeUnless { ContactResolver.isFallbackLabel(it, jid) }
                                    .orEmpty(),
                                contactsByJid = contactsByJid,
                                lidToPn = lidToPn
                            )
                        } else {
                            activeChat?.displayName ?: jid
                        }
                        val resolvedAvatar = ContactResolver.resolveAvatarUrl(
                            rawJid = jid,
                            chatAvatarUrl = activeChat?.avatarUrl.orEmpty(),
                            contactsByJid = contactsByJid,
                            lidToPn = lidToPn
                        )
                        ChatScreen(
                            chatTitle = resolvedTitle,
                            chatJid = jid,
                            category = category,
                            isCommunityParent = isCommunityParent,
                            avatarUrl = resolvedAvatar,
                            metaSubtitle = activeChat?.subtitle.orEmpty(),
                            presence = engine.presenceByChat[jid],
                            connectionPhase = engine.phase,
                            messages = messages,
                            contactsByJid = contactsByJid,
                            lidToPn = lidToPn,
                            downloadingMediaIds = engine.downloadingMediaIds,
                            mediaErrors = engine.mediaErrors,
                            onBack = viewModel::closeChat,
                            onRequestAvatar = { targetJid, targetCat, isParent ->
                                viewModel.requestAvatar(targetJid, targetCat, isParent)
                            },
                            onRequestResolveLid = viewModel::requestResolveLid,
                            onSend = { text -> viewModel.sendMessage(jid, text) },
                            onSendMedia = { uri, kind, caption ->
                                viewModel.sendMedia(this, jid, uri, kind, caption)
                            },
                            onDownloadMedia = viewModel::downloadMessageMedia,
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
                            contactsByJid = contactsByJid,
                            lidToPn = lidToPn,
                            stories = stories,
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
                            onRequestResolveLid = viewModel::requestResolveLid,
                            onDownloadStoryMedia = viewModel::downloadStoryMedia,
                            onMarkStoryViewed = viewModel::markStoryViewed,
                            onSendStatusText = viewModel::sendStatusText,
                            onClearStatusNotice = viewModel::clearStatusNotice,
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
