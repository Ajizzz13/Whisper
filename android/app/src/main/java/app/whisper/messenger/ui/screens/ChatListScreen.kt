package app.whisper.messenger.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.whisper.messenger.R
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.ThemeMode
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.service.EngineUiState
import app.whisper.messenger.ui.components.AvatarImage
import app.whisper.messenger.ui.theme.LocalWhisperColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HomeTab(
    val label: String,
    val iconRes: Int,
    val isChannelTab: Boolean
)

private val HOME_TABS = listOf(
    HomeTab("Chat", R.drawable.ic_tab_chat, isChannelTab = false),
    HomeTab("Saluran", R.drawable.ic_tab_channel, isChannelTab = true)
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
    hasContactsPermission: Boolean,
    syncingMetadata: Boolean,
    themeMode: ThemeMode,
    onOpenChat: (String) -> Unit,
    onOpenContact: (ContactEntity) -> Unit,
    onStartNewChat: (phone: String, name: String) -> String?,
    onRequestContactsPermission: () -> Unit,
    onSyncMetadata: () -> Unit,
    onRequestAvatar: (jid: String, category: String, isCommunityParent: Boolean) -> Unit,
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
    val collapsedCommunities = remember { mutableStateMapOf<String, Boolean>() }

    val activeTab = HOME_TABS[selectedTab.coerceIn(0, HOME_TABS.lastIndex)]
    val isChannelTab = activeTab.isChannelTab

    val chatUnreadTotal = remember(directChats, groupChats, communityChats) {
        directChats.count { it.unreadCount > 0 } +
            groupChats.count { it.unreadCount > 0 } +
            communityChats.count { it.unreadCount > 0 }
    }
    val channelUnreadTotal = remember(channelChats) {
        channelChats.count { it.unreadCount > 0 }
    }

    val unifiedFeed = remember(directChats, groupChats, communityChats, searchQuery) {
        buildUnifiedChatFeed(
            directChats = directChats,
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
                    containerColor = colors.surface,
                    titleContentColor = colors.primaryInk
                ),
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(if (isChannelTab) "Cari saluran" else "Cari chat, grup, komunitas")
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text(
                                text = if (isChannelTab) "Saluran" else "Whisper",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 20.sp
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
                                color = colors.secondaryInk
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
                            tint = colors.primaryInk
                        )
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = "Buka pengaturan",
                            tint = colors.primaryInk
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
                    val unread = if (tab.isChannelTab) channelUnreadTotal else chatUnreadTotal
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
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ) {
                                            Text(
                                                text = if (unread > 99) "99+" else unread.toString(),
                                                fontSize = 10.sp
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
                                maxLines = 1
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            unselectedIconColor = colors.secondaryInk,
                            unselectedTextColor = colors.secondaryInk
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            if (!isChannelTab) {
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
            if (engine.phase == ConnectionPhase.DISCONNECTED || engine.phase == ConnectionPhase.ERROR) {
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

            if (isChannelTab) {
                if (filteredChannels.isEmpty()) {
                    EmptyTabState(
                        isChannelTab = true,
                        hasSearch = searchQuery.isNotBlank(),
                        syncingMetadata = syncingMetadata,
                        onStartNewChat = { showContactsSheet = true },
                        onSyncMetadata = onSyncMetadata
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(filteredChannels, key = { it.jid }) { channel ->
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
            } else {
                if (unifiedFeed.isEmpty()) {
                    EmptyTabState(
                        isChannelTab = false,
                        hasSearch = searchQuery.isNotBlank(),
                        syncingMetadata = syncingMetadata,
                        onStartNewChat = { showContactsSheet = true },
                        onSyncMetadata = onSyncMetadata
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(unifiedFeed, key = { it.key }) { item ->
                            when (item) {
                                is ChatFeedItem.Single -> {
                                    ChatRow(
                                        chat = item.chat,
                                        presence = engine.presenceByChat[item.chat.jid],
                                        onRequestAvatar = {
                                            onRequestAvatar(
                                                item.chat.jid,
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
                }
            }
        }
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
    isChannelTab: Boolean,
    hasSearch: Boolean,
    syncingMetadata: Boolean,
    onStartNewChat: () -> Unit,
    onSyncMetadata: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val title = when {
        hasSearch -> "Tidak ada hasil"
        isChannelTab -> "Belum ada saluran"
        else -> "Belum ada chat"
    }
    val description = when {
        hasSearch -> "Coba kata kunci lain untuk pencarian."
        isChannelTab -> "Saluran yang Anda ikuti muncul terpisah di sini dan tidak masuk ke daftar chat."
        else -> "Chat pribadi, grup, dan komunitas muncul di sini."
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryInk,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryInk,
                textAlign = TextAlign.Center
            )
            if (!hasSearch) {
                Spacer(modifier = Modifier.height(16.dp))
                if (!isChannelTab) {
                    Button(
                        onClick = onStartNewChat,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Pilih Kontak")
                    }
                } else {
                    OutlinedButton(
                        onClick = onSyncMetadata,
                        enabled = !syncingMetadata,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (syncingMetadata) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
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
                        Text("Sinkronkan Saluran")
                    }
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
    presenceByChat: Map<String, String>,
    onToggleExpand: () -> Unit,
    onOpenChat: (String) -> Unit,
    onRequestAvatar: (jid: String, category: String, isCommunityParent: Boolean) -> Unit
) {
    val colors = LocalWhisperColors.current
    val totalUnread = parent.unreadCount + subgroups.sumOf { it.unreadCount }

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
                }
                Spacer(modifier = Modifier.height(2.dp))
                val metaText = when {
                    subgroups.isEmpty() -> parent.subtitle.ifBlank { "Komunitas" }
                    expanded -> "Komunitas · ${subgroups.size} grup (ketuk untuk sembunyikan)"
                    else -> "Komunitas · ${subgroups.size} grup (ketuk untuk lihat)"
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

        if (expanded && subgroups.isNotEmpty()) {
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
                        val presence = presenceByChat[subgroup.jid]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (presence == null && subgroup.lastFromMe && subgroup.lastMessage.isNotEmpty()) {
                                StatusTick(status = subgroup.lastStatus)
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            val preview = when (presence) {
                                "typing" -> "sedang mengetik..."
                                "recording" -> "merekam pesan suara..."
                                else -> when {
                                    subgroup.lastMessage.isNotEmpty() -> subgroup.lastMessage
                                    subgroup.isAnnouncement -> "Pengumuman komunitas"
                                    else -> "Belum ada pesan"
                                }
                            }
                            Text(
                                text = preview,
                                fontSize = 13.sp,
                                color = if (presence != null) {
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

@Composable
private fun ChatRow(
    chat: ChatEntity,
    presence: String?,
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
                if (presence == null && chat.lastFromMe && chat.lastMessage.isNotEmpty() && !isChannel) {
                    StatusTick(status = chat.lastStatus)
                    Spacer(modifier = Modifier.width(4.dp))
                }
                val preview = when (presence) {
                    "typing" -> "sedang mengetik..."
                    "recording" -> "merekam pesan suara..."
                    else -> when {
                        chat.lastMessage.isNotEmpty() -> chat.lastMessage
                        isChannel && chat.subtitle.isNotBlank() -> chat.subtitle
                        chat.isCommunityParent -> "Komunitas"
                        else -> "Belum ada pesan"
                    }
                }
                Text(
                    text = preview,
                    fontSize = 14.sp,
                    color = if (presence != null) MaterialTheme.colorScheme.primary else colors.secondaryInk,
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
    Box(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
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
    onSyncMetadata: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onReconnect: () -> Unit,
    onLogout: () -> Unit
) {
    val colors = LocalWhisperColors.current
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
