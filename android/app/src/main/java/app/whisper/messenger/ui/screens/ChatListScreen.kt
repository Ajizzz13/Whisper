package app.whisper.messenger.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.VideoView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.whisper.messenger.R
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.ContactResolver
import app.whisper.messenger.data.StickerEntity
import app.whisper.messenger.data.StickerMeta
import app.whisper.messenger.data.StoryEntity
import app.whisper.messenger.data.ThemeMode
import app.whisper.messenger.service.ChatPresenceInfo
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.service.EngineUiState
import app.whisper.messenger.ui.components.AvatarImage
import app.whisper.messenger.ui.components.LocalMediaImage
import app.whisper.messenger.ui.components.StickerInfoSheetContent
import app.whisper.messenger.ui.components.StickerLibrarySheetContent
import app.whisper.messenger.ui.theme.LocalWhisperColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HomeTab(
    val label: String,
    val iconRes: Int,
    val isUpdatesTab: Boolean
)

private val ListSmoothEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

private val HOME_TABS = listOf(
    HomeTab("Chat", R.drawable.ic_tab_chat, isUpdatesTab = false),
    HomeTab("Pembaruan", R.drawable.ic_tab_channel, isUpdatesTab = true)
)

private data class StoryAuthorGroup(
    val key: String,
    val displayName: String,
    val avatarUrl: String,
    val isFromMe: Boolean,
    val hasUnviewed: Boolean,
    val latestTimestampMs: Long,
    val stories: List<StoryEntity>
)

private val STATUS_BG_PRESETS = listOf(
    0xFF1E6E4F.toInt(),
    0xFF1F4E79.toInt(),
    0xFF6B3E5E.toInt(),
    0xFF7B4B2A.toInt(),
    0xFF2E3A46.toInt()
)

private sealed interface ChatFeedItem {
    val key: String
    val sortTimeMs: Long

    data class Single(val chat: ChatEntity) : ChatFeedItem {
        override val key: String = chat.jid
        override val sortTimeMs: Long = chat.lastMessageAt
    }

    data class CommunityGroup(
        val parent: ChatEntity,
        val subgroups: List<ChatEntity>
    ) : ChatFeedItem {
        override val key: String = "community:${parent.jid}"
        override val sortTimeMs: Long = maxOf(
            parent.lastMessageAt,
            subgroups.maxOfOrNull { it.lastMessageAt } ?: 0L
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    engine: EngineUiState,
    directChats: List<ChatEntity>,
    groupChats: List<ChatEntity>,
    communityChats: List<ChatEntity>,
    channelChats: List<ChatEntity>,
    contacts: List<ContactEntity>,
    contactsByJid: Map<String, ContactEntity>,
    lidToPn: Map<String, String>,
    stories: List<StoryEntity>,
    stickers: List<StickerEntity>,
    hasContactsPermission: Boolean,
    syncingMetadata: Boolean,
    themeMode: ThemeMode,
    onOpenChat: (String) -> Unit,
    onOpenContact: (ContactEntity) -> Unit,
    onStartNewChat: (phone: String, name: String) -> String?,
    onRequestContactsPermission: () -> Unit,
    onSyncMetadata: () -> Unit,
    onRequestAvatar: (jid: String, category: String, isCommunityParent: Boolean) -> Unit,
    onRequestResolveLid: (String) -> Unit,
    onDownloadStoryMedia: (StoryEntity) -> Unit,
    onMarkStoryViewed: (String) -> Unit,
    onSendStatusText: (text: String, bgArgb: Int) -> Unit,
    onClearStatusNotice: () -> Unit,
    onRemoveFavoriteSticker: (String) -> Unit,
    onCreateCustomSticker: (uri: Uri, cropSquare: Boolean, packName: String, author: String, emojisText: String) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onReconnect: () -> Unit,
    onLogout: () -> Unit
) {
    val colors = LocalWhisperColors.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showContactsSheet by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showStickersSheet by remember { mutableStateOf(false) }
    var stickersInitialTab by remember { mutableIntStateOf(0) }
    var inspectedSticker by remember { mutableStateOf<StickerEntity?>(null) }
    var showCreateStatus by remember { mutableStateOf(false) }
    var activeStoryGroup by remember { mutableStateOf<StoryAuthorGroup?>(null) }
    val collapsedCommunities = remember { mutableStateMapOf<String, Boolean>() }

    val activeTab = HOME_TABS[selectedTab.coerceIn(0, HOME_TABS.lastIndex)]
    val isUpdatesTab = activeTab.isUpdatesTab

    val resolvedDirectChats = remember(directChats, contactsByJid, lidToPn) {
        directChats.map { chat ->
            val resolvedName = ContactResolver.resolveDisplayName(
                rawJid = chat.jid,
                fallbackPushName = chat.displayName
                    .takeUnless { ContactResolver.isFallbackLabel(it, chat.jid) }
                    .orEmpty(),
                contactsByJid = contactsByJid,
                lidToPn = lidToPn
            )
            val resolvedAvatar = ContactResolver.resolveAvatarUrl(
                rawJid = chat.jid,
                chatAvatarUrl = chat.avatarUrl,
                contactsByJid = contactsByJid,
                lidToPn = lidToPn
            )
            chat.copy(displayName = resolvedName, avatarUrl = resolvedAvatar)
        }
    }

    val storyGroups = remember(stories, contactsByJid, lidToPn) {
        stories
            .groupBy { st ->
                if (st.isFromMe) "__me__"
                else ContactResolver.resolvePnJid(st.senderPn.ifBlank { st.senderJid }, lidToPn)
            }
            .map { (key, list) ->
                val sorted = list.sortedBy { it.timestampMs }
                val latest = sorted.last()
                val isMe = key == "__me__"
                val displayName = if (isMe) {
                    "Status Saya"
                } else {
                    ContactResolver.resolveDisplayName(
                        rawJid = key,
                        fallbackPushName = latest.senderName
                            .takeUnless { ContactResolver.isFallbackLabel(it, key) }
                            .orEmpty(),
                        contactsByJid = contactsByJid,
                        lidToPn = lidToPn
                    )
                }
                val avatarUrl = if (isMe) {
                    ""
                } else {
                    ContactResolver.resolveAvatarUrl(
                        rawJid = key,
                        chatAvatarUrl = "",
                        contactsByJid = contactsByJid,
                        lidToPn = lidToPn
                    )
                }
                StoryAuthorGroup(
                    key = key,
                    displayName = displayName,
                    avatarUrl = avatarUrl,
                    isFromMe = isMe,
                    hasUnviewed = !isMe && sorted.any { !it.viewed },
                    latestTimestampMs = latest.timestampMs,
                    stories = sorted
                )
            }
            .sortedWith(
                compareByDescending<StoryAuthorGroup> { it.isFromMe }
                    .thenByDescending { it.hasUnviewed }
                    .thenByDescending { it.latestTimestampMs }
            )
    }

    val chatUnreadTotal = remember(resolvedDirectChats, groupChats, communityChats) {
        resolvedDirectChats.count { it.unreadCount > 0 } +
            groupChats.count { it.unreadCount > 0 } +
            communityChats.count { it.unreadCount > 0 }
    }
    val updatesUnreadTotal = remember(channelChats, storyGroups) {
        channelChats.count { it.unreadCount > 0 } + storyGroups.count { it.hasUnviewed }
    }

    val unifiedFeed = remember(resolvedDirectChats, groupChats, communityChats, searchQuery) {
        buildUnifiedChatFeed(
            directChats = resolvedDirectChats,
            groupChats = groupChats,
            communityChats = communityChats,
            query = searchQuery
        )
    }

    val filteredChannels = remember(channelChats, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        if (q.isEmpty()) channelChats
        else channelChats.filter { matchesQuery(it, q) }
    }

    Scaffold(
        containerColor = colors.canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.topBar,
                    titleContentColor = colors.onTopBar,
                    actionIconContentColor = colors.onTopBar
                ),
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    text = if (isUpdatesTab) "Cari saluran" else "Cari chat, grup, komunitas",
                                    color = colors.onTopBarMuted
                                )
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colors.onTopBar,
                                unfocusedTextColor = colors.onTopBar,
                                cursorColor = colors.onTopBar,
                                focusedBorderColor = colors.onTopBar.copy(alpha = 0.7f),
                                unfocusedBorderColor = colors.onTopBar.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text(
                                text = if (isUpdatesTab) "Pembaruan" else "Whisper",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 21.sp,
                                color = colors.onTopBar
                            )
                            val subtitle = when (engine.phase) {
                                ConnectionPhase.CONNECTED -> when {
                                    syncingMetadata -> "Menyinkronkan grup, saluran & kontak"
                                    engine.historySyncing -> "Menyinkronkan riwayat"
                                    else -> "Terhubung"
                                }
                                ConnectionPhase.CONNECTING -> "Menghubungkan..."
                                ConnectionPhase.DISCONNECTED -> "Terputus"
                                ConnectionPhase.ERROR -> "Gagal terhubung"
                                else -> engine.statusMessage
                            }
                            Text(
                                text = subtitle,
                                fontSize = 12.sp,
                                color = colors.onTopBarMuted
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (searchOpen) {
                                searchQuery = ""
                                searchOpen = false
                            } else {
                                searchOpen = true
                            }
                        }
                    ) {
                        Icon(
                            painter = painterResource(
                                if (searchOpen) R.drawable.ic_close else R.drawable.ic_search
                            ),
                            contentDescription = if (searchOpen) "Tutup pencarian" else "Cari percakapan",
                            tint = colors.onTopBar
                        )
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = "Buka pengaturan",
                            tint = colors.onTopBar
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = colors.surface,
                contentColor = colors.primaryInk
            ) {
                HOME_TABS.forEachIndexed { index, tab ->
                    val unread = if (tab.isUpdatesTab) updatesUnreadTotal else chatUnreadTotal
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = {
                            selectedTab = index
                            searchQuery = ""
                            searchOpen = false
                        },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (unread > 0) {
                                        Badge(
                                            containerColor = colors.accentGreen,
                                            contentColor = Color(0xFF0B141A)
                                        ) {
                                            Text(
                                                text = if (unread > 99) "99+" else unread.toString(),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    painter = painterResource(tab.iconRes),
                                    contentDescription = tab.label,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        },
                        label = {
                            Text(
                                text = tab.label,
                                fontSize = 12.sp,
                                fontWeight = if (selectedTab == index) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = colors.primaryInk,
                            indicatorColor = colors.accentGreen.copy(alpha = 0.22f),
                            unselectedIconColor = colors.secondaryInk,
                            unselectedTextColor = colors.secondaryInk
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            if (isUpdatesTab) {
                FloatingActionButton(
                    onClick = { showCreateStatus = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = "Buat status teks baru"
                    )
                }
            } else {
                FloatingActionButton(
                    onClick = { showContactsSheet = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_new_chat),
                        contentDescription = "Pilih kontak untuk chat baru"
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AnimatedVisibility(
                visible = engine.phase == ConnectionPhase.DISCONNECTED || engine.phase == ConnectionPhase.ERROR,
                enter = expandVertically(tween(200, easing = ListSmoothEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180, easing = ListSmoothEasing)) + fadeOut(tween(140))
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surface)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = engine.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryInk,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onReconnect) {
                            Text("Hubungkan Ulang")
                        }
                    }
                    HorizontalDivider(color = colors.divider)
                }
            }

            AnimatedVisibility(
                visible = !engine.statusNotice.isNullOrBlank(),
                enter = expandVertically(tween(200, easing = ListSmoothEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180, easing = ListSmoothEasing)) + fadeOut(tween(140))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = engine.statusNotice.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primaryInk,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearStatusNotice) {
                        Text("Tutup")
                    }
                }
            }

            AnimatedContent(
                targetState = isUpdatesTab,
                transitionSpec = {
                    val direction = if (targetState) 1 else -1
                    (slideInHorizontally(
                        animationSpec = tween(220, easing = ListSmoothEasing),
                        initialOffsetX = { w -> direction * (w / 6) }
                    ) + fadeIn(tween(180, easing = ListSmoothEasing))) togetherWith (
                        slideOutHorizontally(
                            animationSpec = tween(200, easing = ListSmoothEasing),
                            targetOffsetX = { w -> -direction * (w / 6) }
                        ) + fadeOut(tween(140, easing = ListSmoothEasing))
                    )
                },
                label = "whisper_tab_transition"
            ) { updatesMode ->
                if (updatesMode) {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        if (searchQuery.isBlank()) {
                            item(key = "stories_section", contentType = "stories") {
                                StoriesStripSection(
                                    storyGroups = storyGroups,
                                    onAddStatus = { showCreateStatus = true },
                                    onOpenGroup = { group -> activeStoryGroup = group },
                                    onRequestAvatar = { jid ->
                                        onRequestAvatar(jid, ChatCategory.DIRECT, false)
                                    }
                                )
                                HorizontalDivider(color = colors.divider)
                            }
                        }

                        item(key = "channels_header", contentType = "header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Saluran",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primaryInk
                                )
                                if (filteredChannels.isNotEmpty()) {
                                    TextButton(
                                        onClick = onSyncMetadata,
                                        enabled = !syncingMetadata
                                    ) {
                                        Text(if (syncingMetadata) "Menyinkronkan..." else "Segarkan")
                                    }
                                }
                            }
                        }

                        if (filteredChannels.isEmpty()) {
                            item(key = "channels_empty", contentType = "empty") {
                                EmptyChannelsInline(
                                    hasSearch = searchQuery.isNotBlank(),
                                    syncingMetadata = syncingMetadata,
                                    onSyncMetadata = onSyncMetadata
                                )
                            }
                        } else {
                            items(
                                items = filteredChannels,
                                key = { it.jid },
                                contentType = { "channel_row" }
                            ) { channel ->
                                Column(
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(160, easing = ListSmoothEasing),
                                        placementSpec = spring(
                                            dampingRatio = 0.9f,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                ) {
                                    ChatRow(
                                        chat = channel,
                                        presence = null,
                                        onRequestAvatar = { },
                                        onClick = { onOpenChat(channel.jid) }
                                    )
                                    HorizontalDivider(
                                        color = colors.divider,
                                        modifier = Modifier.padding(start = 76.dp)
                                    )
                                }
                            }
                        }
                        item { Spacer(modifier = Modifier.height(80.dp)) }
                    }
                } else {
                    if (unifiedFeed.isEmpty()) {
                        EmptyTabState(
                            hasSearch = searchQuery.isNotBlank(),
                            onStartNewChat = { showContactsSheet = true }
                        )
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(
                                items = unifiedFeed,
                                key = { it.key },
                                contentType = { item ->
                                    if (item is ChatFeedItem.CommunityGroup) "community_block" else "chat_row"
                                }
                            ) { item ->
                                Column(
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(160, easing = ListSmoothEasing),
                                        placementSpec = spring(
                                            dampingRatio = 0.9f,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                ) {
                                    when (item) {
                                        is ChatFeedItem.Single -> {
                                            LaunchedEffect(item.chat.jid, lidToPn[item.chat.jid]) {
                                                if (item.chat.category == ChatCategory.DIRECT &&
                                                    item.chat.jid.endsWith("@lid") &&
                                                    lidToPn[item.chat.jid] == null
                                                ) {
                                                    onRequestResolveLid(item.chat.jid)
                                                }
                                            }
                                            val avatarTarget = if (item.chat.category == ChatCategory.DIRECT) {
                                                ContactResolver.resolvePnJid(item.chat.jid, lidToPn)
                                            } else {
                                                item.chat.jid
                                            }
                                            ChatRow(
                                                chat = item.chat,
                                                presence = engine.presenceByChat[item.chat.jid],
                                                contactsByJid = contactsByJid,
                                                lidToPn = lidToPn,
                                                onRequestAvatar = {
                                                    onRequestAvatar(
                                                        avatarTarget,
                                                        item.chat.category,
                                                        item.chat.isCommunityParent
                                                    )
                                                },
                                                onClick = { onOpenChat(item.chat.jid) }
                                            )
                                            HorizontalDivider(
                                                color = colors.divider,
                                                modifier = Modifier.padding(start = 76.dp)
                                            )
                                        }
                                        is ChatFeedItem.CommunityGroup -> {
                                            val isCollapsed = searchQuery.isBlank() &&
                                                (collapsedCommunities[item.parent.jid] == true)
                                            CommunityBlock(
                                                parent = item.parent,
                                                subgroups = item.subgroups,
                                                expanded = !isCollapsed,
                                                presenceByChat = engine.presenceByChat,
                                                contactsByJid = contactsByJid,
                                                lidToPn = lidToPn,
                                                onToggleExpand = {
                                                    if (item.subgroups.isNotEmpty()) {
                                                        collapsedCommunities[item.parent.jid] = !isCollapsed
                                                    } else {
                                                        onOpenChat(item.parent.jid)
                                                    }
                                                },
                                                onOpenChat = onOpenChat,
                                                onRequestAvatar = onRequestAvatar
                                            )
                                            HorizontalDivider(
                                                color = colors.divider,
                                                modifier = Modifier.padding(start = 76.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(80.dp)) }
                        }
                    }
                }
            }
        }
    }

    val openGroup = activeStoryGroup
    if (openGroup != null) {
        val freshStories = remember(stories, openGroup.key, lidToPn) {
            stories.filter { st ->
                val key = if (st.isFromMe) "__me__"
                else ContactResolver.resolvePnJid(st.senderPn.ifBlank { st.senderJid }, lidToPn)
                key == openGroup.key
            }.sortedBy { it.timestampMs }.ifEmpty { openGroup.stories }
        }
        StoryViewerDialog(
            authorName = openGroup.displayName,
            authorAvatarUrl = openGroup.avatarUrl,
            stories = freshStories,
            downloadingMediaIds = engine.downloadingMediaIds,
            mediaErrors = engine.mediaErrors,
            onMarkViewed = onMarkStoryViewed,
            onDownloadMedia = onDownloadStoryMedia,
            onDismiss = { activeStoryGroup = null }
        )
    }

    if (showCreateStatus) {
        CreateStatusDialog(
            onDismiss = { showCreateStatus = false },
            onPublish = { text, bg ->
                showCreateStatus = false
                onSendStatusText(text, bg)
            }
        )
    }

    if (showContactsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showContactsSheet = false },
            sheetState = sheetState,
            containerColor = colors.surface
        ) {
            ContactsPickerSheet(
                contacts = contacts,
                hasContactsPermission = hasContactsPermission,
                onRequestContactsPermission = onRequestContactsPermission,
                onSelectContact = { contact ->
                    showContactsSheet = false
                    onOpenContact(contact)
                },
                onRequestAvatar = { contact ->
                    onRequestAvatar(contact.jid, ChatCategory.DIRECT, false)
                },
                onSubmitManual = { phone, name ->
                    val err = onStartNewChat(phone, name)
                    if (err == null) {
                        showContactsSheet = false
                    }
                    err
                }
            )
        }
    }

    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            containerColor = colors.surface
        ) {
            SettingsSheetContent(
                engine = engine,
                themeMode = themeMode,
                syncingMetadata = syncingMetadata,
                stickerCount = stickers.size,
                onOpenStickers = {
                    showSettings = false
                    stickersInitialTab = 0
                    showStickersSheet = true
                },
                onSyncMetadata = onSyncMetadata,
                onThemeChange = onThemeChange,
                onReconnect = {
                    showSettings = false
                    onReconnect()
                },
                onLogout = {
                    showSettings = false
                    onLogout()
                }
            )
        }
    }

    if (showStickersSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showStickersSheet = false },
            sheetState = sheetState,
            containerColor = colors.surface
        ) {
            StickerLibrarySheetContent(
                stickers = stickers,
                canSendToChat = false,
                initialTab = stickersInitialTab,
                onSendSticker = { },
                onInspectSticker = { sticker -> inspectedSticker = sticker },
                onCreateSticker = { uri, cropSquare, packName, author, emojisText, _ ->
                    onCreateCustomSticker(uri, cropSquare, packName, author, emojisText)
                    stickersInitialTab = 0
                }
            )
        }
    }

    val stickerDetail = inspectedSticker
    if (stickerDetail != null) {
        val stillFav = stickers.any { it.id == stickerDetail.id }
        ModalBottomSheet(
            onDismissRequest = { inspectedSticker = null },
            containerColor = colors.surface
        ) {
            StickerInfoSheetContent(
                filePath = stickerDetail.localPath,
                isAnimated = stickerDetail.isAnimated,
                isFavorite = stillFav,
                overrideMeta = StickerMeta(
                    packId = stickerDetail.packId,
                    packName = stickerDetail.packName,
                    author = stickerDetail.author,
                    emojis = stickerDetail.emojis.split(" ").filter { it.isNotBlank() }
                ),
                canSendToChat = false,
                onToggleFavorite = {
                    if (stillFav) {
                        onRemoveFavoriteSticker(stickerDetail.id)
                        inspectedSticker = null
                    }
                }
            )
        }
    }
}

@Composable
private fun StoriesStripSection(
    storyGroups: List<StoryAuthorGroup>,
    onAddStatus: () -> Unit,
    onOpenGroup: (StoryAuthorGroup) -> Unit,
    onRequestAvatar: (String) -> Unit
) {
    val colors = LocalWhisperColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 14.dp)
    ) {
        Text(
            text = "Status",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.primaryInk,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "add_my_status") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(68.dp)
                        .clickable(role = Role.Button, onClick = onAddStatus)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = "Tambah status",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tambah",
                        fontSize = 12.sp,
                        color = colors.primaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            items(storyGroups, key = { it.key }) { group ->
                val ringColor = when {
                    group.isFromMe -> colors.divider
                    group.hasUnviewed -> colors.accentGreen
                    else -> colors.divider
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(68.dp)
                        .clickable(role = Role.Button) { onOpenGroup(group) }
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .border(2.dp, ringColor, CircleShape)
                            .padding(3.dp)
                    ) {
                        AvatarImage(
                            url = group.avatarUrl,
                            label = group.displayName,
                            textSize = 18.sp,
                            onMissingUrl = if (!group.isFromMe && group.key != "__me__") {
                                { onRequestAvatar(group.key) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (group.isFromMe) "Saya" else group.displayName,
                        fontSize = 12.sp,
                        color = colors.primaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (storyGroups.isEmpty()) {
            Text(
                text = "Status kontak yang aktif 24 jam terakhir muncul di sini.",
                fontSize = 12.sp,
                color = colors.secondaryInk,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun StoryViewerDialog(
    authorName: String,
    authorAvatarUrl: String,
    stories: List<StoryEntity>,
    downloadingMediaIds: Set<String>,
    mediaErrors: Map<String, String>,
    onMarkViewed: (String) -> Unit,
    onDownloadMedia: (StoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var index by remember { mutableIntStateOf(0) }
    val safeIndex = index.coerceIn(0, (stories.size - 1).coerceAtLeast(0))
    val current = stories.getOrNull(safeIndex) ?: run {
        onDismiss()
        return
    }

    var isPaused by remember { mutableStateOf(false) }
    var videoProgress by remember(current.id) { mutableFloatStateOf(0f) }
    var videoPlaybackError by remember(current.id) { mutableStateOf<String?>(null) }
    var videoPrepared by remember(current.id) { mutableStateOf(false) }
    val staticProgress = remember(current.id) { Animatable(0f) }

    val localExists = remember(current.mediaLocalPath) {
        current.mediaLocalPath.isNotBlank() && File(current.mediaLocalPath).exists()
    }
    val isDownloading = current.id in downloadingMediaIds
    val mediaError = mediaErrors[current.id] ?: videoPlaybackError
    val needsMediaDownload = (current.kind == "image" || current.kind == "video") && !localExists

    LaunchedEffect(current.id) {
        onMarkViewed(current.id)
    }

    // Automatically download story media when opened so users stream inline without manual clicks.
    LaunchedEffect(current.id, needsMediaDownload, isDownloading, mediaErrors[current.id]) {
        if (needsMediaDownload && !isDownloading && mediaErrors[current.id] == null) {
            onDownloadMedia(current)
        }
    }

    // Advance text & image stories automatically over 5 seconds; pause when pressed or loading.
    LaunchedEffect(current.id, current.kind, localExists, isPaused) {
        val readyForTimer = current.kind == "text" || (current.kind == "image" && localExists)
        if (!readyForTimer) return@LaunchedEffect
        if (isPaused) {
            staticProgress.stop()
            return@LaunchedEffect
        }
        val remaining = (1f - staticProgress.value).coerceIn(0f, 1f)
        val durationMs = (remaining * 5000f).toInt().coerceAtLeast(120)
        staticProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
        )
        if (staticProgress.value >= 0.999f) {
            if (safeIndex < stories.lastIndex) index = safeIndex + 1
            else onDismiss()
        }
    }

    val bgColor = remember(current.bgArgb, current.kind) {
        if (current.kind == "text" && current.bgArgb != 0) Color(current.bgArgb)
        else Color(0xFF0B141A)
    }

    val activeProgress = if (current.kind == "video") videoProgress else staticProgress.value

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgColor)
        ) {
            // Native streaming content + WhatsApp-style tap left/right & hold-to-pause gesture layer.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(safeIndex, stories.size) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downTime = System.currentTimeMillis()
                            var pausedByHold = false
                            while (true) {
                                val event = awaitPointerEvent(
                                    pass = androidx.compose.ui.input.pointer.PointerEventPass.Main
                                )
                                val heldMs = System.currentTimeMillis() - downTime
                                if (!pausedByHold && heldMs >= 180L) {
                                    pausedByHold = true
                                    isPaused = true
                                }
                                if (event.changes.none { it.pressed }) break
                            }
                            if (pausedByHold) {
                                isPaused = false
                            } else {
                                val tapX = down.position.x
                                if (tapX < size.width * 0.30f) {
                                    if (safeIndex > 0) index = safeIndex - 1
                                } else {
                                    if (safeIndex < stories.lastIndex) index = safeIndex + 1
                                    else onDismiss()
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                when {
                    current.kind == "image" && localExists -> {
                        LocalMediaImage(
                            filePath = current.mediaLocalPath,
                            contentDescription = current.body.ifBlank { "Foto status" },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 72.dp, bottom = 52.dp)
                        )
                    }
                    current.kind == "video" && localExists && videoPlaybackError == null -> {
                        StoryVideoPlayer(
                            filePath = current.mediaLocalPath,
                            storyId = current.id,
                            paused = isPaused,
                            onPrepared = { videoPrepared = true },
                            onProgress = { progress -> videoProgress = progress },
                            onComplete = {
                                if (safeIndex < stories.lastIndex) index = safeIndex + 1
                                else onDismiss()
                            },
                            onError = { msg -> videoPlaybackError = msg },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 68.dp, bottom = 52.dp)
                        )
                        if (!videoPrepared) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    }
                    needsMediaDownload || videoPlaybackError != null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 28.dp)
                        ) {
                            if (isDownloading || (needsMediaDownload && mediaError == null)) {
                                CircularProgressIndicator(color = Color.White)
                                Text(
                                    text = if (current.kind == "video") "Memuat video status..." else "Memuat foto status...",
                                    color = Color.White
                                )
                            } else {
                                Text(
                                    text = mediaError ?: "Gagal memuat media status",
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = {
                                        videoPlaybackError = null
                                        onDownloadMedia(current)
                                    }
                                ) {
                                    Text("Coba Lagi", color = Color.White)
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = current.body.ifBlank { "Status" },
                            color = Color.White,
                            fontSize = 24.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 84.dp)
                        )
                    }
                }
            }

            // Header bar with animated progress segments
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    stories.forEachIndexed { idx, _ ->
                        val segmentProgress = when {
                            idx < safeIndex -> 1f
                            idx == safeIndex -> activeProgress
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { segmentProgress },
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AvatarImage(
                        url = authorAvatarUrl,
                        label = authorName,
                        textSize = 14.sp,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = authorName,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = formatTimestamp(current.timestampMs),
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = "Tutup status",
                            tint = Color.White
                        )
                    }
                }
            }

            val showCaption = (current.kind == "image" || current.kind == "video") &&
                current.body.isNotBlank() &&
                current.body != "Foto" &&
                current.body != "Video"
            if (showCaption) {
                Text(
                    text = current.body,
                    color = Color.White,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun StoryVideoPlayer(
    filePath: String,
    storyId: String,
    paused: Boolean,
    onPrepared: () -> Unit,
    onProgress: (Float) -> Unit,
    onComplete: () -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var videoViewRef by remember(storyId) { mutableStateOf<VideoView?>(null) }

    LaunchedEffect(videoViewRef, paused, storyId) {
        val vv = videoViewRef ?: return@LaunchedEffect
        if (paused) {
            runCatching { if (vv.isPlaying) vv.pause() }
        } else {
            runCatching { vv.start() }
            while (isActive) {
                val dur = runCatching { vv.duration }.getOrDefault(0)
                val pos = runCatching { vv.currentPosition }.getOrDefault(0)
                if (dur > 0) {
                    onProgress((pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f))
                }
                delay(50L)
            }
        }
    }

    DisposableEffect(storyId) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
        }
    }

    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                setVideoPath(filePath)
                setOnPreparedListener { mp ->
                    mp.isLooping = false
                    onPrepared()
                    if (!paused) start()
                }
                setOnCompletionListener {
                    onProgress(1f)
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    onError("Video status tidak dapat diputar di perangkat ini.")
                    true
                }
                videoViewRef = this
            }
        },
        update = { view ->
            videoViewRef = view
        },
        modifier = modifier
    )
}

@Composable
private fun CreateStatusDialog(
    onDismiss: () -> Unit,
    onPublish: (text: String, bgArgb: Int) -> Unit
) {
    var text by remember { mutableStateOf("") }
    var selectedBg by remember { mutableIntStateOf(STATUS_BG_PRESETS.first()) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(selectedBg))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Status Teks Baru",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Tulis status Anda...", color = Color.White.copy(alpha = 0.75f)) },
                minLines = 3,
                maxLines = 6,
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Color.White,
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.65f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                STATUS_BG_PRESETS.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (argb == selectedBg) 2.5.dp else 1.dp,
                                color = if (argb == selectedBg) Color.White else Color.White.copy(alpha = 0.4f),
                                shape = CircleShape
                            )
                            .clickable(role = Role.Button) { selectedBg = argb }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Batal", color = Color.White)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onPublish(text, selectedBg) },
                    enabled = text.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(selectedBg)
                    )
                ) {
                    Text("Kirim")
                }
            }
        }
    }
}

@Composable
private fun EmptyChannelsInline(
    hasSearch: Boolean,
    syncingMetadata: Boolean,
    onSyncMetadata: () -> Unit
) {
    val colors = LocalWhisperColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (hasSearch) "Saluran tidak ditemukan" else "Belum ada saluran",
            style = MaterialTheme.typography.titleMedium,
            color = colors.primaryInk,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (hasSearch) {
                "Coba kata kunci lain."
            } else {
                "Saluran yang Anda ikuti muncul di tab Pembaruan dan terpisah dari chat."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryInk,
            textAlign = TextAlign.Center
        )
        if (!hasSearch) {
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedButton(
                onClick = onSyncMetadata,
                enabled = !syncingMetadata,
                modifier = Modifier.height(48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                if (syncingMetadata) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Sinkronkan Saluran")
            }
        }
    }
}

private fun buildUnifiedChatFeed(
    directChats: List<ChatEntity>,
    groupChats: List<ChatEntity>,
    communityChats: List<ChatEntity>,
    query: String
): List<ChatFeedItem> {
    val q = query.trim().lowercase(Locale.getDefault())
    val parentChats = communityChats.filter { it.isCommunityParent }
    val knownParentJids = parentChats.mapTo(HashSet()) { it.jid }
    val subgroupsByParent = communityChats
        .filter { !it.isCommunityParent && it.parentJid.isNotBlank() && it.parentJid in knownParentJids }
        .groupBy { it.parentJid }
    val orphanSubgroups = communityChats.filter {
        !it.isCommunityParent && (it.parentJid.isBlank() || it.parentJid !in knownParentJids)
    }

    val items = ArrayList<ChatFeedItem>(directChats.size + groupChats.size + parentChats.size + orphanSubgroups.size)

    directChats.forEach { chat ->
        if (q.isEmpty() || matchesQuery(chat, q)) {
            items.add(ChatFeedItem.Single(chat))
        }
    }
    groupChats.forEach { chat ->
        if (q.isEmpty() || matchesQuery(chat, q)) {
            items.add(ChatFeedItem.Single(chat))
        }
    }
    orphanSubgroups.forEach { chat ->
        if (q.isEmpty() || matchesQuery(chat, q)) {
            items.add(ChatFeedItem.Single(chat))
        }
    }
    parentChats.forEach { parent ->
        val allChildren = subgroupsByParent[parent.jid].orEmpty()
            .sortedWith(
                compareByDescending<ChatEntity> { it.isAnnouncement }
                    .thenByDescending { it.lastMessageAt }
                    .thenBy { it.displayName.lowercase(Locale.getDefault()) }
            )
        if (q.isEmpty()) {
            items.add(ChatFeedItem.CommunityGroup(parent, allChildren))
        } else {
            val parentMatches = matchesQuery(parent, q)
            val matchingChildren = allChildren.filter { matchesQuery(it, q) }
            if (parentMatches || matchingChildren.isNotEmpty()) {
                items.add(
                    ChatFeedItem.CommunityGroup(
                        parent = parent,
                        subgroups = if (parentMatches) allChildren else matchingChildren
                    )
                )
            }
        }
    }

    return items.sortedWith(
        compareByDescending<ChatFeedItem> { it.sortTimeMs }
            .thenBy {
                when (it) {
                    is ChatFeedItem.Single -> it.chat.displayName.lowercase(Locale.getDefault())
                    is ChatFeedItem.CommunityGroup -> it.parent.displayName.lowercase(Locale.getDefault())
                }
            }
    )
}

private fun matchesQuery(chat: ChatEntity, lowerQuery: String): Boolean {
    return chat.displayName.lowercase(Locale.getDefault()).contains(lowerQuery) ||
        chat.subtitle.lowercase(Locale.getDefault()).contains(lowerQuery) ||
        chat.lastMessage.lowercase(Locale.getDefault()).contains(lowerQuery) ||
        chat.jid.contains(lowerQuery)
}

@Composable
private fun EmptyTabState(
    hasSearch: Boolean,
    onStartNewChat: () -> Unit
) {
    val colors = LocalWhisperColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (hasSearch) "Tidak ada hasil" else "Belum ada chat",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryInk,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (hasSearch) {
                    "Coba kata kunci lain untuk pencarian."
                } else {
                    "Chat pribadi, grup, dan komunitas muncul di sini."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryInk,
                textAlign = TextAlign.Center
            )
            if (!hasSearch) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onStartNewChat,
                    modifier = Modifier.height(48.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Pilih Kontak")
                }
            }
        }
    }
}

@Composable
private fun CommunityBlock(
    parent: ChatEntity,
    subgroups: List<ChatEntity>,
    expanded: Boolean,
    presenceByChat: Map<String, ChatPresenceInfo>,
    contactsByJid: Map<String, ContactEntity>,
    lidToPn: Map<String, String>,
    onToggleExpand: () -> Unit,
    onOpenChat: (String) -> Unit,
    onRequestAvatar: (jid: String, category: String, isCommunityParent: Boolean) -> Unit
) {
    val colors = LocalWhisperColors.current
    val totalUnread = parent.unreadCount + subgroups.sumOf { it.unreadCount }
    val chevronAngle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220, easing = ListSmoothEasing),
        label = "community_chevron_rotation"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggleExpand)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarImage(
                url = parent.avatarUrl,
                label = parent.displayName,
                shape = RoundedCornerShape(12.dp),
                textSize = 18.sp,
                onMissingUrl = {
                    onRequestAvatar(parent.jid, ChatCategory.COMMUNITY, true)
                },
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = parent.displayName,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = colors.primaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!expanded && totalUnread > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        UnreadPill(count = totalUnread)
                    }
                    if (subgroups.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_down),
                            contentDescription = if (expanded) "Sembunyikan grup komunitas" else "Tampilkan grup komunitas",
                            tint = colors.secondaryInk,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(chevronAngle)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                val metaText = when {
                    subgroups.isEmpty() -> parent.subtitle.ifBlank { "Komunitas" }
                    expanded -> "Komunitas · ${subgroups.size} grup"
                    else -> "Komunitas · ${subgroups.size} grup"
                }
                Text(
                    text = metaText,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        AnimatedVisibility(
            visible = expanded && subgroups.isNotEmpty(),
            enter = expandVertically(tween(220, easing = ListSmoothEasing)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180, easing = ListSmoothEasing)) + fadeOut(tween(140))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                subgroups.forEachIndexed { idx, subgroup ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onOpenChat(subgroup.jid) }
                            .padding(start = 38.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .height(36.dp)
                                .background(colors.divider)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        AvatarImage(
                            url = subgroup.avatarUrl,
                            label = subgroup.displayName,
                            shape = RoundedCornerShape(10.dp),
                            textSize = 14.sp,
                            onMissingUrl = {
                                onRequestAvatar(subgroup.jid, ChatCategory.COMMUNITY, false)
                            },
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = subgroup.displayName,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp,
                                    color = colors.primaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = formatTimestamp(subgroup.lastMessageAt),
                                    style = TextStyle(
                                        fontSize = 12.sp,
                                        color = if (subgroup.unreadCount > 0) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            colors.secondaryInk
                                        },
                                        fontFeatureSettings = "tnum"
                                    )
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            val presenceLabel = ContactResolver.formatPresenceLabel(
                                presence = presenceByChat[subgroup.jid],
                                isGroupLike = true,
                                contactsByJid = contactsByJid,
                                lidToPn = lidToPn
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (presenceLabel == null && subgroup.lastFromMe && subgroup.lastMessage.isNotEmpty()) {
                                    StatusTick(status = subgroup.lastStatus)
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                val preview = presenceLabel ?: when {
                                    subgroup.lastMessage.isNotEmpty() -> subgroup.lastMessage
                                    subgroup.isAnnouncement -> "Pengumuman komunitas"
                                    else -> "Belum ada pesan"
                                }
                                Text(
                                    text = preview,
                                    fontSize = 13.sp,
                                    color = if (presenceLabel != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        colors.secondaryInk
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (subgroup.unreadCount > 0) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    UnreadPill(count = subgroup.unreadCount)
                                }
                            }
                        }
                    }
                    if (idx < subgroups.lastIndex) {
                        HorizontalDivider(
                            color = colors.divider.copy(alpha = 0.65f),
                            modifier = Modifier.padding(start = 106.dp, end = 16.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun ChatRow(
    chat: ChatEntity,
    presence: ChatPresenceInfo?,
    contactsByJid: Map<String, ContactEntity> = emptyMap(),
    lidToPn: Map<String, String> = emptyMap(),
    onRequestAvatar: () -> Unit,
    onClick: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val isChannel = chat.category == ChatCategory.CHANNEL
    val isCommunitySub = chat.category == ChatCategory.COMMUNITY

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarImage(
            url = chat.avatarUrl,
            label = chat.displayName,
            shape = if (isCommunitySub) RoundedCornerShape(12.dp) else CircleShape,
            textSize = 18.sp,
            onMissingUrl = if (!isChannel) onRequestAvatar else null,
            modifier = Modifier.size(48.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = chat.displayName,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                    color = colors.primaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatTimestamp(chat.lastMessageAt),
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = if (chat.unreadCount > 0) MaterialTheme.colorScheme.primary else colors.secondaryInk,
                        fontFeatureSettings = "tnum"
                    )
                )
            }

            if (isCommunitySub && chat.subtitle.isNotBlank()) {
                Text(
                    text = chat.subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (chat.category == ChatCategory.GROUP) {
                Text(
                    text = chat.subtitle.ifBlank { "Grup" },
                    fontSize = 12.sp,
                    color = colors.secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val presenceLabel = ContactResolver.formatPresenceLabel(
                    presence = presence,
                    isGroupLike = chat.category == ChatCategory.GROUP || chat.category == ChatCategory.COMMUNITY,
                    contactsByJid = contactsByJid,
                    lidToPn = lidToPn
                )
                if (presenceLabel == null && chat.lastFromMe && chat.lastMessage.isNotEmpty() && !isChannel) {
                    StatusTick(status = chat.lastStatus)
                    Spacer(modifier = Modifier.width(4.dp))
                }
                val preview = presenceLabel ?: when {
                    chat.lastMessage.isNotEmpty() -> chat.lastMessage
                    isChannel && chat.subtitle.isNotBlank() -> chat.subtitle
                    chat.isCommunityParent -> "Komunitas"
                    else -> "Belum ada pesan"
                }
                Text(
                    text = preview,
                    fontSize = 14.sp,
                    color = if (presenceLabel != null) MaterialTheme.colorScheme.primary else colors.secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (chat.unreadCount > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    UnreadPill(count = chat.unreadCount)
                }
            }
        }
    }
}

@Composable
private fun UnreadPill(count: Int) {
    val colors = LocalWhisperColors.current
    Box(
        modifier = Modifier
            .background(colors.accentGreen, CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0B141A),
                fontFeatureSettings = "tnum"
            )
        )
    }
}

@Composable
private fun StatusTick(status: String) {
    val colors = LocalWhisperColors.current
    val iconRes = when (status) {
        "pending" -> R.drawable.ic_clock
        "read", "delivered" -> R.drawable.ic_done_all
        "failed" -> R.drawable.ic_error
        else -> R.drawable.ic_done
    }
    val tint = when (status) {
        "read" -> colors.readTick
        "failed" -> MaterialTheme.colorScheme.error
        else -> colors.secondaryInk
    }
    Icon(
        painter = painterResource(iconRes),
        contentDescription = status,
        tint = tint,
        modifier = Modifier.size(16.dp)
    )
}

@Composable
private fun ContactsPickerSheet(
    contacts: List<ContactEntity>,
    hasContactsPermission: Boolean,
    onRequestContactsPermission: () -> Unit,
    onSelectContact: (ContactEntity) -> Unit,
    onRequestAvatar: (ContactEntity) -> Unit,
    onSubmitManual: (phone: String, name: String) -> String?
) {
    val colors = LocalWhisperColors.current
    var query by remember { mutableStateOf("") }
    var showManual by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val filteredContacts = remember(contacts, query) {
        val q = query.trim().lowercase(Locale.getDefault())
        if (q.isEmpty()) contacts
        else contacts.filter {
            it.bestName.lowercase(Locale.getDefault()).contains(q) ||
                it.phone.contains(q) ||
                it.jid.contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 580.dp)
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Pilih Kontak (${contacts.size})",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryInk
            )
            TextButton(onClick = { showManual = !showManual }) {
                Text(if (showManual) "Daftar Kontak" else "Nomor Manual")
            }
        }

        if (!hasContactsPermission && !showManual) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.canvas, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_contacts),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Izinkan akses kontak agar semua kontak tersimpan tampil otomatis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = onRequestContactsPermission,
                        modifier = Modifier.height(40.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Izinkan Akses Kontak", fontSize = 13.sp)
                    }
                }
            }
        }

        if (showManual) {
            OutlinedTextField(
                value = phone,
                onValueChange = {
                    phone = it
                    errorText = null
                },
                label = { Text("Nomor WhatsApp") },
                placeholder = { Text("628123456789") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama tampilan (opsional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (errorText != null) {
                Text(
                    text = errorText!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Button(
                onClick = { errorText = onSubmitManual(phone, name) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Buka Chat")
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Cari nama atau nomor") },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = null,
                        tint = colors.secondaryInk,
                        modifier = Modifier.size(20.dp)
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (filteredContacts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (query.isBlank()) {
                            "Belum ada kontak terdeteksi. Izinkan akses kontak atau sinkronkan sesi."
                        } else {
                            "Kontak tidak ditemukan."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    items(filteredContacts, key = { it.jid }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { onSelectContact(contact) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarImage(
                                url = contact.avatarUrl,
                                label = contact.bestName,
                                textSize = 16.sp,
                                onMissingUrl = { onRequestAvatar(contact) },
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contact.bestName,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.primaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val phoneLabel = contact.phone.takeIf { it.isNotBlank() }?.let { "+$it" }
                                    ?: contact.jid.substringBefore("@")
                                Text(
                                    text = phoneLabel,
                                    fontSize = 12.sp,
                                    color = colors.secondaryInk,
                                    maxLines = 1
                                )
                            }
                        }
                        HorizontalDivider(
                            color = colors.divider,
                            modifier = Modifier.padding(start = 56.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSheetContent(
    engine: EngineUiState,
    themeMode: ThemeMode,
    syncingMetadata: Boolean,
    stickerCount: Int,
    onOpenStickers: () -> Unit,
    onSyncMetadata: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onReconnect: () -> Unit,
    onLogout: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val context = LocalContext.current
    val isBatteryUnrestricted = remember {
        val pm = context.getSystemService(PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Pengaturan Whisper",
            style = MaterialTheme.typography.titleMedium,
            color = colors.primaryInk
        )

        if (!engine.selfPn.isNullOrBlank()) {
            Text(
                text = "Akun tertaut: ${engine.selfName.ifBlank { engine.selfPn }}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryInk
            )
        }

        HorizontalDivider(color = colors.divider)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.elevatedSurface)
                .clickable(role = Role.Button, onClick = onOpenStickers)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_sticker),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Stiker & Pembuat Stiker",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryInk
                )
                Text(
                    text = "$stickerCount favorit · buat stiker baru dengan info paket & pembuat",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryInk
                )
            }
        }

        HorizontalDivider(color = colors.divider)

        Text(
            text = "Notifikasi & Latar Belakang",
            style = MaterialTheme.typography.titleSmall,
            color = colors.primaryInk
        )
        Text(
            text = if (isBatteryUnrestricted) {
                "Koneksi latar belakang aktif tanpa notifikasi permanen dan bebas pembatasan baterai."
            } else {
                "Whisper tidak lagi memakai notifikasi permanen. Izinkan akses tanpa pembatasan baterai agar koneksi tetap terjaga di latar belakang untuk notifikasi pesan masuk."
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryInk
        )
        if (!isBatteryUnrestricted) {
            OutlinedButton(
                onClick = {
                    runCatching {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    }.onFailure {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Izinkan Aktivitas Latar Belakang")
            }
        }

        HorizontalDivider(color = colors.divider)

        Text(
            text = "Tema Tampilan",
            style = MaterialTheme.typography.titleSmall,
            color = colors.primaryInk
        )

        ThemeMode.entries.forEach { mode ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.RadioButton) { onThemeChange(mode) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = themeMode == mode,
                    onClick = { onThemeChange(mode) }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primaryInk
                )
            }
        }

        HorizontalDivider(color = colors.divider)

        Button(
            onClick = onSyncMetadata,
            enabled = !syncingMetadata && engine.phase == ConnectionPhase.CONNECTED,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (syncingMetadata) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text("Sinkronkan Grup, Saluran & Kontak")
        }

        OutlinedButton(
            onClick = onReconnect,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text("Hubungkan Ulang Core")
        }

        Button(
            onClick = onLogout,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text("Keluar Perangkat")
        }
    }
}

private fun formatTimestamp(ms: Long): String {
    if (ms <= 0L) return ""
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return fmt.format(Date(ms))
}
