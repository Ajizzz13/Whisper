package app.whisper.messenger.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import app.whisper.messenger.bridge.phoneToJid

object DeviceContactsLoader {
    fun hasPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun load(context: Context): List<ContactEntity> {
        if (!hasPermission(context)) return emptyList()
        val now = System.currentTimeMillis()
        val byJid = LinkedHashMap<String, ContactEntity>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val rawNumber = if (numberIndex >= 0) cursor.getString(numberIndex).orEmpty() else ""
                    val jid = phoneToJid(rawNumber) ?: continue
                    val displayName = if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty().trim() else ""
                    val phone = jid.substringBefore("@")
                    val existing = byJid[jid]
                    if (existing == null || (existing.name.isBlank() && displayName.isNotBlank())) {
                        byJid[jid] = ContactEntity(
                            jid = jid,
                            phone = phone,
                            name = displayName,
                            pushName = existing?.pushName.orEmpty(),
                            avatarUrl = existing?.avatarUrl.orEmpty(),
                            updatedAtMs = now
                        )
                    }
                }
            }
        }
        return byJid.values.toList()
    }
}
