package app.whisper.messenger.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val sessionDb = File(context.filesDir, "wa_session/whatsapp.db")
        if (!sessionDb.exists()) return
        runCatching { WhisperService.start(context) }
    }
}
