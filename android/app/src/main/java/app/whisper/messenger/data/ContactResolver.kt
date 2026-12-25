package app.whisper.messenger.data

import app.whisper.messenger.bridge.bareJid
import app.whisper.messenger.bridge.formatJidLabel

object ContactResolver {
    fun resolvePnJid(rawJid: String, lidToPn: Map<String, String>): String {
        val clean = bareJid(rawJid)
        if (clean.endsWith("@lid")) {
            return lidToPn[clean] ?: clean
        }
        return clean
    }

    fun resolveContact(
        rawJid: String,
        contactsByJid: Map<String, ContactEntity>,
        lidToPn: Map<String, String>
    ): ContactEntity? {
        val clean = bareJid(rawJid)
        val pnJid = lidToPn[clean]
        if (pnJid != null) {
            val pnContact = contactsByJid[pnJid]
            if (pnContact != null && pnContact.name.isNotBlank()) return pnContact
        }
        val direct = contactsByJid[clean]
        if (direct != null && direct.name.isNotBlank()) return direct
        if (pnJid != null) {
            val pnContact = contactsByJid[pnJid]
            if (pnContact != null && pnContact.pushName.isNotBlank()) return pnContact
        }
        if (direct != null && direct.pushName.isNotBlank()) return direct
        return pnJid?.let { contactsByJid[it] } ?: direct
    }

    fun resolveDisplayName(
        rawJid: String,
        fallbackPushName: String,
        contactsByJid: Map<String, ContactEntity>,
        lidToPn: Map<String, String>
    ): String {
        val clean = bareJid(rawJid)
        val contact = resolveContact(clean, contactsByJid, lidToPn)
        if (contact != null && contact.name.isNotBlank()) return contact.name
        if (fallbackPushName.isNotBlank()) return fallbackPushName
        if (contact != null && contact.pushName.isNotBlank()) return contact.pushName
        val pnJid = resolvePnJid(clean, lidToPn)
        return formatJidLabel(pnJid)
    }

    fun resolveAvatarUrl(
        rawJid: String,
        chatAvatarUrl: String,
        contactsByJid: Map<String, ContactEntity>,
        lidToPn: Map<String, String>
    ): String {
        if (chatAvatarUrl.isNotBlank()) return chatAvatarUrl
        val clean = bareJid(rawJid)
        val pnJid = lidToPn[clean]
        if (pnJid != null) {
            val pnAvatar = contactsByJid[pnJid]?.avatarUrl.orEmpty()
            if (pnAvatar.isNotBlank()) return pnAvatar
        }
        return contactsByJid[clean]?.avatarUrl.orEmpty()
    }

    fun isFallbackLabel(displayName: String, jid: String): Boolean {
        val trimmed = displayName.trim()
        if (trimmed.isBlank()) return true
        val clean = bareJid(jid)
        val user = clean.substringBefore("@")
        if (trimmed == jid || trimmed == clean || trimmed == user) return true
        if (trimmed == "Kontak WhatsApp") return true
        if (trimmed.startsWith("Grup ") || trimmed.startsWith("Saluran ")) return true
        if (trimmed.startsWith("+") && trimmed.drop(1).all { it.isDigit() }) return true
        if (trimmed.all { it.isDigit() } && trimmed.length >= 7) return true
        return false
    }

    fun formatPresenceLabel(
        presence: app.whisper.messenger.service.ChatPresenceInfo?,
        isGroupLike: Boolean,
        contactsByJid: Map<String, ContactEntity>,
        lidToPn: Map<String, String>
    ): String? {
        if (presence == null) return null
        val verb = when (presence.activity) {
            "typing" -> "sedang mengetik..."
            "recording" -> "merekam pesan suara..."
            else -> return null
        }
        if (!isGroupLike || presence.senderJid.isBlank() || presence.senderJid.endsWith("@g.us")) {
            return verb
        }
        val name = resolveDisplayName(
            rawJid = presence.senderJid,
            fallbackPushName = "",
            contactsByJid = contactsByJid,
            lidToPn = lidToPn
        )
        return if (name.isNotBlank() && name != "Kontak WhatsApp") {
            "$name $verb"
        } else {
            verb
        }
    }
}
