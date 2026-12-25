package app.whisper.messenger

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import app.whisper.messenger.data.ThemePreferences
import app.whisper.messenger.data.WhisperDatabase

class WhisperApp : Application() {
    lateinit var database: WhisperDatabase
        private set
    lateinit var themePreferences: ThemePreferences
        private set

    override fun onCreate() {
        super.onCreate()
        database = WhisperDatabase.getInstance(this)
        themePreferences = ThemePreferences(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_SYNC) }
        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            getString(R.string.notification_channel_messages),
            NotificationManager.IMPORTANCE_HIGH
        )
        manager.createNotificationChannel(msgChannel)
    }

    companion object {
        private const val LEGACY_CHANNEL_SYNC = "whisper_sync"
        const val CHANNEL_MESSAGES = "whisper_messages"
    }
}
