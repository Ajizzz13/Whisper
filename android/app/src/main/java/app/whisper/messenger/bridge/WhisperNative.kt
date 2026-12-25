package app.whisper.messenger.bridge

import org.json.JSONArray
import org.json.JSONObject

interface WhisperCallback {
    fun onNativeEvent(json: String)
}

object WhisperNative {
    @Volatile
    private var libraryLoaded = false

    fun ensureLoaded(): Boolean {
        if (libraryLoaded) return true
        return try {
            System.loadLibrary("whisper_core")
            libraryLoaded = true
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun nativeInit(dataDir: String, callback: WhisperCallback): Boolean
    external fun nativeRequestPairCode(phoneNumber: String)
    external fun nativeSendText(chatJid: String, localId: String, text: String)
    external fun nativeMarkRead(chatJid: String, senderJid: String, messageIdsJson: String)
    external fun nativeLogout()
    external fun nativeShutdown()
    external fun nativeGetSelfInfo(): String
}

sealed interface WhisperEvent {
    data class Status(val state: String, val message: String) : WhisperEvent
    data class QrCode(val code: String, val timeoutSecs: Long) : WhisperEvent
    data class PairCode(val code: String, val timeoutSecs: Long) : WhisperEvent
    data class PairCodeError(val error: String) : WhisperEvent
    data class PairSuccess(val id: String, val lid: String) : WhisperEvent
    data class Connected(val pn: String?, val lid: String?, val pushName: String) : WhisperEvent
    data class LoggedOut(val reason: String) : WhisperEvent
    data class Message(
        val id: String,
        val chatJid: String,
        val senderJid: String,
        val isFromMe: Boolean,
        val isGroup: Boolean,
        val pushName: String,
        val timestampMs: Long,
        val body: String,
        val kind: String
    ) : WhisperEvent
    data class SendOk(val localId: String, val messageId: String, val chatJid: String) : WhisperEvent
    data class SendError(val localId: String, val chatJid: String, val error: String) : WhisperEvent
    data class Receipt(val chatJid: String, val status: String, val messageIds: List<String>) : WhisperEvent
    data class Presence(val chatJid: String, val senderJid: String, val activity: String) : WhisperEvent
    data object HistorySync : WhisperEvent
    data class Error(val message: String) : WhisperEvent
}

fun parseWhisperEvent(raw: String): WhisperEvent? {
    val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    return when (obj.optString("type")) {
        "status" -> WhisperEvent.Status(
            state = obj.optString("state"),
            message = obj.optString("message")
        )
        "qr" -> WhisperEvent.QrCode(
            code = obj.optString("code"),
            timeoutSecs = obj.optLong("timeoutSecs", 20L)
        )
        "pair_code" -> WhisperEvent.PairCode(
            code = obj.optString("code"),
            timeoutSecs = obj.optLong("timeoutSecs", 160L)
        )
        "pair_code_error" -> WhisperEvent.PairCodeError(
            error = obj.optString("error")
        )
        "pair_success" -> WhisperEvent.PairSuccess(
            id = obj.optString("id"),
            lid = obj.optString("lid")
        )
        "connected" -> WhisperEvent.Connected(
            pn = obj.optString("pn").takeIf { it.isNotEmpty() && it != "null" },
            lid = obj.optString("lid").takeIf { it.isNotEmpty() && it != "null" },
            pushName = obj.optString("pushName")
        )
        "logged_out" -> WhisperEvent.LoggedOut(
            reason = obj.optString("reason")
        )
        "message" -> WhisperEvent.Message(
            id = obj.optString("id"),
            chatJid = obj.optString("chatJid"),
            senderJid = obj.optString("senderJid"),
            isFromMe = obj.optBoolean("isFromMe"),
            isGroup = obj.optBoolean("isGroup"),
            pushName = obj.optString("pushName"),
            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
            body = obj.optString("body"),
            kind = obj.optString("kind", "text")
        )
        "send_ok" -> WhisperEvent.SendOk(
            localId = obj.optString("localId"),
            messageId = obj.optString("messageId"),
            chatJid = obj.optString("chatJid")
        )
        "send_error" -> WhisperEvent.SendError(
            localId = obj.optString("localId"),
            chatJid = obj.optString("chatJid"),
            error = obj.optString("error")
        )
        "receipt" -> {
            val arr = obj.optJSONArray("messageIds") ?: JSONArray()
            val ids = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    add(arr.optString(i))
                }
            }
            WhisperEvent.Receipt(
                chatJid = obj.optString("chatJid"),
                status = obj.optString("status"),
                messageIds = ids
            )
        }
        "presence" -> WhisperEvent.Presence(
            chatJid = obj.optString("chatJid"),
            senderJid = obj.optString("senderJid"),
            activity = obj.optString("activity")
        )
        "history_sync" -> WhisperEvent.HistorySync
        "error" -> WhisperEvent.Error(obj.optString("message"))
        else -> null
    }
}

fun formatJidLabel(jid: String): String {
    val user = jid.substringBefore("@")
    val server = jid.substringAfter("@", "")
    return when {
        server == "g.us" -> "Grup $user"
        user.all { it.isDigit() } && user.isNotEmpty() -> "+$user"
        else -> user.ifEmpty { jid }
    }
}

fun phoneToJid(input: String): String? {
    val digits = input.filter { it.isDigit() }
    if (digits.length < 7) return null
    val normalized = if (digits.startsWith("0")) "62${digits.drop(1)}" else digits
    return "$normalized@s.whatsapp.net"
}
