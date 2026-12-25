package app.whisper.messenger.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.whisper.messenger.R
import app.whisper.messenger.bridge.bareJid
import app.whisper.messenger.data.ChatCategory
import app.whisper.messenger.data.ContactEntity
import app.whisper.messenger.data.ContactResolver
import app.whisper.messenger.data.MessageEntity
import app.whisper.messenger.data.StickerEntity
import app.whisper.messenger.data.StickerMeta
import app.whisper.messenger.service.ChatPresenceInfo
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.ui.components.AvatarImage
import app.whisper.messenger.ui.components.LocalMediaImage
import app.whisper.messenger.ui.components.StickerInfoSheetContent
import app.whisper.messenger.ui.components.StickerLibrarySheetContent
import app.whisper.messenger.ui.components.openLocalMediaExternally
import app.whisper.messenger.ui.theme.LocalWhisperColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val SmoothCurve = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

private data class MentionCandidate(
    val jid: String,
    val displayName: String,
    val avatarUrl: String
)

private data class StickerInspectorTarget(
    val id: String,
    val filePath: String,
    val isAnimated: Boolean,
    val overrideMeta: StickerMeta? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    chatTitle: String,
    chatJid: String,
    category: String,
    isCommunityParent: Boolean,
    avatarUrl: String,
    metaSubtitle: String,
    presence: ChatPresenceInfo?,
    connectionPhase: ConnectionPhase,
    messages: List<MessageEntity>,
    stickers: List<StickerEntity>,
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
    onSend: (text: String, quoted: MessageEntity?, quotedSenderLabel: String, mentionedJids: List<String>) -> Unit,
    onSendMedia: (uri: Uri, kind: String, caption: String) -> Unit,
    onSendSticker: (StickerEntity) -> Unit,
    onToggleFavoriteSticker: (stickerId: String, filePath: String, meta: StickerMeta, isAnimated: Boolean) -> Unit,
    onCreateCustomSticker: (
        uri: Uri,
        cropSquare: Boolean,
        packName: String,
        author: String,
        emojisText: String,
        sendNow: Boolean
    ) -> Unit,
    onDownloadMedia: (MessageEntity) -> Unit,
    onRetryMessage: (MessageEntity) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalWhisperColors.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var draft by remember { mutableStateOf("") }
    var replyingTo by remember(chatJid) { mutableStateOf<MessageEntity?>(null) }
    var highlightedMessageId by remember(chatJid) { mutableStateOf<String?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showStickerSheet by remember { mutableStateOf(false) }
    var inspectedSticker by remember { mutableStateOf<StickerInspectorTarget?>(null) }
    var pendingAttachKind by remember { mutableStateOf("image") }
    val pendingMentions = remember(chatJid) { mutableStateMapOf<String, String>() } // displayName -> jid

    var restoredForJid by remember(chatJid) { mutableStateOf(false) }
    var lastObservedSize by remember(chatJid) { mutableIntStateOf(0) }
    var newMessagesWhileUp by remember(chatJid) { mutableIntStateOf(0) }
    val firstUnreadDividerIndex = remember(chatJid, initialScrollMessageId, initialUnreadCount) {
        if (initialScrollMessageId.isBlank() && initialUnreadCount > 0) initialUnreadCount else 0
    }

    val latestMessages by rememberUpdatedState(messages)
    val latestSaveScroll by rememberUpdatedState(onSaveScrollPosition)

    val isChannel = category == ChatCategory.CHANNEL || chatJid.endsWith("@newsletter")
    val isGroupLike = category == ChatCategory.GROUP ||
        category == ChatCategory.COMMUNITY ||
        chatJid.endsWith("@g.us")

    val favoriteIds = remember(stickers) { stickers.mapTo(HashSet()) { it.id } }

    val mentionCandidates = remember(messages, contactsByJid, lidToPn, isGroupLike) {
        if (!isGroupLike) emptyList()
        else {
            val map = LinkedHashMap<String, MentionCandidate>()
            for (i in messages.lastIndex downTo 0) {
                val msg = messages[i]
                if (msg.isFromMe || msg.senderJid.isBlank()) continue
                val key = ContactResolver.resolvePnJid(msg.senderJid, lidToPn)
                if (key.isBlank() || key.endsWith("@g.us") || key in map) continue
                val name = ContactResolver.resolveDisplayName(
                    rawJid = key,
                    fallbackPushName = msg.senderName.takeUnless { ContactResolver.isFallbackLabel(it, key) }.orEmpty(),
                    contactsByJid = contactsByJid,
                    lidToPn = lidToPn
                )
                val avatar = ContactResolver.resolveAvatarUrl(key, "", contactsByJid, lidToPn)
                map[key] = MentionCandidate(jid = key, displayName = name, avatarUrl = avatar)
                if (map.size >= 30) break
            }
            contactsByJid.values.forEach { c ->
                val key = ContactResolver.resolvePnJid(c.jid, lidToPn)
                if (key.endsWith("@s.whatsapp.net") && key !in map && map.size < 60) {
                    map[key] = MentionCandidate(jid = key, displayName = c.bestName, avatarUrl = c.avatarUrl)
                }
            }
            map.values.toList()
        }
    }

    val activeMentionQuery = remember(draft, isGroupLike) {
        if (!isGroupLike) null
        else {
            val atIdx = draft.lastIndexOf('@')
            if (atIdx < 0) null
            else if (atIdx > 0 && !draft[atIdx - 1].isWhitespace()) null
            else {
                val tail = draft.substring(atIdx + 1)
                if (tail.contains(' ') || tail.contains('\n')) null else tail
            }
        }
    }

    val filteredMentions = remember(activeMentionQuery, mentionCandidates) {
        val q = activeMentionQuery?.trim()?.lowercase(Locale.getDefault()) ?: return@remember emptyList()
        if (q.isEmpty()) mentionCandidates.take(6)
        else mentionCandidates.filter {
            it.displayName.lowercase(Locale.getDefault()).contains(q) ||
                it.jid.substringBefore("@").contains(q)
        }.take(6)
    }

    val isAtBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisible.index >= total - 1
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf { restoredForJid && messages.isNotEmpty() && !isAtBottom }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val caption = draft.trim().takeIf { pendingAttachKind != "audio" }.orEmpty()
            onSendMedia(uri, pendingAttachKind, caption)
            if (caption.isNotEmpty()) draft = ""
        }
    }

    LaunchedEffect(chatJid, lidToPn[chatJid]) {
        if (chatJid.endsWith("@lid") && lidToPn[chatJid] == null) {
            onRequestResolveLid(chatJid)
        }
    }

    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            delay(1_400)
            highlightedMessageId = null
        }
    }

    LaunchedEffect(chatJid, messages.size) {
        if (messages.isEmpty()) return@LaunchedEffect

        if (!restoredForJid) {
            val savedIdx = if (initialScrollMessageId.isNotBlank()) {
                messages.indexOfFirst { it.id == initialScrollMessageId }
            } else {
                -1
            }
            when {
                savedIdx >= 0 -> listState.scrollToItem(savedIdx, initialScrollOffsetPx.coerceAtLeast(0))
                initialUnreadCount > 0 -> {
                    val unreadIdx = (messages.size - initialUnreadCount).coerceIn(0, messages.lastIndex)
                    listState.scrollToItem(unreadIdx, 0)
                }
                else -> listState.scrollToItem(messages.lastIndex)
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
        if (isAtBottom && newMessagesWhileUp > 0) newMessagesWhileUp = 0
    }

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

    val presenceText = remember(presence, isGroupLike, contactsByJid, lidToPn) {
        ContactResolver.formatPresenceLabel(presence, isGroupLike, contactsByJid, lidToPn)
    }

    val sendCurrentDraft = {
        var outgoingText = draft
        val mentionedJids = ArrayList<String>()
        pendingMentions.entries.forEach { (displayName, jid) ->
            val token = "@$displayName"
            if (outgoingText.contains(token)) {
                val userPart = ContactResolver.resolvePnJid(jid, lidToPn).substringBefore("@")
                if (userPart.isNotBlank()) {
                    outgoingText = outgoingText.replace(token, "@$userPart")
                    mentionedJids.add(ContactResolver.resolvePnJid(jid, lidToPn))
                }
            }
        }
        val quote = replyingTo
        val quoteSenderLabel = if (quote == null) {
            ""
        } else if (quote.isFromMe) {
            "Anda"
        } else if (isGroupLike) {
            ContactResolver.resolveDisplayName(
                rawJid = quote.senderJid,
                fallbackPushName = quote.senderName.takeUnless { ContactResolver.isFallbackLabel(it, quote.senderJid) }.orEmpty(),
                contactsByJid = contactsByJid,
                lidToPn = lidToPn
            )
        } else {
            chatTitle
        }
        onSend(outgoingText, quote, quoteSenderLabel, mentionedJids)
        draft = ""
        replyingTo = null
        pendingMentions.clear()
    }

    Scaffold(
        containerColor = colors.chatBackdrop,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.topBar,
                    titleContentColor = colors.onTopBar,
                    navigationIconContentColor = colors.onTopBar
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = "Kembali ke daftar chat",
                            tint = colors.onTopBar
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
                                color = colors.onTopBar,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = presenceText ?: when (connectionPhase) {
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
                            Text(
                                text = subtitle,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (presenceText != null) Color(0xFFA7F3D0) else colors.onTopBarMuted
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.chatBackdrop)
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    // Group @mention suggestion popup
                    AnimatedVisibility(
                        visible = activeMentionQuery != null && filteredMentions.isNotEmpty(),
                        enter = expandVertically(tween(150, easing = SmoothCurve)) + fadeIn(tween(120)),
                        exit = shrinkVertically(tween(120, easing = SmoothCurve)) + fadeOut(tween(100))
                    ) {
                        Surface(
                            color = colors.surface,
                            shadowElevation = 4.dp,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Column {
                                filteredMentions.forEachIndexed { idx, candidate ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(role = Role.Button) {
                                                val atIdx = draft.lastIndexOf('@')
                                                if (atIdx >= 0) {
                                                    draft = draft.substring(0, atIdx) + "@${candidate.displayName} "
                                                    pendingMentions[candidate.displayName] = candidate.jid
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        AvatarImage(
                                            url = candidate.avatarUrl,
                                            label = candidate.displayName,
                                            textSize = 12.sp,
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Text(
                                            text = candidate.displayName,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.primaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "@",
                                            fontSize = 13.sp,
                                            color = colors.mentionLink,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    if (idx < filteredMentions.lastIndex) {
                                        HorizontalDivider(color = colors.divider.copy(alpha = 0.6f))
                                    }
                                }
                            }
                        }
                    }

                    // Active quoted-reply composer banner
                    AnimatedVisibility(
                        visible = replyingTo != null,
                        enter = expandVertically(tween(160, easing = SmoothCurve)) + fadeIn(tween(140)),
                        exit = shrinkVertically(tween(130, easing = SmoothCurve)) + fadeOut(tween(110))
                    ) {
                        val q = replyingTo
                        if (q != null) {
                            val senderLabel = when {
                                q.isFromMe -> "Anda"
                                isGroupLike -> ContactResolver.resolveDisplayName(
                                    rawJid = q.senderJid,
                                    fallbackPushName = q.senderName.takeUnless { ContactResolver.isFallbackLabel(it, q.senderJid) }.orEmpty(),
                                    contactsByJid = contactsByJid,
                                    lidToPn = lidToPn
                                )
                                else -> chatTitle
                            }
                            val barColor = if (q.isFromMe) colors.quoteBarSelf else colors.quoteBarOther
                            Surface(
                                color = colors.surface,
                                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 10.dp, top = 8.dp, bottom = 4.dp, end = 6.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.elevatedSurface),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .height(44.dp)
                                            .background(barColor)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = senderLabel,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = barColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = q.body.ifBlank { "[${q.kind}]" },
                                            fontSize = 13.sp,
                                            color = colors.secondaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { replyingTo = null },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_close),
                                            contentDescription = "Batal balas",
                                            tint = colors.secondaryInk,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(colors.surface)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            IconButton(
                                onClick = { showStickerSheet = true },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_sticker),
                                    contentDescription = "Stiker dan pembuat stiker",
                                    tint = colors.secondaryInk,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                placeholder = { Text("Tulis pesan", color = colors.secondaryInk) },
                                maxLines = 4,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedTextColor = colors.primaryInk,
                                    unfocusedTextColor = colors.primaryInk,
                                    cursorColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { showAttachSheet = true },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_attach),
                                    contentDescription = "Lampirkan media",
                                    tint = colors.secondaryInk,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable(
                                    enabled = draft.isNotBlank(),
                                    role = Role.Button,
                                    onClick = sendCurrentDraft
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_send),
                                contentDescription = "Kirim pesan",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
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
                        color = colors.secondaryInk,
                        modifier = Modifier
                            .background(colors.surface.copy(alpha = 0.86f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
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
                        val isHighlighted = highlightedMessageId == msg.id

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
                            SwipeToReplyWrapper(
                                enabled = !isChannel,
                                isHighlighted = isHighlighted,
                                onTriggerReply = { replyingTo = msg }
                            ) {
                                MessageBubble(
                                    message = msg,
                                    showGroupAvatar = isGroupLike && !msg.isFromMe,
                                    isFirstInRun = isFirstInSenderRun,
                                    senderName = resolvedSenderName,
                                    senderAvatarUrl = senderAvatarUrl,
                                    contactsByJid = contactsByJid,
                                    lidToPn = lidToPn,
                                    chatTitle = chatTitle,
                                    onRequestSenderAvatar = {
                                        if (senderAvatarTarget.isNotBlank() && !senderAvatarTarget.endsWith("@g.us")) {
                                            onRequestAvatar(senderAvatarTarget, ChatCategory.DIRECT, false)
                                        }
                                    },
                                    isDownloading = msg.id in downloadingMediaIds,
                                    mediaError = mediaErrors[msg.id],
                                    onQuoteClick = { quotedId ->
                                        val targetIdx = messages.indexOfFirst { it.id == quotedId }
                                        if (targetIdx >= 0) {
                                            scope.launch {
                                                listState.animateScrollToItem(targetIdx)
                                                highlightedMessageId = quotedId
                                            }
                                        }
                                    },
                                    onInspectSticker = { path, isAnimated ->
                                        inspectedSticker = StickerInspectorTarget(
                                            id = msg.id,
                                            filePath = path,
                                            isAnimated = isAnimated
                                        )
                                    },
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
            }

            // Compact scroll-to-bottom button with unread count badge.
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
                            .size(40.dp)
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
                                tint = colors.secondaryInk,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    if (newMessagesWhileUp > 0) {
                        Box(
                            modifier = Modifier
                                .background(colors.accentGreen, CircleShape)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (newMessagesWhileUp > 99) "99+" else newMessagesWhileUp.toString(),
                                color = Color(0xFF0B141A),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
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

    if (showStickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showStickerSheet = false },
            containerColor = colors.surface
        ) {
            StickerLibrarySheetContent(
                stickers = stickers,
                canSendToChat = !isChannel,
                onSendSticker = { sticker ->
                    showStickerSheet = false
                    onSendSticker(sticker)
                },
                onInspectSticker = { sticker ->
                    showStickerSheet = false
                    inspectedSticker = StickerInspectorTarget(
                        id = sticker.id,
                        filePath = sticker.filePath,
                        isAnimated = sticker.isAnimated,
                        overrideMeta = StickerMeta(
                            packId = sticker.packId,
                            packName = sticker.packName,
                            author = sticker.author,
                            emojis = sticker.emojis.split(" ").filter { it.isNotBlank() }
                        )
                    )
                },
                onCreateSticker = { uri, crop, pack, author, emojis, sendNow ->
                    onCreateCustomSticker(uri, crop, pack, author, emojis, sendNow)
                    if (sendNow) showStickerSheet = false
                }
            )
        }
    }

    val targetSticker = inspectedSticker
    if (targetSticker != null) {
        val isFav = targetSticker.id in favoriteIds
        val matchingSaved = stickers.firstOrNull { it.id == targetSticker.id }
        ModalBottomSheet(
            onDismissRequest = { inspectedSticker = null },
            containerColor = colors.surface
        ) {
            StickerInfoSheetContent(
                filePath = targetSticker.filePath,
                isAnimated = targetSticker.isAnimated,
                isFavorite = isFav,
                overrideMeta = targetSticker.overrideMeta,
                canSendToChat = !isChannel && matchingSaved != null,
                onToggleFavorite = { meta ->
                    onToggleFavoriteSticker(targetSticker.id, targetSticker.filePath, meta, targetSticker.isAnimated)
                    if (isFav) inspectedSticker = null
                },
                onSendAgain = matchingSaved?.let { saved ->
                    {
                        inspectedSticker = null
                        onSendSticker(saved)
                    }
                }
            )
        }
    }
}

@Composable
private fun SwipeToReplyWrapper(
    enabled: Boolean,
    isHighlighted: Boolean,
    onTriggerReply: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = LocalWhisperColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thresholdPx = remember(density) { with(density) { 56.dp.toPx() } }
    val maxDragPx = remember(density) { with(density) { 74.dp.toPx() } }
    val offsetX = remember { Animatable(0f) }
    var triggered by remember { mutableStateOf(false) }

    val bgHighlight by animateColorAsState(
        targetValue = if (isHighlighted) colors.quoteHighlight else Color.Transparent,
        animationSpec = tween(220),
        label = "quote_highlight_bg"
    )

    val progress = (offsetX.value / thresholdPx).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgHighlight)
            .then(
                if (!enabled) Modifier
                else Modifier.pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (offsetX.value >= thresholdPx) {
                                onTriggerReply()
                            }
                            triggered = false
                            scope.launch {
                                offsetX.animateTo(
                                    0f,
                                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                                )
                            }
                        },
                        onDragCancel = {
                            triggered = false
                            scope.launch {
                                offsetX.animateTo(
                                    0f,
                                    animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
                                )
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            val next = (offsetX.value + dragAmount).coerceIn(0f, maxDragPx)
                            if (next > 4f || dragAmount > 0f) {
                                change.consume()
                                scope.launch { offsetX.snapTo(next) }
                                if (next >= thresholdPx && !triggered) {
                                    triggered = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (next < thresholdPx) {
                                    triggered = false
                                }
                            }
                        }
                    )
                }
            )
    ) {
        if (offsetX.value > 2f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 12.dp)
                    .size(32.dp)
                    .scale(0.6f + 0.4f * progress)
                    .alpha(progress)
                    .clip(CircleShape)
                    .background(colors.surface.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_reply),
                    contentDescription = "Balas pesan",
                    tint = colors.primaryInk,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Box(modifier = Modifier.offset { IntOffset(offsetX.value.roundToInt(), 0) }) {
            content()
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
        HorizontalDivider(color = colors.primaryInk.copy(alpha = 0.14f), modifier = Modifier.weight(1f))
        Text(
            text = "Pesan belum dibaca",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = colors.primaryInk,
            modifier = Modifier
                .background(colors.surface, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
        HorizontalDivider(color = colors.primaryInk.copy(alpha = 0.14f), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MessageBubble(
    message: MessageEntity,
    showGroupAvatar: Boolean,
    isFirstInRun: Boolean,
    senderName: String,
    senderAvatarUrl: String,
    contactsByJid: Map<String, ContactEntity>,
    lidToPn: Map<String, String>,
    chatTitle: String,
    onRequestSenderAvatar: () -> Unit,
    isDownloading: Boolean,
    mediaError: String?,
    onQuoteClick: (String) -> Unit,
    onInspectSticker: (filePath: String, isAnimated: Boolean) -> Unit,
    onDownload: () -> Unit,
    onOpenLocal: (path: String, mime: String) -> Unit,
    onRetry: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val isSticker = message.kind == "sticker"
    val bubbleColor = if (message.isFromMe) colors.outgoingBubble else colors.incomingBubble
    val shape = if (message.isFromMe) {
        RoundedCornerShape(topStart = 12.dp, topEnd = 3.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
    } else {
        RoundedCornerShape(topStart = 3.dp, topEnd = 12.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
    }

    val metaObj = remember(message.mediaMetaJson) {
        if (message.mediaMetaJson.isBlank()) null
        else runCatching { JSONObject(message.mediaMetaJson) }.getOrNull()
    }
    val mimeType = metaObj?.optString("mimetype").orEmpty()
    val durationSecs = metaObj?.optInt("duration_secs", 0) ?: 0
    val isAnimatedSticker = metaObj?.optBoolean("is_animated", false) ?: false
    val localExists = remember(message.id, message.mediaLocalPath) {
        message.mediaLocalPath.isNotBlank() && File(message.mediaLocalPath).exists()
    }
    val canDownload = message.mediaMetaJson.isNotBlank() && !localExists

    val mentionedJids = remember(message.mentionedJidsJson) {
        if (message.mentionedJidsJson.isBlank()) emptyList()
        else runCatching {
            val arr = JSONArray(message.mentionedJidsJson)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val v = bareJid(arr.optString(i))
                    if (v.isNotBlank()) add(v)
                }
            }
        }.getOrDefault(emptyList())
    }

    val renderedBody = remember(message.body, mentionedJids, contactsByJid, lidToPn, colors.mentionLink) {
        buildMentionAnnotatedText(message.body, mentionedJids, contactsByJid, lidToPn, colors.mentionLink)
    }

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
                .widthIn(max = 294.dp)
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
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    }
                )
        ) {
            if (showGroupAvatar && isFirstInRun && senderName.isNotBlank()) {
                Text(
                    text = senderName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.quoteBarOther,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isSticker) Modifier.padding(bottom = 2.dp) else Modifier
                )
                if (!isSticker) Spacer(modifier = Modifier.height(2.dp))
            }

            if (message.quotedId.isNotBlank() && !isSticker) {
                val quoteLabel = remember(message.quotedSenderName, message.quotedSenderJid, contactsByJid, lidToPn) {
                    when {
                        message.quotedSenderName.isNotBlank() -> message.quotedSenderName
                        message.quotedSenderJid.isNotBlank() -> ContactResolver.resolveDisplayName(
                            rawJid = message.quotedSenderJid,
                            fallbackPushName = "",
                            contactsByJid = contactsByJid,
                            lidToPn = lidToPn
                        )
                        else -> chatTitle
                    }
                }
                val barColor = if (message.quotedSenderName == "Anda") colors.quoteBarSelf else colors.quoteBarOther
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 5.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.primaryInk.copy(alpha = 0.06f))
                        .clickable(role = Role.Button) { onQuoteClick(message.quotedId) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(40.dp)
                            .background(barColor)
                    )
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .weight(1f, fill = false)
                    ) {
                        Text(
                            text = quoteLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = barColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = message.quotedBody.ifBlank { "Pesan" },
                            fontSize = 12.sp,
                            color = colors.secondaryInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                                .clickable(role = Role.Button) {
                                    onInspectSticker(message.mediaLocalPath, isAnimatedSticker)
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
                                .clip(RoundedCornerShape(8.dp))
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
                            text = renderedBody,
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
                            text = renderedBody,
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
                    if (message.body.isNotEmpty()) {
                        Text(
                            text = renderedBody,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            color = colors.primaryInk
                        )
                    } else {
                        Text(
                            text = "[${message.kind}]",
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            color = colors.secondaryInk
                        )
                    }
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

            Spacer(modifier = Modifier.height(2.dp))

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
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

private fun buildMentionAnnotatedText(
    rawBody: String,
    mentionedJids: List<String>,
    contactsByJid: Map<String, ContactEntity>,
    lidToPn: Map<String, String>,
    mentionColor: Color
): AnnotatedString {
    if (rawBody.isBlank() || !rawBody.contains('@')) return AnnotatedString(rawBody)

    val byUser = HashMap<String, String>(mentionedJids.size * 2)
    mentionedJids.forEach { jid ->
        val resolvedName = ContactResolver.resolveDisplayName(
            rawJid = jid,
            fallbackPushName = "",
            contactsByJid = contactsByJid,
            lidToPn = lidToPn
        )
        val rawUser = jid.substringBefore("@")
        if (rawUser.isNotBlank()) byUser[rawUser] = resolvedName
        val pnUser = ContactResolver.resolvePnJid(jid, lidToPn).substringBefore("@")
        if (pnUser.isNotBlank()) byUser[pnUser] = resolvedName
    }

    val tokenRegex = Regex("@([0-9]{5,20})")
    return buildAnnotatedString {
        var cursor = 0
        for (match in tokenRegex.findAll(rawBody)) {
            if (match.range.first > cursor) {
                append(rawBody.substring(cursor, match.range.first))
            }
            val userDigits = match.groupValues[1]
            val label = byUser[userDigits] ?: run {
                val pnMatch = ContactResolver.resolveDisplayName(
                    rawJid = "$userDigits@s.whatsapp.net",
                    fallbackPushName = "",
                    contactsByJid = contactsByJid,
                    lidToPn = lidToPn
                )
                val lidMatch = lidToPn["$userDigits@lid"]?.let { pn ->
                    ContactResolver.resolveDisplayName(pn, "", contactsByJid, lidToPn)
                }
                when {
                    !lidMatch.isNullOrBlank() && lidMatch != "Kontak WhatsApp" -> lidMatch
                    !ContactResolver.isFallbackLabel(pnMatch, "$userDigits@s.whatsapp.net") -> pnMatch
                    else -> "+$userDigits"
                }
            }
            val start = length
            append("@$label")
            addStyle(
                style = SpanStyle(color = mentionColor, fontWeight = FontWeight.Medium),
                start = start,
                end = length
            )
            cursor = match.range.last + 1
        }
        if (cursor < rawBody.length) {
            append(rawBody.substring(cursor))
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
            .background(colors.primaryInk.copy(alpha = 0.06f))
            .clickable(enabled = !isDownloading, role = Role.Button, onClick = onAction)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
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
