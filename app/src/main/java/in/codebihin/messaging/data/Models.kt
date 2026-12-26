package `in`.codebihin.messaging.data

enum class AccountStatus(val raw: String) {
    PENDING_APPROVAL("PENDING_APPROVAL"),
    APPROVED("APPROVED"),
    REJECTED("REJECTED"),
    SUSPENDED("SUSPENDED"),
    BLOCKED("BLOCKED");

    companion object {
        fun from(value: String?): AccountStatus =
            entries.firstOrNull { it.raw.equals(value, ignoreCase = true) } ?: PENDING_APPROVAL
    }
}

enum class TicketStatus(val raw: String) {
    OPEN("OPEN"),
    IN_PROGRESS("IN_PROGRESS"),
    RESOLVED("RESOLVED"),
    CLOSED("CLOSED");

    companion object {
        fun from(value: String?): TicketStatus =
            entries.firstOrNull { it.raw.equals(value, ignoreCase = true) } ?: OPEN
    }
}

data class NotificationPreferences(
    val messages: Boolean = true,
    val support: Boolean = true,
    val accountStatus: Boolean = true
)

data class UserProfile(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val emailVerified: Boolean = false,
    val phoneE164Masked: String = "",
    val phonePacket: String = "",
    val phoneVerified: Boolean = false,
    val drivePhotoFileId: String = "",
    val accountStatus: AccountStatus = AccountStatus.PENDING_APPROVAL,
    val blockReason: String = "",
    val suspendReason: String = "",
    val rejectionReason: String = "",
    val forceLogout: Boolean = false,
    val disabled: Boolean = false,
    val online: Boolean = false,
    val createdAtMs: Long = 0L,
    val notificationPreferences: NotificationPreferences = NotificationPreferences()
)

data class SystemSettings(
    val requireApproval: Boolean = true,
    val registrationEnabled: Boolean = true,
    val messagingEnabled: Boolean = true,
    val maintenanceMode: Boolean = false
)

data class OwnerNotification(
    val id: String,
    val title: String,
    val body: String,
    val targetType: String = "ALL",
    val targetUid: String = "",
    val priority: String = "normal",
    val sentAtMs: Long = 0L
)

data class ConversationItem(
    val conversationId: String,
    val peerUid: String,
    val peerName: String,
    val peerPhotoDriveId: String = "",
    val peerOnline: Boolean = false,
    val peerLastSeenMs: Long = 0L,
    val lastMessagePreview: String = "",
    val lastSenderUid: String = "",
    val lastMessageAtMs: Long = 0L,
    val unreadCount: Int = 0,
    val restricted: Boolean = false,
    val restrictionReason: String = "",
    val blockedByMe: Boolean = false
)

data class DecryptedMessage(
    val messageId: String,
    val senderUid: String,
    val recipientUid: String,
    val text: String,
    val status: String, // SENT, DELIVERED, READ
    val createdAtMs: Long
)

data class DirectoryUser(
    val uid: String,
    val displayName: String,
    val drivePhotoFileId: String = "",
    val online: Boolean = false
)

data class BlockedUserRecord(
    val blockedUid: String,
    val blockedDisplayName: String,
    val reason: String = "",
    val createdAtMs: Long = 0L
)

data class SupportTicket(
    val ticketId: String,
    val uid: String,
    val userName: String,
    val userEmail: String,
    val subject: String,
    val message: String,
    val status: TicketStatus = TicketStatus.OPEN,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class TicketReply(
    val replyId: String,
    val senderUid: String,
    val senderRole: String, // USER or OWNER
    val senderName: String,
    val message: String,
    val createdAtMs: Long = 0L
)

data class DriveConnectionInfo(
    val connected: Boolean = false,
    val driveEmail: String = "",
    val scope: String = "drive.file"
)

data class BackupRecord(
    val backupId: String,
    val driveFileId: String,
    val sizeBytes: Long,
    val messageCount: Int,
    val encryptionMethod: String,
    val status: String,
    val createdAtMs: Long
)

sealed class AppDestination {
    data object Chats : AppDestination()
    data object Contacts : AppDestination()
    data object Notifications : AppDestination()
    data object Settings : AppDestination()
    data class Conversation(
        val conversationId: String,
        val peerUid: String,
        val peerName: String,
        val peerPhotoDriveId: String = ""
    ) : AppDestination()
    data object Profile : AppDestination()
    data object BlockedUsers : AppDestination()
    data object NotificationSettings : AppDestination()
    data object ChatBackup : AppDestination()
    data object ContactUs : AppDestination()
    data object SupportHistory : AppDestination()
    data class SupportThread(val ticket: SupportTicket) : AppDestination()
    data object PrivacyPolicy : AppDestination()
    data object About : AppDestination()
}
