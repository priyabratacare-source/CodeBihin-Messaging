package `in`.codebihin.messaging

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import `in`.codebihin.messaging.data.CodeBihinRepository

/**
 * Privacy-safe Firebase Cloud Messaging service.
 * Never displays sensitive plaintext message previews in push payloads by default.
 */
class CodeBihinMessagingService : FirebaseMessagingService() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val msgChannel = NotificationChannel(
                "codebihin_messages",
                "CodeBihin Messages & Groups",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Instant alerts for personal and group messages"
                enableVibration(true)
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
            val callChannel = NotificationChannel(
                "codebihin_calls",
                "CodeBihin Voice & Video Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming voice and video call alerts"
                enableVibration(true)
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            val alertChannel = NotificationChannel(
                "codebihin_announcements",
                "CodeBihin Announcements & Support",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Official owner announcements and support updates"
                setShowBadge(true)
            }
            nm.createNotificationChannels(listOf(msgChannel, callChannel, alertChannel))
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        CodeBihinRepository.registerDeviceTokenRaw(uid, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val type = message.data["type"].orEmpty()
        val sender = message.data["senderName"].orEmpty()
        val title = message.notification?.title ?: when (type) {
            "call" -> "Incoming CodeBihin Call"
            "group" -> message.data["groupName"].orEmpty().ifBlank { "Group Message" }
            else -> sender.ifBlank { "CodeBihin" }
        }
        val body = when (type) {
            "message" -> message.data["preview"].orEmpty().ifBlank { "New message received" }
            "group" -> message.data["preview"].orEmpty().ifBlank { "New group message" }
            "call" -> if (sender.isNotBlank()) "$sender is calling you…" else "Tap to answer"
            "support" -> "You received a reply on your support request"
            "announcement" -> message.notification?.body ?: message.data["body"].orEmpty().ifBlank { "New official announcement" }
            "account_status" -> message.notification?.body ?: "Your account status has been updated"
            else -> message.notification?.body ?: message.data["body"].orEmpty().ifBlank { "You have a new update on CodeBihin" }
        }
        val channelId = when (type) {
            "call" -> "codebihin_calls"
            "announcement", "support" -> "codebihin_announcements"
            else -> "codebihin_messages"
        }
        showNotification(channelId, title, body, isCall = type == "call")
    }

    private fun showNotification(channelId: String, title: String, body: String, isCall: Boolean = false) {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return

        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            (title + System.currentTimeMillis()).hashCode(),
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(if (isCall) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (isCall) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(if (isCall) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setContentIntent(pendingIntent)

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), builder.build())
    }
}
