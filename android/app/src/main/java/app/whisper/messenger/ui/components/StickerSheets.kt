package app.whisper.messenger.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.whisper.messenger.R
import app.whisper.messenger.data.StickerEntity
import app.whisper.messenger.data.StickerMeta
import app.whisper.messenger.data.StickerMetadata
import app.whisper.messenger.ui.theme.LocalWhisperColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.graphics.BitmapFactory

@Composable
fun StickerLibrarySheetContent(
    stickers: List<StickerEntity>,
    canSendToChat: Boolean,
    initialTab: Int = 0,
    onSendSticker: (StickerEntity) -> Unit,
    onInspectSticker: (StickerEntity) -> Unit,
    onCreateSticker: (
        uri: Uri,
        cropSquare: Boolean,
        packName: String,
        author: String,
        emojisText: String,
        sendNow: Boolean
    ) -> Unit
) {
    val colors = LocalWhisperColors.current
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val tabs = listOf("Favorit (${stickers.size})", "Buat Stiker")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
    ) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = colors.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            indicator = { tabPositions ->
                if (selectedTab < tabPositions.size) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = {
                        Text(
                            text = label,
                            fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selectedTab == idx) MaterialTheme.colorScheme.primary else colors.secondaryInk
                        )
                    }
                )
            }
        }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
            label = "sticker_sheet_tab"
        ) { tab ->
            if (tab == 0) {
                FavoriteStickersGrid(
                    stickers = stickers,
                    canSendToChat = canSendToChat,
                    onTapSticker = { sticker ->
                        if (canSendToChat) onSendSticker(sticker) else onInspectSticker(sticker)
                    },
                    onOpenInfo = onInspectSticker,
                    onSwitchToCreator = { selectedTab = 1 }
                )
            } else {
                StickerCreatorForm(
                    canSendToChat = canSendToChat,
                    onSave = { uri, crop, pack, author, emojis, sendNow ->
                        onCreateSticker(uri, crop, pack, author, emojis, sendNow)
                        if (!sendNow) selectedTab = 0
                    }
                )
            }
        }
    }
}

@Composable
private fun FavoriteStickersGrid(
    stickers: List<StickerEntity>,
    canSendToChat: Boolean,
    onTapSticker: (StickerEntity) -> Unit,
    onOpenInfo: (StickerEntity) -> Unit,
    onSwitchToCreator: () -> Unit
) {
    val colors = LocalWhisperColors.current
    if (stickers.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_sticker),
                contentDescription = null,
                tint = colors.secondaryInk,
                modifier = Modifier.size(40.dp)
            )
            Text(
                text = "Belum ada stiker favorit",
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryInk
            )
            Text(
                text = "Ketuk stiker di chat untuk melihat info & tambahkan ke Favorit, atau buat stiker baru sendiri.",
                fontSize = 13.sp,
                color = colors.secondaryInk,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onSwitchToCreator,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(22.dp)
            ) {
                Text("Buat Stiker")
            }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        contentPadding = PaddingValues(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
    ) {
        items(stickers, key = { it.id }) { sticker ->
            Box(
                modifier = Modifier
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.elevatedSurface)
                    .clickable(role = Role.Button) { onTapSticker(sticker) }
                    .padding(6.dp)
            ) {
                LocalMediaImage(
                    filePath = sticker.filePath,
                    contentDescription = sticker.packName.ifBlank { "Stiker" },
                    contentScale = ContentScale.Fit,
                    allowAnimation = true,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(colors.surface.copy(alpha = 0.85f))
                        .clickable(role = Role.Button) { onOpenInfo(sticker) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(if (canSendToChat) R.drawable.ic_star_filled else R.drawable.ic_star_filled),
                        contentDescription = "Info stiker",
                        tint = Color(0xFFF5A623),
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StickerCreatorForm(
    canSendToChat: Boolean,
    onSave: (
        uri: Uri,
        cropSquare: Boolean,
        packName: String,
        author: String,
        emojisText: String,
        sendNow: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalWhisperColors.current
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cropSquare by remember { mutableStateOf(false) }
    var packName by remember { mutableStateOf("Stiker Whisper") }
    var author by remember { mutableStateOf("") }
    var emojisText by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pickedUri = uri
        }
    }

    LaunchedEffect(pickedUri) {
        val uri = pickedUri ?: run {
            previewBitmap = null
            return@LaunchedEffect
        }
        previewBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 640) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.elevatedSurface)
                    .border(1.dp, colors.divider, RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { picker.launch("image/*") },
                contentAlignment = Alignment.Center
            ) {
                val bmp = previewBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Pratinjau stiker",
                        contentScale = if (cropSquare) ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(if (cropSquare) 0.dp else 4.dp)
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            painter = painterResource(R.drawable.ic_image),
                            contentDescription = "Pilih gambar",
                            tint = colors.secondaryInk,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Pilih Foto", fontSize = 11.sp, color = colors.secondaryInk)
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Pembuat Stiker",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = colors.primaryInk
                )
                Text(
                    text = "Format WebP 512x512 dengan metadata EXIF WhatsApp asli.",
                    fontSize = 12.sp,
                    color = colors.secondaryInk
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !cropSquare,
                        onClick = { cropSquare = false },
                        label = { Text("Pas", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    FilterChip(
                        selected = cropSquare,
                        onClick = { cropSquare = true },
                        label = { Text("Potong 1:1", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }

        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = colors.divider,
            focusedContainerColor = colors.elevatedSurface,
            unfocusedContainerColor = colors.elevatedSurface
        )

        OutlinedTextField(
            value = packName,
            onValueChange = { packName = it },
            label = { Text("Nama Paket") },
            singleLine = true,
            colors = fieldColors,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = author,
            onValueChange = { author = it },
            label = { Text("Pembuat / Author") },
            placeholder = { Text("Misalnya nama Anda") },
            singleLine = true,
            colors = fieldColors,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = emojisText,
            onValueChange = { emojisText = it },
            label = { Text("Emoji / Deskripsi") },
            placeholder = { Text("Pisahkan spasi, contoh: 😀 🔥") },
            singleLine = true,
            colors = fieldColors,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    pickedUri?.let { onSave(it, cropSquare, packName, author, emojisText, false) }
                },
                enabled = pickedUri != null,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Text("Simpan", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (canSendToChat) {
                Button(
                    onClick = {
                        pickedUri?.let { onSave(it, cropSquare, packName, author, emojisText, true) }
                    },
                    enabled = pickedUri != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Text("Simpan & Kirim", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun StickerInfoSheetContent(
    filePath: String,
    isAnimated: Boolean,
    isFavorite: Boolean,
    overrideMeta: StickerMeta? = null,
    canSendToChat: Boolean,
    onToggleFavorite: (StickerMeta) -> Unit,
    onSendAgain: (() -> Unit)? = null
) {
    val colors = LocalWhisperColors.current
    var loadedMeta by remember(filePath, overrideMeta) {
        mutableStateOf(overrideMeta ?: StickerMeta())
    }

    LaunchedEffect(filePath, overrideMeta) {
        if (overrideMeta == null || (overrideMeta.packName.isBlank() && overrideMeta.author.isBlank())) {
            val read = withContext(Dispatchers.IO) { StickerMetadata.readFromFile(filePath) }
            loadedMeta = StickerMeta(
                packId = read.packId.ifBlank { overrideMeta?.packId.orEmpty() },
                packName = read.packName.ifBlank { overrideMeta?.packName.orEmpty() },
                author = read.author.ifBlank { overrideMeta?.author.orEmpty() },
                emojis = if (read.emojis.isNotEmpty()) read.emojis else overrideMeta?.emojis.orEmpty()
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .padding(bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(164.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.elevatedSurface)
                .padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            LocalMediaImage(
                filePath = filePath,
                contentDescription = "Stiker",
                contentScale = ContentScale.Fit,
                allowAnimation = true,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = loadedMeta.packName.ifBlank { "Stiker WhatsApp" },
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryInk,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (loadedMeta.author.isNotBlank()) "Pembuat: ${loadedMeta.author}" else "Pembuat tidak tercantum",
                fontSize = 13.sp,
                color = colors.secondaryInk,
                textAlign = TextAlign.Center
            )
            if (loadedMeta.emojiSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Deskripsi: ${loadedMeta.emojiSummary}",
                    fontSize = 13.sp,
                    color = colors.primaryInk,
                    textAlign = TextAlign.Center
                )
            }
            if (isAnimated) {
                Text(
                    text = "Stiker animasi",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        HorizontalDivider(color = colors.divider)

        Button(
            onClick = { onToggleFavorite(loadedMeta) },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isFavorite) colors.elevatedSurface else MaterialTheme.colorScheme.primary,
                contentColor = if (isFavorite) colors.primaryInk else MaterialTheme.colorScheme.onPrimary
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Icon(
                painter = painterResource(if (isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star),
                contentDescription = null,
                tint = if (isFavorite) Color(0xFFF5A623) else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (isFavorite) "Hapus dari Favorit" else "Tambah ke Favorit",
                fontWeight = FontWeight.SemiBold
            )
        }

        if (canSendToChat && onSendAgain != null) {
            OutlinedButton(
                onClick = onSendAgain,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_send),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Kirim Stiker")
            }
        }
    }
}
