package app.whisper.messenger.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.whisper.messenger.R
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.ContactResolver
import app.whisper.messenger.data.MessageEntity
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.ui.components.AvatarImage
import app.whisper.messenger.ui.components.LocalMediaImage
import app.whisper.messenger.ui.components.openLocalMediaExternally
import app.whisper.messenger.ui.theme.LocalWhisperColors
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SmoothCurve = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    chatTitle: String,
    chatJid: String,
    category: String,
    isCommunityParent: Boolean,
    avatarUrl: String,
    metaSubtitle: String,
    presence: String?,
    connectionPhase: ConnectionPhase,
    messages: List<MessageEntity>,
    initialScrollMessageId: String,
    initialScrollOffsetPx: Int,
    initialUnreadCount: Int,
    contactsByJid: Map<String, ContactEntity>,
    lidToPn: Map<String, String>,
    downloadingMediaIds: Set<String>,
    mediaErrors: Map<String, String>,
    onBack: () -> Unit,
    onRequestAvatar: (jid: String, category: String, isCommunityParent: Boolean) -> Unit,
    onRequestResolveLid: (String) -> Unit,
    onSaveScrollPosition: (messageId: String, offsetPx: Int) -> Unit,
    onSend: (String) -> Unit,
    onSendMedia: (uri: android.net.Uri, kind: String, caption: String) -> Unit,
    onDownloadMedia: (MessageEntity) -> Unit,
    onRetryMessage: (MessageEntity) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalWhisperColors.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    var showAttachSheet by remember { mutableStateOf(false) }
    var pendingAttachKind by remember { mutableStateOf("image") }

    var restoredForJid by remember(chatJid) { mutableStateOf(false) }
    var lastObservedSize by remember(chatJid) { mutableIntStateOf(0) }
    var newMessagesWhileUp by remember(chatJid) { mutableIntStateOf(0) }
    val firstUnreadDividerIndex = remember(chatJid, initialScrollMessageId, initialUnreadCount) {
        if (initialScrollMessageId.isBlank() && initialUnreadCount > 0) {
            initialUnreadCount
        } else {
            0
        }
    }

    val latestMessages by rememberUpdatedState(messages)
    val latestSaveScroll by rememberUpdatedState(onSaveScrollPosition)

    val isChannel = category == ChatCategory.CHANNEL || chatJid.endsWith("@newsletter")
    val isGroupLike = category == ChatCategory.GROUP ||
        category == ChatCategory.COMMUNITY ||
        chatJid.endsWith("@g.us")

    val isAtBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisible.index >= total - 1
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf {
            restoredForJid && messages.isNotEmpty() && !isAtBottom
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val caption = draft.trim().takeIf { pendingAttachKind != "sticker" && pendingAttachKind != "audio" }.orEmpty()
            onSendMedia(uri, pendingAttachKind, caption)
            if (caption.isNotEmpty()) {
                draft = ""
            }
        }
    }

    LaunchedEffect(chatJid, lidToPn[chatJid]) {
        if (chatJid.endsWith("@lid") && lidToPn[chatJid] == null) {
            onRequestResolveLid(chatJid)
        }
    }

    // Restore exact saved scroll position once messages load; never blindly jump to the bottom.
    LaunchedEffect(chatJid, messages.size) {
        if (messages.isEmpty()) return@LaunchedEffect

        if (!restoredForJid) {
            val savedIdx = if (initialScrollMessageId.isNotBlank()) {
                messages.indexOfFirst { it.id == initialScrollMessageId }
            } else {
                -1
            }
            when {
                savedIdx >= 0 -> {
                    listState.scrollToItem(savedIdx, initialScrollOffsetPx.coerceAtLeast(0))
                }
                initialUnreadCount > 0 -> {
                    val unreadIdx = (messages.size - initialUnreadCount).coerceIn(0, messages.lastIndex)
                    listState.scrollToItem(unreadIdx, 0)
                }
                else -> {
                    listState.scrollToItem(messages.lastIndex)
                }
            }
            lastObservedSize = messages.size
            restoredForJid = true
            return@LaunchedEffect
        }

        if (messages.size > lastObservedSize) {
            val addedCount = messages.size - lastObservedSize
            val newest = messages.last()
            lastObservedSize = messages.size
            if (newest.isFromMe || isAtBottom) {
                newMessagesWhileUp = 0
                if (messages.lastIndex - (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > 25) {
                    listState.scrollToItem((messages.lastIndex - 15).coerceAtLeast(0))
                }
                listState.animateScrollToItem(messages.lastIndex)
            } else {
                newMessagesWhileUp += addedCount
            }
        } else {
            lastObservedSize = messages.size
        }
    }

    LaunchedEffect(isAtBottom) {
        if (isAtBottom && newMessagesWhileUp > 0) {
            newMessagesWhileUp = 0
        }
    }

    // Save current scroll anchor smoothly whenever scrolling settles.
    LaunchedEffect(chatJid, restoredForJid) {
        if (!restoredForJid) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (!scrolling && latestMessages.isNotEmpty()) {
                    val total = listState.layoutInfo.totalItemsCount
                    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: (total - 1)
                    if (lastVisible >= total - 1) {
                        latestSaveScroll("", 0)
                    } else {
                        val idx = listState.firstVisibleItemIndex.coerceIn(0, latestMessages.lastIndex)
                        val offset = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
                        latestSaveScroll(latestMessages[idx].id, offset)
                    }
                }
            }
    }

    DisposableEffect(chatJid) {
        onDispose {
            if (restoredForJid && latestMessages.isNotEmpty()) {
                val total = listState.layoutInfo.totalItemsCount
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: (total - 1)
                if (lastVisible >= total - 1) {
                    latestSaveScroll("", 0)
                } else {
                    val idx = listState.firstVisibleItemIndex.coerceIn(0, latestMessages.lastIndex)
                    val offset = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
                    latestSaveScroll(latestMessages[idx].id, offset)
                }
            }
        }
    }

    Scaffold(
        containerColor = colors.canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.primaryInk
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = "Kembali ke daftar chat",
                            tint = colors.primaryInk
                        )
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarImage(
                            url = avatarUrl,
                            label = chatTitle,
                            shape = if (isCommunityParent) RoundedCornerShape(10.dp) else CircleShape,
                            textSize = 16.sp,
                            onMissingUrl = if (!isChannel) {
                                { onRequestAvatar(chatJid, category, isCommunityParent) }
                            } else {
                                null
                            },
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = chatTitle,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = when (presence) {
                                "typing" -> "sedang mengetik..."
                                "recording" -> "merekam pesan suara..."
                                else -> when (connectionPhase) {
                                    ConnectionPhase.CONNECTED -> when {
                                        metaSubtitle.isNotBlank() -> metaSubtitle
                                        isChannel -> "Saluran WhatsApp"
                                        isCommunityParent -> "Komunitas"
                                        category == ChatCategory.COMMUNITY -> "Grup komunitas"
                                        isGroupLike -> "Grup WhatsApp"
                                        else -> "WhatsApp"
                                    }
                                    ConnectionPhase.CONNECTING -> "Menghubungkan..."
                                    else -> "Offline"
                                }
                            }
                            Text(
                                text = subtitle,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (presence != null) MaterialTheme.colorScheme.primary else colors.secondaryInk
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (isChannel) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Saluran WhatsApp bersifat hanya-baca di Whisper.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    IconButton(
                        onClick = { showAttachSheet = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_attach),
                            contentDescription = "Lampirkan media",
                            tint = colors.secondaryInk
                        )
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Tulis pesan") },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = colors.divider,
                            focusedContainerColor = colors.canvas,
                            unfocusedContainerColor = colors.canvas
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (draft.isNotBlank()) MaterialTheme.colorScheme.primary
                                else colors.divider
                            )
                            .clickable(
                                enabled = draft.isNotBlank(),
                                role = Role.Button
                            ) {
                                onSend(draft)
                                draft = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_send),
                            contentDescription = "Kirim pesan",
                            tint = if (draft.isNotBlank()) MaterialTheme.colorScheme.onPrimary else colors.secondaryInk
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isChannel) {
                            "Belum ada pembaruan di saluran ini."
                        } else {
                            "Belum ada pesan di percakapan ini."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryInk
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        items = messages,
                        key = { _, it -> it.id },
                        contentType = { _, it -> "${it.isFromMe}_${it.kind}" }
                    ) { idx, msg ->
                        val prev = messages.getOrNull(idx - 1)
                        val isFirstInSenderRun = prev == null ||
                            prev.isFromMe != msg.isFromMe ||
                            prev.senderJid != msg.senderJid

                        val showUnreadHeader = firstUnreadDividerIndex > 0 &&
                            idx == (messages.size - firstUnreadDividerIndex).coerceAtLeast(0)

                        val resolvedSenderName = remember(msg.senderJid, msg.senderName, contactsByJid, lidToPn, isGroupLike) {
                            if (!msg.isFromMe && isGroupLike) {
                                ContactResolver.resolveDisplayName(
                                    rawJid = msg.senderJid,
                                    fallbackPushName = msg.senderName
                                        .takeUnless { ContactResolver.isFallbackLabel(it, msg.senderJid) }
                                        .orEmpty(),
                                    contactsByJid = contactsByJid,
                                    lidToPn = lidToPn
                                )
                            } else {
                                msg.senderName
                            }
                        }
                        val senderAvatarUrl = remember(msg.senderJid, contactsByJid, lidToPn, isGroupLike) {
                            if (!msg.isFromMe && isGroupLike) {
                                ContactResolver.resolveAvatarUrl(
                                    rawJid = msg.senderJid,
                                    chatAvatarUrl = "",
                                    contactsByJid = contactsByJid,
                                    lidToPn = lidToPn
                                )
                            } else {
                                ""
                            }
                        }

                        LaunchedEffect(msg.senderJid, lidToPn[msg.senderJid]) {
                            if (!msg.isFromMe && msg.senderJid.endsWith("@lid") && lidToPn[msg.senderJid] == null) {
                                onRequestResolveLid(msg.senderJid)
                            }
                        }

                        val senderAvatarTarget = ContactResolver.resolvePnJid(msg.senderJid, lidToPn)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(
                                    fadeInSpec = tween(160, easing = SmoothCurve),
                                    fadeOutSpec = tween(120),
                                    placementSpec = spring(
                                        dampingRatio = 0.9f,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                        ) {
                            if (showUnreadHeader) {
                                UnreadDivider()
                            }
                            MessageBubble(
                                message = msg,
                                showGroupAvatar = isGroupLike && !msg.isFromMe,
                                isFirstInRun = isFirstInSenderRun,
                                senderName = resolvedSenderName,
                                senderAvatarUrl = senderAvatarUrl,
                                onRequestSenderAvatar = {
                                    if (senderAvatarTarget.isNotBlank() && !senderAvatarTarget.endsWith("@g.us")) {
                                        onRequestAvatar(senderAvatarTarget, ChatCategory.DIRECT, false)
                                    }
                                },
                                isDownloading = msg.id in downloadingMediaIds,
                                mediaError = mediaErrors[msg.id],
                                onDownload = { onDownloadMedia(msg) },
                                onOpenLocal = { path, mime ->
                                    openLocalMediaExternally(context, path, mime)
                                },
                                onRetry = { onRetryMessage(msg) }
                            )
                        }
                    }
                }
            }

            // Smooth Telegram-style scroll-to-bottom button with unread count badge.
            AnimatedVisibility(
                visible = showScrollToBottom,
                enter = fadeIn(tween(180, easing = SmoothCurve)) +
                    scaleIn(tween(180, easing = SmoothCurve), initialScale = 0.78f) +
                    slideInVertically(tween(180, easing = SmoothCurve)) { it / 2 },
                exit = fadeOut(tween(140, easing = SmoothCurve)) +
                    scaleOut(tween(140, easing = SmoothCurve), targetScale = 0.78f) +
                    slideOutVertically(tween(140, easing = SmoothCurve)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 14.dp)
            ) {
                Box(contentAlignment = Alignment.TopCenter) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surface,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(42.dp)
                            .border(1.dp, colors.divider, CircleShape)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                scope.launch {
                                    newMessagesWhileUp = 0
                                    if (messages.isNotEmpty()) {
                                        val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                        if (messages.lastIndex - lastVis > 30) {
                                            listState.scrollToItem((messages.lastIndex - 18).coerceAtLeast(0))
                                        }
                                        listState.animateScrollToItem(messages.lastIndex)
                                    }
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_down),
                                contentDescription = "Gulir ke pesan terbaru",
                                tint = colors.primaryInk,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    if (newMessagesWhileUp > 0) {
                        Box(
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (newMessagesWhileUp > 99) "99+" else newMessagesWhileUp.toString(),
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            containerColor = colors.surface
        ) {
            AttachSheetContent(
                onPick = { kind, mime ->
                    showAttachSheet = false
                    pendingAttachKind = kind
                    mediaPicker.launch(mime)
                }
            )
        }
    }
}

@Composable
private fun UnreadDivider() {
    val colors = LocalWhisperColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), modifier = Modifier.weight(1f))
        Text(
            text = "Pesan belum dibaca",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = colors.primaryInk,
            modifier = Modifier
                .background(colors.surface, RoundedCornerShape(10.dp))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MessageBubble(
    message: MessageEntity,
    showGroupAvatar: Boolean,
    isFirstInRun: Boolean,
    senderName: String,
    senderAvatarUrl: String,
    onRequestSenderAvatar: () -> Unit,
    isDownloading: Boolean,
    mediaError: String?,
    onDownload: () -> Unit,
    onOpenLocal: (path: String, mime: String) -> Unit,
    onRetry: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val isSticker = message.kind == "sticker"
    val bubbleColor = if (message.isFromMe) colors.outgoingBubble else colors.incomingBubble
    val shape = if (message.isFromMe) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    }

    val metaObj = remember(message.mediaMetaJson) {
        if (message.mediaMetaJson.isBlank()) null
        else runCatching { JSONObject(message.mediaMetaJson) }.getOrNull()
    }
    val mimeType = metaObj?.optString("mimetype").orEmpty()
    val durationSecs = metaObj?.optInt("duration_secs", 0) ?: 0
    val localExists = remember(message.id, message.mediaLocalPath) {
        message.mediaLocalPath.isNotBlank() && File(message.mediaLocalPath).exists()
    }
    val canDownload = message.mediaMetaJson.isNotBlank() && !localExists

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirstInRun) 4.dp else 0.dp),
        horizontalArrangement = if (message.isFromMe) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (showGroupAvatar) {
            if (isFirstInRun) {
                AvatarImage(
                    url = senderAvatarUrl,
                    label = senderName.ifBlank { "?" },
                    textSize = 11.sp,
                    onMissingUrl = onRequestSenderAvatar,
                    modifier = Modifier.size(28.dp)
                )
            } else {
                Spacer(modifier = Modifier.width(28.dp))
            }
            Spacer(modifier = Modifier.width(6.dp))
        }

        Column(
            modifier = Modifier
                .widthIn(max = 290.dp)
                .animateContentSize(animationSpec = tween(180, easing = SmoothCurve))
                .then(
                    if (isSticker) {
                        Modifier
                    } else {
                        Modifier
                            .clip(shape)
                            .background(bubbleColor)
                            .then(
                                if (message.status == "failed") {
                                    Modifier.clickable(role = Role.Button, onClick = onRetry)
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    }
                )
        ) {
            if (showGroupAvatar && isFirstInRun && senderName.isNotBlank()) {
                Text(
                    text = senderName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isSticker) Modifier.padding(bottom = 2.dp) else Modifier
                )
                if (!isSticker) {
                    Spacer(modifier = Modifier.height(2.dp))
                }
            }

            when (message.kind) {
                "sticker" -> {
                    if (localExists) {
                        LocalMediaImage(
                            filePath = message.mediaLocalPath,
                            contentDescription = "Stiker",
                            contentScale = ContentScale.Fit,
                            allowAnimation = true,
                            modifier = Modifier
                                .size(144.dp)
                                .clickable(role = Role.Image) {
                                    onOpenLocal(message.mediaLocalPath, mimeType.ifBlank { "image/webp" })
                                }
                        )
                    } else {
                        MediaPlaceholderCard(
                            iconRes = R.drawable.ic_sticker,
                            title = "Stiker",
                            subtitle = if (isDownloading) "Mengunduh..." else "Ketuk untuk muat stiker",
                            isDownloading = isDownloading,
                            canDownload = canDownload,
                            onAction = onDownload
                        )
                    }
                }
                "image" -> {
                    if (localExists) {
                        LocalMediaImage(
                            filePath = message.mediaLocalPath,
                            contentDescription = message.body.ifBlank { "Foto" },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 260.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Image) {
                                    onOpenLocal(message.mediaLocalPath, mimeType.ifBlank { "image/jpeg" })
                                }
                        )
                    } else {
                        MediaPlaceholderCard(
                            iconRes = R.drawable.ic_image,
                            title = "Foto",
                            subtitle = if (isDownloading) "Mengunduh foto..." else "Ketuk untuk mengunduh",
                            isDownloading = isDownloading,
                            canDownload = canDownload,
                            onAction = onDownload
                        )
                    }
                    if (message.body.isNotBlank() && message.body != "Foto") {
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = message.body,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            color = colors.primaryInk
                        )
                    }
                }
                "video" -> {
                    val durText = formatDuration(durationSecs)
                    MediaPlaceholderCard(
                        iconRes = if (localExists) R.drawable.ic_play else R.drawable.ic_video,
                        title = if (durText.isNotEmpty()) "Video ($durText)" else "Video",
                        subtitle = when {
                            localExists -> "Ketuk untuk memutar"
                            isDownloading -> "Mengunduh video..."
                            else -> "Ketuk untuk mengunduh"
                        },
                        isDownloading = isDownloading,
                        canDownload = canDownload,
                        onAction = {
                            if (localExists) onOpenLocal(message.mediaLocalPath, mimeType.ifBlank { "video/mp4" })
                            else onDownload()
                        }
                    )
                    if (message.body.isNotBlank() && message.body != "Video") {
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = message.body,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            color = colors.primaryInk
                        )
                    }
                }
                "audio" -> {
                    val durText = formatDuration(durationSecs)
                    MediaPlaceholderCard(
                        iconRes = if (localExists) R.drawable.ic_play else R.drawable.ic_audio,
                        title = if (durText.isNotEmpty()) "Audio ($durText)" else message.body.ifBlank { "Audio" },
                        subtitle = when {
                            localExists -> "Ketuk untuk memutar"
                            isDownloading -> "Mengunduh audio..."
                            else -> "Ketuk untuk mengunduh"
                        },
                        isDownloading = isDownloading,
                        canDownload = canDownload,
                        onAction = {
                            if (localExists) onOpenLocal(message.mediaLocalPath, mimeType.ifBlank { "audio/*" })
                            else onDownload()
                        }
                    )
                }
                "document" -> {
                    MediaPlaceholderCard(
                        iconRes = R.drawable.ic_doc,
                        title = message.body.ifBlank { "Dokumen" },
                        subtitle = when {
                            localExists -> "Ketuk untuk membuka file"
                            isDownloading -> "Mengunduh dokumen..."
                            else -> "Ketuk untuk mengunduh"
                        },
                        isDownloading = isDownloading,
                        canDownload = canDownload,
                        onAction = {
                            if (localExists) onOpenLocal(message.mediaLocalPath, mimeType.ifBlank { "*/*" })
                            else onDownload()
                        }
                    )
                }
                else -> {
                    Text(
                        text = message.body.ifEmpty { "[${message.kind}]" },
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        color = colors.primaryInk
                    )
                }
            }

            if (!mediaError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = mediaError,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(3.dp))

            Row(
                modifier = Modifier.align(Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (message.status == "failed") {
                    Text(
                        text = "Gagal, ketuk untuk ulang",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = formatBubbleTime(message.timestampMs),
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = colors.secondaryInk,
                        fontFeatureSettings = "tnum"
                    )
                )
                if (message.isFromMe) {
                    val iconRes = when (message.status) {
                        "pending" -> R.drawable.ic_clock
                        "read", "delivered" -> R.drawable.ic_done_all
                        "failed" -> R.drawable.ic_error
                        else -> R.drawable.ic_done
                    }
                    val tint = when (message.status) {
                        "read" -> colors.readTick
                        "failed" -> MaterialTheme.colorScheme.error
                        else -> colors.secondaryInk
                    }
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = message.status,
                        tint = tint,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaPlaceholderCard(
    iconRes: Int,
    title: String,
    subtitle: String,
    isDownloading: Boolean,
    canDownload: Boolean,
    onAction: () -> Unit
) {
    val colors = LocalWhisperColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.canvas.copy(alpha = 0.72f))
            .clickable(enabled = !isDownloading, role = Role.Button, onClick = onAction)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            if (isDownloading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Icon(
                    painter = painterResource(if (canDownload) R.drawable.ic_download else iconRes),
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.primaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = colors.secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AttachSheetContent(
    onPick: (kind: String, mime: String) -> Unit
) {
    val colors = LocalWhisperColors.current
    val options = listOf(
        Triple("image", "image/*", Pair("Foto", R.drawable.ic_image)),
        Triple("video", "video/*", Pair("Video", R.drawable.ic_video)),
        Triple("sticker", "image/*", Pair("Stiker (dari gambar)", R.drawable.ic_sticker)),
        Triple("audio", "audio/*", Pair("Audio", R.drawable.ic_audio)),
        Triple("document", "*/*", Pair("Dokumen", R.drawable.ic_doc))
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Kirim Media",
            style = MaterialTheme.typography.titleMedium,
            color = colors.primaryInk,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        options.forEachIndexed { idx, (kind, mime, meta) ->
            val (label, iconRes) = meta
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { onPick(kind, mime) }
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = label,
                    fontSize = 15.sp,
                    color = colors.primaryInk
                )
            }
            if (idx < options.lastIndex) {
                HorizontalDivider(color = colors.divider.copy(alpha = 0.6f))
            }
        }
    }
}

private fun formatDuration(secs: Int): String {
    if (secs <= 0) return ""
    val m = secs / 60
    val s = secs % 60
    return String.format(Locale.getDefault(), "%d:%02d", m, s)
}

private fun formatBubbleTime(ms: Long): String {
    if (ms <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
}
