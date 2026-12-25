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
        val syncChannel = NotificationChannel(
            CHANNEL_SYNC,
            getString(R.string.notification_channel_sync),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            getString(R.string.notification_channel_messages),
            NotificationManager.IMPORTANCE_HIGH
        )
        manager.createNotificationChannel(syncChannel)
        manager.createNotificationChannel(msgChannel)
    }

    companion object {
        const val CHANNEL_SYNC = "whisper_sync"
        const val CHANNEL_MESSAGES = "whisper_messages"
    }
}
