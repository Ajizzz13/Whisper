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
    external fun nativeSyncMetadata()
    external fun nativeResolveLid(lid: String)
    external fun nativeFetchAvatar(jid: String, category: String, isCommunityParent: Boolean)
    external fun nativeDownloadMedia(messageId: String, metaJson: String, destPath: String, isStory: Boolean)
    external fun nativeSendMedia(
        chatJid: String,
        localId: String,
        kind: String,
        filePath: String,
        mimeType: String,
        fileName: String,
        caption: String,
        thumbPath: String,
        durationSecs: Int
    )
    external fun nativeSendStatusText(localId: String, text: String, bgArgb: Int, recipientsJson: String)
    external fun nativeRequestPairCode(phoneNumber: String)
    external fun nativeSendText(
        chatJid: String,
        localId: String,
        text: String,
        quotedId: String,
        quotedSender: String,
        quotedText: String,
        mentionedJidsJson: String
    )
    external fun nativeMarkRead(chatJid: String, senderJid: String, messageIdsJson: String)
    external fun nativeLogout()
    external fun nativeShutdown()
    external fun nativeGetSelfInfo(): String
}

data class GroupMetaItem(
    val jid: String,
    val name: String,
    val category: String,
    val isCommunityParent: Boolean,
    val parentJid: String,
    val isAnnouncement: Boolean,
    val participantCount: Int
)

data class ChannelMetaItem(
    val jid: String,
    val name: String,
    val description: String,
    val avatarUrl: String,
    val subscriberCount: Long
)

data class ChatMetaItem(
    val jid: String,
    val name: String,
    val category: String,
    val isCommunityParent: Boolean,
    val parentJid: String,
    val isAnnouncement: Boolean,
    val lastMsgAt: Long,
    val unreadCount: Int
)

data class ContactMetaItem(
    val jid: String,
    val name: String,
    val pushName: String
)

data class LidPnItem(
    val lid: String,
    val pn: String
)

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
        val category: String,
        val senderJid: String,
        val senderPn: String,
        val isFromMe: Boolean,
        val isGroup: Boolean,
        val pushName: String,
        val timestampMs: Long,
        val body: String,
        val kind: String,
        val mediaMeta: String,
        val quotedId: String = "",
        val quotedSenderJid: String = "",
        val quotedBody: String = "",
        val mentionedJidsJson: String = ""
    ) : WhisperEvent
    data class Story(
        val id: String,
        val senderJid: String,
        val senderPn: String,
        val isFromMe: Boolean,
        val pushName: String,
        val timestampMs: Long,
        val body: String,
        val kind: String,
        val mediaMeta: String,
        val bgArgb: Int
    ) : WhisperEvent
    data class SendOk(val localId: String, val messageId: String, val chatJid: String) : WhisperEvent
    data class SendError(val localId: String, val chatJid: String, val error: String) : WhisperEvent
    data class StatusSendOk(val localId: String, val messageId: String) : WhisperEvent
    data class StatusSendError(val localId: String, val error: String) : WhisperEvent
    data class MediaReady(val messageId: String, val path: String, val isStory: Boolean) : WhisperEvent
    data class MediaError(val messageId: String, val error: String, val isStory: Boolean) : WhisperEvent
    data class Receipt(val chatJid: String, val status: String, val messageIds: List<String>) : WhisperEvent
    data class Presence(val chatJid: String, val senderJid: String, val activity: String) : WhisperEvent
    data class GroupsMeta(val items: List<GroupMetaItem>) : WhisperEvent
    data class ChannelsMeta(val items: List<ChannelMetaItem>) : WhisperEvent
    data class ChatsMeta(val items: List<ChatMetaItem>) : WhisperEvent
    data class ContactsMeta(val items: List<ContactMetaItem>) : WhisperEvent
    data class LidPnMap(val items: List<LidPnItem>) : WhisperEvent
    data class Avatar(val jid: String, val url: String) : WhisperEvent
    data object HistorySync : WhisperEvent
    data class Error(val message: String) : WhisperEvent
}

fun bareJid(raw: String): String {
    val trimmed = raw.trim()
    val server = trimmed.substringAfter("@", "")
    val user = trimmed.substringBefore("@").substringBefore(":")
    return if (server.isEmpty()) user else "$user@$server"
}

fun classifyJid(jid: String): String {
    return when {
        jid.endsWith("@newsletter") -> "channel"
        jid.endsWith("@g.us") -> "group"
        else -> "direct"
    }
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
        "message" -> {
            val chatJid = bareJid(obj.optString("chatJid"))
            val category = obj.optString("category").ifBlank { classifyJid(chatJid) }
            WhisperEvent.Message(
                id = obj.optString("id"),
                chatJid = chatJid,
                category = category,
                senderJid = bareJid(obj.optString("senderJid")),
                senderPn = bareJid(obj.optString("senderPn")),
                isFromMe = obj.optBoolean("isFromMe"),
                isGroup = obj.optBoolean("isGroup"),
                pushName = obj.optString("pushName"),
                timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                body = obj.optString("body"),
                kind = obj.optString("kind", "text"),
                mediaMeta = obj.optString("mediaMeta"),
                quotedId = obj.optString("quotedId"),
                quotedSenderJid = bareJid(obj.optString("quotedSenderJid")),
                quotedBody = obj.optString("quotedBody"),
                mentionedJidsJson = obj.optJSONArray("mentionedJids")?.toString().orEmpty()
            )
        }
        "story" -> WhisperEvent.Story(
            id = obj.optString("id"),
            senderJid = bareJid(obj.optString("senderJid")),
            senderPn = bareJid(obj.optString("senderPn")),
            isFromMe = obj.optBoolean("isFromMe"),
            pushName = obj.optString("pushName"),
            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
            body = obj.optString("body"),
            kind = obj.optString("kind", "text"),
            mediaMeta = obj.optString("mediaMeta"),
            bgArgb = obj.optLong("bgArgb", 0L).toInt()
        )
        "send_ok" -> WhisperEvent.SendOk(
            localId = obj.optString("localId"),
            messageId = obj.optString("messageId"),
            chatJid = bareJid(obj.optString("chatJid"))
        )
        "send_error" -> WhisperEvent.SendError(
            localId = obj.optString("localId"),
            chatJid = bareJid(obj.optString("chatJid")),
            error = obj.optString("error")
        )
        "status_send_ok" -> WhisperEvent.StatusSendOk(
            localId = obj.optString("localId"),
            messageId = obj.optString("messageId")
        )
        "status_send_error" -> WhisperEvent.StatusSendError(
            localId = obj.optString("localId"),
            error = obj.optString("error")
        )
        "media_ready" -> WhisperEvent.MediaReady(
            messageId = obj.optString("messageId"),
            path = obj.optString("path"),
            isStory = obj.optBoolean("isStory", false)
        )
        "media_error" -> WhisperEvent.MediaError(
            messageId = obj.optString("messageId"),
            error = obj.optString("error"),
            isStory = obj.optBoolean("isStory", false)
        )
        "receipt" -> {
            val arr = obj.optJSONArray("messageIds") ?: JSONArray()
            val ids = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    add(arr.optString(i))
                }
            }
            WhisperEvent.Receipt(
                chatJid = bareJid(obj.optString("chatJid")),
                status = obj.optString("status"),
                messageIds = ids
            )
        }
        "presence" -> WhisperEvent.Presence(
            chatJid = bareJid(obj.optString("chatJid")),
            senderJid = bareJid(obj.optString("senderJid")),
            activity = obj.optString("activity")
        )
        "groups_meta" -> {
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val items = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val jid = bareJid(item.optString("jid"))
                    if (jid.isBlank()) continue
                    add(
                        GroupMetaItem(
                            jid = jid,
                            name = item.optString("name"),
                            category = item.optString("category", "group"),
                            isCommunityParent = item.optBoolean("isCommunityParent", false),
                            parentJid = bareJid(item.optString("parentJid")),
                            isAnnouncement = item.optBoolean("isAnnouncement", false),
                            participantCount = item.optInt("participantCount", 0)
                        )
                    )
                }
            }
            WhisperEvent.GroupsMeta(items)
        }
        "channels_meta" -> {
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val items = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val jid = bareJid(item.optString("jid"))
                    if (jid.isBlank()) continue
                    add(
                        ChannelMetaItem(
                            jid = jid,
                            name = item.optString("name"),
                            description = item.optString("description"),
                            avatarUrl = item.optString("avatarUrl"),
                            subscriberCount = item.optLong("subscriberCount", 0L)
                        )
                    )
                }
            }
            WhisperEvent.ChannelsMeta(items)
        }
        "chats_meta" -> {
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val items = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val jid = bareJid(item.optString("jid"))
                    if (jid.isBlank()) continue
                    add(
                        ChatMetaItem(
                            jid = jid,
                            name = item.optString("name"),
                            category = item.optString("category").ifBlank { classifyJid(jid) },
                            isCommunityParent = item.optBoolean("isCommunityParent", false),
                            parentJid = bareJid(item.optString("parentJid")),
                            isAnnouncement = item.optBoolean("isAnnouncement", false),
                            lastMsgAt = item.optLong("lastMsgAt", 0L),
                            unreadCount = item.optInt("unreadCount", 0)
                        )
                    )
                }
            }
            WhisperEvent.ChatsMeta(items)
        }
        "contacts_meta" -> {
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val items = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val jid = bareJid(item.optString("jid"))
                    if (jid.isBlank()) continue
                    add(
                        ContactMetaItem(
                            jid = jid,
                            name = item.optString("name"),
                            pushName = item.optString("pushName")
                        )
                    )
                }
            }
            WhisperEvent.ContactsMeta(items)
        }
        "lid_pn_map" -> {
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val items = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val lid = bareJid(item.optString("lid"))
                    val pn = bareJid(item.optString("pn"))
                    if (lid.isNotBlank() && pn.isNotBlank() && lid.endsWith("@lid")) {
                        add(LidPnItem(lid = lid, pn = pn))
                    }
                }
            }
            WhisperEvent.LidPnMap(items)
        }
        "avatar" -> {
            val jid = bareJid(obj.optString("jid"))
            val url = obj.optString("url")
            if (jid.isBlank() || url.isBlank()) null else WhisperEvent.Avatar(jid, url)
        }
        "history_sync" -> WhisperEvent.HistorySync
        "error" -> WhisperEvent.Error(obj.optString("message"))
        else -> null
    }
}

fun formatJidLabel(jid: String): String {
    val clean = bareJid(jid)
    val user = clean.substringBefore("@")
    val server = clean.substringAfter("@", "")
    return when {
        server == "newsletter" -> "Saluran $user"
        server == "g.us" -> "Grup $user"
        server == "lid" -> "Kontak WhatsApp"
        user.all { it.isDigit() } && user.isNotEmpty() -> "+$user"
        else -> user.ifEmpty { clean }
    }
}

fun phoneToJid(input: String): String? {
    val digits = input.filter { it.isDigit() }
    if (digits.length < 7) return null
    val normalized = when {
        digits.startsWith("00") -> digits.drop(2)
        digits.startsWith("0") -> "62${digits.drop(1)}"
        else -> digits
    }
    return "$normalized@s.whatsapp.net"
}
