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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.whisper.messenger.data.MessageEntity
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.ui.components.AvatarImage
import app.whisper.messenger.ui.theme.LocalWhisperColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    onBack: () -> Unit,
    onRequestAvatar: () -> Unit,
    onSend: (String) -> Unit,
    onRetryMessage: (MessageEntity) -> Unit
) {
    val colors = LocalWhisperColors.current
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    val isChannel = category == ChatCategory.CHANNEL || chatJid.endsWith("@newsletter")
    val isGroupLike = category == ChatCategory.GROUP ||
        category == ChatCategory.COMMUNITY ||
        chatJid.endsWith("@g.us")

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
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
                            onMissingUrl = if (!isChannel) onRequestAvatar else null,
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
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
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
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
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
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item { Spacer(modifier = Modifier.height(6.dp)) }
                items(messages, key = { it.id }) { msg ->
                    MessageBubble(
                        message = msg,
                        showSenderName = isGroupLike && !msg.isFromMe,
                        onRetry = { onRetryMessage(msg) }
                    )
                }
                item { Spacer(modifier = Modifier.height(8.dp)) }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: MessageEntity,
    showSenderName: Boolean,
    onRetry: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val bubbleColor = if (message.isFromMe) colors.outgoingBubble else colors.incomingBubble
    val shape = if (message.isFromMe) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isFromMe) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(shape)
                .background(bubbleColor)
                .then(
                    if (message.status == "failed") {
                        Modifier.clickable(role = Role.Button, onClick = onRetry)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (showSenderName && message.senderName.isNotBlank()) {
                Text(
                    text = message.senderName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(2.dp))
            }

            Text(
                text = message.body.ifEmpty { "[${message.kind}]" },
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = colors.primaryInk
            )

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

private fun formatBubbleTime(ms: Long): String {
    if (ms <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
}
