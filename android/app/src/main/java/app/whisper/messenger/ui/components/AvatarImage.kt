package app.whisper.messenger.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val MAX_AVATAR_BYTES = 2 * 1024 * 1024
private const val TARGET_AVATAR_PX = 128

private object AvatarCache {
    private val memory = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun getOrFetch(context: Context, rawUrl: String): Bitmap? {
        val url = if (rawUrl.startsWith("/")) "https://pps.whatsapp.net$rawUrl" else rawUrl
        if (url.isBlank() || (!url.startsWith("https://") && !url.startsWith("http://"))) {
            return null
        }
        val key = cacheKey(url)
        memory.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            val cacheDir = File(context.cacheDir, "avatars").apply { mkdirs() }
            val diskFile = File(cacheDir, "$key.img")

            if (diskFile.exists() && diskFile.length() in 1..MAX_AVATAR_BYTES.toLong()) {
                val bytes = runCatching { diskFile.readBytes() }.getOrNull()
                if (bytes != null) {
                    decodeSampled(bytes)?.let { bmp ->
                        memory.put(key, bmp)
                        return@withContext bmp
                    }
                }
            }

            val bytes = downloadBounded(url) ?: return@withContext null
            val bitmap = decodeSampled(bytes) ?: return@withContext null
            runCatching { diskFile.writeBytes(bytes) }
            memory.put(key, bitmap)
            bitmap
        }
    }

    private fun downloadBounded(urlString: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                doInput = true
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_AVATAR_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeSampled(bytes: ByteArray): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > TARGET_AVATAR_PX * 2 &&
                bounds.outHeight / sample > TARGET_AVATAR_PX * 2
            ) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Exception) {
            null
        }
    }

    private fun cacheKey(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return buildString(24) {
            for (i in 0 until 12) {
                append(String.format("%02x", digest[i]))
            }
        }
    }
}

@Composable
fun AvatarImage(
    url: String,
    label: String,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    textSize: TextUnit = 18.sp,
    onMissingUrl: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(url) {
        if (url.isBlank()) {
            bitmap = null
            onMissingUrl?.invoke()
        } else {
            bitmap = AvatarCache.getOrFetch(context, url)
        }
    }

    val initial = remember(label) {
        label.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "W"
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = "Foto profil $label",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initial,
                fontWeight = FontWeight.SemiBold,
                fontSize = textSize,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
