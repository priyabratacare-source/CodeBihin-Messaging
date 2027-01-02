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
    val photoUrl: String = "",
    val accountStatus: AccountStatus = AccountStatus.PENDING_APPROVAL,
    val blockReason: String = "",
    val suspendReason: String = "",
    val rejectionReason: String = "",
    val forceLogout: Boolean = false,
    val disabled: Boolean = false,
    val online: Boolean = false,
    val verified: Boolean = false,
    val verifiedReason: String = "",
    val verifiedAtMs: Long = 0L,
    val createdAtMs: Long = 0L,
    val notificationPreferences: NotificationPreferences = NotificationPreferences()
)

data class SystemSettings(
    val requireApproval: Boolean = true,
    val registrationEnabled: Boolean = true,
    val messagingEnabled: Boolean = true,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly.",
    val appNotice: String = "",
    val callingEnabled: Boolean = true,
    val liveLocationEnabled: Boolean = true,
    val mediaSharingEnabled: Boolean = true,
    val primaryColorHex: String = "#1565D8",
    val minAppVersionCode: Int = 1,
    val screenshotProtection: Boolean = false,
    val internalLocationTracking: Boolean = false,
    val walkieEnabled: Boolean = true,
    val aboutText: String = "",
    val privacyPolicyText: String = "",
    val contactEmail: String = "",
    val appWebsiteUrl: String = ""
)

data class OwnerNotification(
    val id: String,
    val title: String,
    val body: String,
    val targetType: String = "ALL",
    val targetUid: String = "",
    val priority: String = "normal",
    val sentAtMs: Long = 0L,
    val kind: String = "ALERT",
    val releaseVersion: String = "",
    val changesCount: Int = 0,
    val apkUrl: String = "",
    val apkVersionCode: Int = 0
)

data class ConversationItem(
    val conversationId: String,
    val peerUid: String,
    val peerName: String,
    val peerPhotoDriveId: String = "",
    val peerPhotoUrl: String = "",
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
    val createdAtMs: Long,
    val messageType: String = "TEXT", // TEXT, IMAGE, FILE, LOCATION, STICKER
    val mediaUrl: String = "",
    val mediaName: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isLiveLocation: Boolean = false
)

data class DirectoryUser(
    val uid: String,
    val displayName: String,
    val drivePhotoFileId: String = "",
    val photoUrl: String = "",
    val online: Boolean = false,
    val verified: Boolean = false,
    val verifiedReason: String = "",
    val verifiedAtMs: Long = 0L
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
    val driveEmail: String = "",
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
    data object CallSettings : AppDestination()
    data class ActiveCall(
        val callId: String,
        val peerUid: String,
        val peerName: String,
        val isVideo: Boolean,
        val isIncoming: Boolean = false
    ) : AppDestination()
    data object CreateGroup : AppDestination()
    data class GroupChat(val groupId: String, val groupName: String) : AppDestination()
    data class GroupInfo(val groupId: String) : AppDestination()
    data class DynamicPage(val screenId: String) : AppDestination()
    data object Status : AppDestination()
    data object WalkieTalkie : AppDestination()
    data object OwnerControl : AppDestination()
    data object SharedLocations : AppDestination()
}

// --- WhatsApp-Style Group Messaging Models ---

enum class GroupRole(val raw: String) {
    OWNER("OWNER"),
    ADMIN("ADMIN"),
    MODERATOR("MODERATOR"),
    MEMBER("MEMBER"),
    RESTRICTED("RESTRICTED");

    companion object {
        fun from(value: String?): GroupRole =
            entries.firstOrNull { it.raw.equals(value, ignoreCase = true) } ?: MEMBER
    }
}

data class GroupItem(
    val groupId: String = "",
    val name: String = "",
    val description: String = "",
    val photoUrl: String = "",
    val ownerId: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val privacy: String = "PRIVATE", // PRIVATE or PUBLIC
    val memberCount: Int = 1,
    val memberIds: List<String> = emptyList(),
    val messagePermission: String = "EVERYONE", // EVERYONE, ADMINS_ONLY, ADMINS_AND_MODS
    val infoPermission: String = "ADMINS_ONLY", // EVERYONE, ADMINS_ONLY
    val inviteLinkEnabled: Boolean = true,
    val requireJoinApproval: Boolean = false,
    val lastMessagePreview: String = "",
    val lastMessageAtMs: Long = 0L,
    val lastSenderName: String = "",
    val pinnedMessageId: String = "",
    val communityId: String = "" // Future-ready Communities link
)

data class GroupMember(
    val userId: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val role: GroupRole = GroupRole.MEMBER,
    val status: String = "ACTIVE",
    val joinedAtMs: Long = 0L,
    val muted: Boolean = false,
    val restricted: Boolean = false
)

data class GroupMessage(
    val messageId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val messageType: String = "TEXT", // TEXT, IMAGE, FILE, LOCATION, POLL, EVENT, ANNOUNCEMENT, SYSTEM
    val text: String = "",
    val mediaUrl: String = "",
    val replyToId: String = "",
    val replyToText: String = "",
    val reactions: Map<String, String> = emptyMap(), // uid -> emoji
    val mentions: List<String> = emptyList(),
    val pinned: Boolean = false,
    val edited: Boolean = false,
    val deletedForEveryone: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val status: String = "SENT",
    val createdAtMs: Long = 0L
)

data class GroupPollOption(
    val id: String = "",
    val text: String = "",
    val voterIds: List<String> = emptyList()
)

data class GroupPoll(
    val pollId: String = "",
    val question: String = "",
    val options: List<GroupPollOption> = emptyList(),
    val allowMultiple: Boolean = false,
    val anonymous: Boolean = false,
    val closed: Boolean = false,
    val createdBy: String = "",
    val createdAtMs: Long = 0L
)

data class GroupEvent(
    val eventId: String = "",
    val title: String = "",
    val description: String = "",
    val location: String = "",
    val eventTimeMs: Long = 0L,
    val goingIds: List<String> = emptyList(),
    val maybeIds: List<String> = emptyList(),
    val notGoingIds: List<String> = emptyList(),
    val cancelled: Boolean = false,
    val createdBy: String = "",
    val createdAtMs: Long = 0L
)

data class GroupAnnouncement(
    val announcementId: String = "",
    val title: String = "",
    val body: String = "",
    val pinned: Boolean = false,
    val createdBy: String = "",
    val createdAtMs: Long = 0L
)

data class GroupInvite(
    val inviteId: String = "",
    val token: String = "",
    val active: Boolean = true,
    val maxUses: Int = 0,
    val useCount: Int = 0,
    val expiresAtMs: Long = 0L,
    val createdBy: String = ""
)

data class GroupJoinRequest(
    val requestId: String = "",
    val userId: String = "",
    val displayName: String = "",
    val status: String = "PENDING", // PENDING, APPROVED, REJECTED
    val createdAtMs: Long = 0L
)

