package app.whisper.messenger.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

data class StickerMeta(
    val packId: String = "",
    val packName: String = "",
    val author: String = "",
    val emojis: List<String> = emptyList()
) {
    val emojiSummary: String
        get() = emojis.filter { it.isNotBlank() }.joinToString(" ")
}

/**
 * Pure-Kotlin reader and writer for WhatsApp WebP sticker EXIF metadata chunks.
 * WhatsApp embeds a TIFF header followed by UTF-8 JSON inside the RIFF `EXIF` chunk.
 */
object StickerMetadata {
    private val TIFF_EXIF_HEADER = byteArrayOf(
        0x49, 0x49, 0x2A, 0x00,
        0x08, 0x00, 0x00, 0x00,
        0x01, 0x00,
        0x41, 0x57,
        0x07, 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x16, 0x00, 0x00, 0x00
    )

    fun readFromFile(filePath: String): StickerMeta {
        if (filePath.isBlank()) return StickerMeta()
        val file = File(filePath)
        if (!file.exists() || file.length() < 20L || file.length() > 4L * 1024L * 1024L) {
            return StickerMeta()
        }
        return runCatching {
            val bytes = file.readBytes()
            parseFromWebpBytes(bytes)
        }.getOrDefault(StickerMeta())
    }

    fun parseFromWebpBytes(bytes: ByteArray): StickerMeta {
        if (bytes.size < 16) return StickerMeta()
        if (!matchesAscii(bytes, 0, "RIFF") || !matchesAscii(bytes, 8, "WEBP")) {
            return StickerMeta()
        }
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val chunkSize = readLeInt(bytes, offset + 4)
            if (chunkSize < 0 || offset + 8 + chunkSize > bytes.size) break
            if (matchesAscii(bytes, offset, "EXIF")) {
                val payloadStart = offset + 8
                val payloadEnd = payloadStart + chunkSize
                val jsonText = extractJsonObject(bytes, payloadStart, payloadEnd)
                if (jsonText != null) {
                    return parseJsonMeta(jsonText)
                }
            }
            val padded = chunkSize + (chunkSize and 1)
            offset += 8 + padded
        }
        return StickerMeta()
    }

    fun injectExifChunk(webpBytes: ByteArray, meta: StickerMeta): ByteArray {
        if (webpBytes.size < 16 || !matchesAscii(webpBytes, 0, "RIFF") || !matchesAscii(webpBytes, 8, "WEBP")) {
            return webpBytes
        }
        val jsonObj = JSONObject().apply {
            put("sticker-pack-id", meta.packId.ifBlank { "whisper-${UUID.randomUUID()}" })
            put("sticker-pack-name", meta.packName.ifBlank { "Whisper Stiker" })
            put("sticker-pack-publisher", meta.author.ifBlank { "Whisper" })
            val arr = JSONArray()
            meta.emojis.filter { it.isNotBlank() }.forEach { arr.put(it) }
            put("emojis", arr)
        }
        val jsonBytes = jsonObj.toString().toByteArray(Charsets.UTF_8)
        val exifPayload = TIFF_EXIF_HEADER.copyOf()
        writeLeInt(exifPayload, 14, jsonBytes.size)
        val fullExif = ByteArray(exifPayload.size + jsonBytes.size)
        System.arraycopy(exifPayload, 0, fullExif, 0, exifPayload.size)
        System.arraycopy(jsonBytes, 0, fullExif, exifPayload.size, jsonBytes.size)

        val chunks = ArrayList<Pair<String, ByteArray>>()
        var offset = 12
        var width = 512
        var height = 512
        var hasVp8x = false
        var hasAlpha = false
        var hasAnim = false

        while (offset + 8 <= webpBytes.size) {
            val tag = String(webpBytes, offset, 4, Charsets.US_ASCII)
            val size = readLeInt(webpBytes, offset + 4)
            if (size < 0 || offset + 8 + size > webpBytes.size) break
            val data = webpBytes.copyOfRange(offset + 8, offset + 8 + size)
            when (tag) {
                "EXIF" -> { /* replace with fresh EXIF */ }
                "VP8X" -> {
                    hasVp8x = true
                    if (data.size >= 10) {
                        data[0] = (data[0].toInt() or 0x04).toByte() // EXIF bit
                    }
                    chunks.add(tag to data)
                }
                "ALPH" -> {
                    hasAlpha = true
                    chunks.add(tag to data)
                }
                "ANIM" -> {
                    hasAnim = true
                    chunks.add(tag to data)
                }
                "VP8L" -> {
                    if (data.size >= 5 && data[0].toInt() == 0x2F) {
                        val b1 = data[1].toInt() and 0xFF
                        val b2 = data[2].toInt() and 0xFF
                        val b3 = data[3].toInt() and 0xFF
                        val b4 = data[4].toInt() and 0xFF
                        width = 1 + (b1 or ((b2 and 0x3F) shl 8))
                        height = 1 + (((b2 and 0xC0) shr 6) or (b3 shl 2) or ((b4 and 0x0F) shl 10))
                        hasAlpha = hasAlpha || ((b4 and 0x10) != 0)
                    }
                    chunks.add(tag to data)
                }
                "VP8 " -> {
                    if (data.size >= 10) {
                        val wRaw = (data[6].toInt() and 0xFF) or ((data[7].toInt() and 0xFF) shl 8)
                        val hRaw = (data[8].toInt() and 0xFF) or ((data[9].toInt() and 0xFF) shl 8)
                        width = (wRaw and 0x3FFF).coerceAtLeast(1)
                        height = (hRaw and 0x3FFF).coerceAtLeast(1)
                    }
                    chunks.add(tag to data)
                }
                else -> chunks.add(tag to data)
            }
            offset += 8 + size + (size and 1)
        }

        if (!hasVp8x) {
            val vp8x = ByteArray(10)
            var flags = 0x04 // EXIF
            if (hasAlpha) flags = flags or 0x10
            if (hasAnim) flags = flags or 0x02
            vp8x[0] = flags.toByte()
            writeLe24(vp8x, 4, (width - 1).coerceIn(0, 0xFFFFFF))
            writeLe24(vp8x, 7, (height - 1).coerceIn(0, 0xFFFFFF))
            chunks.add(0, "VP8X" to vp8x)
        }
        chunks.add("EXIF" to fullExif)

        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray(Charsets.US_ASCII))
        for ((tag, data) in chunks) {
            body.write(tag.toByteArray(Charsets.US_ASCII))
            val lenBuf = ByteArray(4)
            writeLeInt(lenBuf, 0, data.size)
            body.write(lenBuf)
            body.write(data)
            if ((data.size and 1) == 1) {
                body.write(0)
            }
        }
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream(bodyBytes.size + 8)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        val totalLen = ByteArray(4)
        writeLeInt(totalLen, 0, bodyBytes.size)
        out.write(totalLen)
        out.write(bodyBytes)
        return out.toByteArray()
    }

    private fun extractJsonObject(bytes: ByteArray, start: Int, end: Int): String? {
        var jsonStart = -1
        for (i in start until end) {
            if (bytes[i].toInt() == '{'.code) {
                jsonStart = i
                break
            }
        }
        if (jsonStart < 0) return null
        var jsonEnd = -1
        for (i in end - 1 downTo jsonStart) {
            if (bytes[i].toInt() == '}'.code) {
                jsonEnd = i + 1
                break
            }
        }
        if (jsonEnd <= jsonStart) return null
        return String(bytes, jsonStart, jsonEnd - jsonStart, Charsets.UTF_8)
    }

    private fun parseJsonMeta(jsonText: String): StickerMeta {
        return runCatching {
            val obj = JSONObject(jsonText)
            val emojisArr = obj.optJSONArray("emojis")
            val emojis = buildList {
                if (emojisArr != null) {
                    for (i in 0 until emojisArr.length()) {
                        val e = emojisArr.optString(i).trim()
                        if (e.isNotEmpty()) add(e)
                    }
                }
            }
            StickerMeta(
                packId = obj.optString("sticker-pack-id"),
                packName = obj.optString("sticker-pack-name"),
                author = obj.optString("sticker-pack-publisher"),
                emojis = emojis
            )
        }.getOrDefault(StickerMeta())
    }

    private fun matchesAscii(bytes: ByteArray, offset: Int, text: String): Boolean {
        if (offset + text.length > bytes.size) return false
        for (i in text.indices) {
            if (bytes[offset + i].toInt() != text[i].code) return false
        }
        return true
    }

    private fun readLeInt(bytes: ByteArray, offset: Int): Int {
        return ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun writeLeInt(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeLe24(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    }
}
