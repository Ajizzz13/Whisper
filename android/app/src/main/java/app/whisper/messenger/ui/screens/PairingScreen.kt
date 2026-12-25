package app.whisper.messenger.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.whisper.messenger.service.ConnectionPhase
import app.whisper.messenger.service.EngineUiState
import app.whisper.messenger.ui.components.QrCodeImage
import app.whisper.messenger.ui.components.WhisperMark
import app.whisper.messenger.ui.theme.LocalWhisperColors

@Composable
fun PairingScreen(
    state: EngineUiState,
    onRequestPairCode: (String) -> Unit,
    onRetry: () -> Unit
) {
    val colors = LocalWhisperColors.current
    val clipboard = LocalClipboardManager.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var phoneInput by remember { mutableStateOf("") }
    var copiedFeedback by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.canvas
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            WhisperMark(modifier = Modifier.size(56.dp))
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Whisper",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryInk
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Tautkan sebagai perangkat pendamping WhatsApp",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryInk,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            if (state.phase == ConnectionPhase.ERROR) {
                ErrorStateCard(
                    message = state.statusMessage,
                    onRetry = onRetry
                )
                return@Column
            }

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = colors.canvas,
                contentColor = MaterialTheme.colorScheme.primary,
                divider = { HorizontalDivider(color = colors.divider) }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Kode QR") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Nomor Telepon") }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (selectedTab == 0) {
                QrTabContent(
                    state = state,
                    onRetry = onRetry
                )
            } else {
                PhoneTabContent(
                    state = state,
                    phoneInput = phoneInput,
                    copiedFeedback = copiedFeedback,
                    onPhoneChange = { phoneInput = it },
                    onSubmit = {
                        copiedFeedback = false
                        onRequestPairCode(phoneInput)
                    },
                    onCopyCode = { code ->
                        clipboard.setText(AnnotatedString(code))
                        copiedFeedback = true
                    }
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(12.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Langkah menautkan",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.primaryInk
                )
                Text(
                    text = "1. Buka WhatsApp di ponsel utama.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryInk
                )
                Text(
                    text = "2. Buka menu Perangkat Tertaut, lalu pilih Tautkan Perangkat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryInk
                )
                Text(
                    text = "3. Pindai kode QR atau masukkan kode penautan 8 karakter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryInk
                )
            }
        }
    }
}

@Composable
private fun QrTabContent(
    state: EngineUiState,
    onRetry: () -> Unit
) {
    val colors = LocalWhisperColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        val qr = state.qrCode
        if (qr.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .background(colors.surface, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 3.dp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        } else {
            QrCodeImage(
                payload = qr,
                modifier = Modifier.size(248.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Kode QR diperbarui otomatis saat kedaluwarsa.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryInk
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = onRetry,
            modifier = Modifier.height(48.dp)
        ) {
            Text("Muat Ulang Sesi")
        }
    }
}

@Composable
private fun PhoneTabContent(
    state: EngineUiState,
    phoneInput: String,
    copiedFeedback: Boolean,
    onPhoneChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onCopyCode: (String) -> Unit
) {
    val colors = LocalWhisperColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = phoneInput,
            onValueChange = onPhoneChange,
            label = { Text("Nomor WhatsApp (kode negara)") },
            placeholder = { Text("628123456789") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = onSubmit,
            enabled = !state.pairCodeLoading && state.phase != ConnectionPhase.INITIALIZING,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (state.pairCodeLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                Text("Minta Kode Penautan")
            }
        }

        if (!state.pairCodeError.isNullOrBlank()) {
            Text(
                text = state.pairCodeError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        val code = state.pairCode
        if (!code.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatPairCode(code),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp,
                    color = colors.primaryInk
                )
                IconButton(
                    onClick = { onCopyCode(code) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "Salin kode penautan",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (copiedFeedback) {
                Text(
                    text = "Kode disalin ke papan klip.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ErrorStateCard(
    message: String,
    onRetry: () -> Unit
) {
    val colors = LocalWhisperColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(12.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Gagal menghubungkan Whisper",
            style = MaterialTheme.typography.titleMedium,
            color = colors.primaryInk
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryInk,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.width(4.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier.height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text("Coba Hubungkan Ulang")
        }
    }
}

private fun formatPairCode(raw: String): String {
    val clean = raw.replace("-", "")
    return if (clean.length == 8) {
        "${clean.substring(0, 4)}-${clean.substring(4)}"
    } else {
        raw
    }
}
