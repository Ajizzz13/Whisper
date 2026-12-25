package app.whisper.messenger.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream

data class PreparedOutgoingMedia(
    val filePath: String,
    val mimeType: String,
    val fileName: String,
    val thumbPath: String,
    val durationSecs: Int
)

object MediaFiles {
    fun mediaDir(context: Context): File = File(context.filesDir, "whisper_media").apply { mkdirs() }

    fun incomingTargetPath(context: Context, id: String, kind: String, mimeType: String, fileName: String): String {
        val safeId = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val extFromName = fileName.substringAfterLast('.', "").lowercase()
            .takeIf { it.isNotBlank() && it.length <= 6 && it.all { ch -> ch.isLetterOrDigit() } }
        val extFromMime = if (mimeType.isNotBlank()) {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType.substringBefore(';').trim())
        } else {
            null
        }
        val ext = extFromName ?: extFromMime ?: when (kind) {
            "image" -> "jpg"
            "video" -> "mp4"
            "sticker" -> "webp"
            "audio" -> "ogg"
            else -> "bin"
        }
        return File(mediaDir(context), "$safeId.$ext").absolutePath
    }

    fun prepareOutgoing(
        context: Context,
        uri: Uri,
        localId: String,
        kind: String
    ): PreparedOutgoingMedia? {
        val resolver = context.contentResolver
        val dir = mediaDir(context)
        val rawMime = resolver.getType(uri).orEmpty()
        val displayName = queryDisplayName(context, uri).ifBlank {
            when (kind) {
                "image" -> "foto.jpg"
                "video" -> "video.mp4"
                "sticker" -> "stiker.webp"
                "audio" -> "audio.m4a"
                else -> "dokumen"
            }
        }

        if (kind == "sticker") {
            val outFile = File(dir, "out-$localId.webp")
            val ok = convertUriToStickerWebp(context, uri, outFile)
            if (!ok) return null
            return PreparedOutgoingMedia(
                filePath = outFile.absolutePath,
                mimeType = "image/webp",
                fileName = "stiker.webp",
                thumbPath = "",
                durationSecs = 0
            )
        }

        val ext = displayName.substringAfterLast('.', "").lowercase()
            .takeIf { it.isNotBlank() && it.length <= 6 && it.all { ch -> ch.isLetterOrDigit() } }
            ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(rawMime.substringBefore(';').trim())
            ?: when (kind) {
                "image" -> "jpg"
                "video" -> "mp4"
                "audio" -> "m4a"
                else -> "bin"
            }
        val outFile = File(dir, "out-$localId.$ext")
        val copied = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } != null
        }.getOrDefault(false)
        if (!copied || !outFile.exists() || outFile.length() == 0L) return null

        val mime = rawMime.ifBlank {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (kind) {
                "image" -> "image/jpeg"
                "video" -> "video/mp4"
                "audio" -> "audio/mp4"
                else -> "application/octet-stream"
            }
        }

        var thumbPath = ""
        var durationSecs = 0
        if (kind == "image") {
            val thumb = File(dir, "thumb-$localId.jpg")
            if (writeJpegThumb(outFile, thumb)) {
                thumbPath = thumb.absolutePath
            }
        } else if (kind == "video") {
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(outFile.absolutePath)
                durationSecs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L).div(1000L).toInt()
                val frame = retriever.getFrameAtTime(0)
                if (frame != null) {
                    val thumb = File(dir, "thumb-$localId.jpg")
                    if (writeScaledJpeg(frame, thumb, 160)) {
                        thumbPath = thumb.absolutePath
                    }
                    frame.recycle()
                }
            }
            runCatching { retriever.release() }
        } else if (kind == "audio") {
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(outFile.absolutePath)
                durationSecs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L).div(1000L).toInt()
            }
            runCatching { retriever.release() }
        }

        return PreparedOutgoingMedia(
            filePath = outFile.absolutePath,
            mimeType = mime,
            fileName = displayName,
            thumbPath = thumbPath,
            durationSecs = durationSecs
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    @Suppress("DEPRECATION")
    private fun convertUriToStickerWebp(context: Context, uri: Uri, dest: File): Boolean {
        return runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeByteArray(
                raw,
                0,
                raw.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return false

            val maxSide = 512
            val scale = minOf(maxSide.toFloat() / decoded.width, maxSide.toFloat() / decoded.height, 1f)
            val w = (decoded.width * scale).toInt().coerceAtLeast(1)
            val h = (decoded.height * scale).toInt().coerceAtLeast(1)
            val scaled = if (w != decoded.width || h != decoded.height) {
                Bitmap.createScaledBitmap(decoded, w, h, true).also { decoded.recycle() }
            } else {
                decoded
            }
            FileOutputStream(dest).use { out ->
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                scaled.compress(format, 80, out)
            }
            scaled.recycle()
            dest.exists() && dest.length() > 0L
        }.getOrDefault(false)
    }

    private fun writeJpegThumb(src: File, dest: File): Boolean {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(src.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 320 || bounds.outHeight / sample > 320) {
                sample *= 2
            }
            val bmp = BitmapFactory.decodeFile(
                src.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return false
            val ok = writeScaledJpeg(bmp, dest, 160)
            bmp.recycle()
            ok
        }.getOrDefault(false)
    }

    private fun writeScaledJpeg(bmp: Bitmap, dest: File, maxSide: Int): Boolean {
        val scale = minOf(maxSide.toFloat() / bmp.width, maxSide.toFloat() / bmp.height, 1f)
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
        return runCatching {
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            }
            if (scaled !== bmp) scaled.recycle()
            dest.exists() && dest.length() > 0L
        }.getOrDefault(false)
    }

    fun stickersDir(context: Context): File = File(context.filesDir, "whisper_stickers").apply { mkdirs() }

    fun copyStickerToLibrary(context: Context, srcPath: String, id: String): String? {
        val src = File(srcPath)
        if (!src.exists() || src.length() == 0L) return null
        val safeId = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val dest = File(stickersDir(context), "fav-$safeId.webp")
        return runCatching {
            src.copyTo(dest, overwrite = true)
            dest.absolutePath
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    fun createCustomStickerWebp(
        context: Context,
        uri: Uri,
        stickerId: String,
        cropSquare: Boolean,
        meta: StickerMeta
    ): String? {
        return runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeByteArray(
                raw,
                0,
                raw.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null

            val targetSize = 512
            val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(canvasBmp)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)

            if (cropSquare) {
                val side = minOf(decoded.width, decoded.height)
                val sx = (decoded.width - side) / 2
                val sy = (decoded.height - side) / 2
                val srcRect = android.graphics.Rect(sx, sy, sx + side, sy + side)
                val dstRect = android.graphics.Rect(0, 0, targetSize, targetSize)
                canvas.drawBitmap(decoded, srcRect, dstRect, paint)
            } else {
                val scale = minOf(targetSize.toFloat() / decoded.width, targetSize.toFloat() / decoded.height)
                val dw = (decoded.width * scale).toInt().coerceAtLeast(1)
                val dh = (decoded.height * scale).toInt().coerceAtLeast(1)
                val dx = (targetSize - dw) / 2
                val dy = (targetSize - dh) / 2
                val dstRect = android.graphics.Rect(dx, dy, dx + dw, dy + dh)
                canvas.drawBitmap(decoded, null, dstRect, paint)
            }
            decoded.recycle()

            val baos = java.io.ByteArrayOutputStream()
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            canvasBmp.compress(format, 82, baos)
            canvasBmp.recycle()

            val withExif = StickerMetadata.injectExifChunk(baos.toByteArray(), meta)
            val safeId = stickerId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val dest = File(stickersDir(context), "custom-$safeId.webp")
            dest.writeBytes(withExif)
            if (dest.exists() && dest.length() > 0L) dest.absolutePath else null
        }.getOrNull()
    }
}
