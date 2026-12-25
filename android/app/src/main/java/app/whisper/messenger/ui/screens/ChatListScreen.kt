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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.whisper.messenger.data.ChatEntity
import app.whisper.messenger.data.ThemeMode
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.service.EngineUiState
import app.whisper.messenger.ui.theme.LocalWhisperColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    engine: EngineUiState,
    chats: List<ChatEntity>,
    themeMode: ThemeMode,
    onOpenChat: (String) -> Unit,
    onStartNewChat: (phone: String, name: String) -> String?,
    onThemeChange: (ThemeMode) -> Unit,
    onReconnect: () -> Unit,
    onLogout: () -> Unit
) {
    val colors = LocalWhisperColors.current
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showNewChat by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    val filteredChats = remember(chats, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        if (q.isEmpty()) chats
        else chats.filter {
            it.displayName.lowercase(Locale.getDefault()).contains(q) ||
                it.lastMessage.lowercase(Locale.getDefault()).contains(q) ||
                it.jid.contains(q)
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
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Cari chat atau pesan") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text(
                                text = "Whisper",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 20.sp
                            )
                            val subtitle = when (engine.phase) {
                                ConnectionPhase.CONNECTED -> if (engine.historySyncing) "Menyinkronkan riwayat" else "Terhubung"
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
                            imageVector = if (searchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                            contentDescription = if (searchOpen) "Tutup pencarian" else "Cari percakapan",
                            tint = colors.primaryInk
                        )
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Buka pengaturan",
                            tint = colors.primaryInk
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewChat = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AddComment,
                    contentDescription = "Mulai chat baru"
                )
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

            if (filteredChats.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (searchQuery.isBlank()) "Belum ada percakapan" else "Tidak ada hasil",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryInk
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (searchQuery.isBlank()) {
                                "Pesan masuk muncul di sini atau mulai percakapan dengan tombol di kanan bawah."
                            } else {
                                "Coba kata kunci lain untuk pencarian."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryInk
                        )
                        if (searchQuery.isBlank()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { showNewChat = true },
                                modifier = Modifier.height(48.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Mulai Chat Baru")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredChats, key = { it.jid }) { chat ->
                        ChatRow(
                            chat = chat,
                            presence = engine.presenceByChat[chat.jid],
                            onClick = { onOpenChat(chat.jid) }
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

    if (showNewChat) {
        NewChatDialog(
            onDismiss = { showNewChat = false },
            onSubmit = { phone, name ->
                val error = onStartNewChat(phone, name)
                if (error == null) {
                    showNewChat = false
                }
                error
            }
        )
    }

    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            containerColor = colors.surface
        ) {
            SettingsSheetContent(
                engine = engine,
                themeMode = themeMode,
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

@Composable
private fun ChatRow(
    chat: ChatEntity,
    presence: String?,
    onClick: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val initial = chat.displayName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "W"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }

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

            Spacer(modifier = Modifier.height(3.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (presence == null && chat.lastFromMe && chat.lastMessage.isNotEmpty()) {
                    StatusTick(status = chat.lastStatus)
                    Spacer(modifier = Modifier.width(4.dp))
                }
                val preview = when (presence) {
                    "typing" -> "sedang mengetik..."
                    "recording" -> "merekam pesan suara..."
                    else -> chat.lastMessage.ifEmpty { "Belum ada pesan" }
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
                    Box(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (chat.unreadCount > 99) "99+" else chat.unreadCount.toString(),
                            style = TextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontFeatureSettings = "tnum"
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusTick(status: String) {
    val colors = LocalWhisperColors.current
    val icon = when (status) {
        "pending" -> Icons.Outlined.Schedule
        "read" -> Icons.Outlined.DoneAll
        "delivered" -> Icons.Outlined.DoneAll
        "failed" -> Icons.Outlined.ErrorOutline
        else -> Icons.Outlined.Done
    }
    val tint = when (status) {
        "read" -> colors.readTick
        "failed" -> MaterialTheme.colorScheme.error
        else -> colors.secondaryInk
    }
    Icon(
        imageVector = icon,
        contentDescription = status,
        tint = tint,
        modifier = Modifier.size(16.dp)
    )
}

@Composable
private fun NewChatDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> String?
) {
    var phone by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mulai Chat Baru") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
            }
        },
        confirmButton = {
            Button(
                onClick = { errorText = onSubmit(phone, name) },
                modifier = Modifier.height(48.dp)
            ) {
                Text("Buka Chat")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Batal")
            }
        }
    )
}

@Composable
private fun SettingsSheetContent(
    engine: EngineUiState,
    themeMode: ThemeMode,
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
