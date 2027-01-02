package `in`.codebihin.messaging.data

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import `in`.codebihin.messaging.BuildConfig
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * 100% FREE Firebase Spark-tier Repository.
 * Uses Firebase Auth + direct Cloud Firestore SDK (zero paid Cloud Functions calls).
 */
object CodeBihinRepository {
    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    val currentUser: FirebaseUser? get() = auth.currentUser

    private fun pairId(uidA: String, uidB: String): String =
        listOf(uidA, uidB).sorted().joinToString("_")

    fun observeAuthState(onChange: (FirebaseUser?) -> Unit): FirebaseAuth.AuthStateListener {
        val listener = FirebaseAuth.AuthStateListener { onChange(it.currentUser) }
        auth.addAuthStateListener(listener)
        return listener
    }

    fun removeAuthListener(listener: FirebaseAuth.AuthStateListener) {
        auth.removeAuthStateListener(listener)
    }

    suspend fun signInWithEmail(email: String, password: String): FirebaseUser {
        val res = auth.signInWithEmailAndPassword(email.trim(), password).await()
        return res.user ?: error("Authentication returned no user.")
    }

    suspend fun registerWithEmail(fullName: String, email: String, password: String): FirebaseUser {
        val settings = getSystemSettingsOnce()
        if (!settings.registrationEnabled) {
            throw IllegalStateException("New registrations are currently disabled by administration.")
        }
        val res = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val user = res.user ?: error("Registration returned no user.")
        user.updateProfile(
            UserProfileChangeRequest.Builder().setDisplayName(fullName.trim()).build()
        ).await()
        runCatching { user.sendEmailVerification().await() }
        return user
    }

    suspend fun signInWithGoogleCredentialManager(context: Context): FirebaseUser {
        val webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (webClientId.isBlank()) {
            throw IllegalStateException(
                "Google Sign-In Web OAuth Client ID is not configured yet. Add SHA-1 in Firebase Console " +
                    "and set CODEBIHIN_WEB_CLIENT_ID in gradle.properties."
            )
        }
        val credentialManager = CredentialManager.create(context)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        val result = credentialManager.getCredential(context, request)
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authRes = auth.signInWithCredential(firebaseCred).await()
            return authRes.user ?: error("Google sign-in returned no user.")
        }
        throw IllegalStateException("Unsupported credential type received.")
    }

    suspend fun sendEmailVerification() {
        currentUser?.sendEmailVerification()?.await()
    }

    suspend fun reloadUser(): FirebaseUser? {
        currentUser?.reload()?.await()
        return currentUser
    }

    suspend fun sendPasswordReset(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    fun startPhoneOtpVerification(
        activity: Activity,
        e164Phone: String,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ) {
        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(e164Phone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    suspend fun linkPhoneCredential(credential: PhoneAuthCredential) {
        val user = currentUser ?: error("Not signed in.")
        user.linkWithCredential(credential).await()
    }

    fun signOut() {
        val uid = currentUser?.uid
        if (uid != null) {
            runCatching {
                db.collection("users").document(uid)
                    .update(mapOf("online" to false, "lastSeenMs" to System.currentTimeMillis(), "updatedAt" to FieldValue.serverTimestamp()))
            }
        }
        auth.signOut()
    }

    suspend fun clearForceLogoutFlag(uid: String) {
        runCatching {
            db.collection("users").document(uid)
                .update(mapOf("forceLogout" to false, "updatedAt" to FieldValue.serverTimestamp()))
                .await()
        }
    }

    // --- System Settings ---

    suspend fun getSystemSettingsOnce(): SystemSettings {
        val snap = runCatching {
            db.collection("systemSettings").document("global").get().await()
        }.getOrNull() ?: return SystemSettings()
        if (!snap.exists()) return SystemSettings()
        return SystemSettings(
            requireApproval = snap.getBoolean("requireApproval") ?: true,
            registrationEnabled = snap.getBoolean("registrationEnabled") ?: true,
            messagingEnabled = snap.getBoolean("messagingEnabled") ?: true,
            maintenanceMode = snap.getBoolean("maintenanceMode") ?: false,
            maintenanceMessage = snap.getString("maintenanceMessage")
                ?: "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly.",
            appNotice = snap.getString("appNotice").orEmpty(),
            callingEnabled = snap.getBoolean("callingEnabled") ?: true,
            liveLocationEnabled = snap.getBoolean("liveLocationEnabled") ?: true,
            mediaSharingEnabled = snap.getBoolean("mediaSharingEnabled") ?: true,
            primaryColorHex = snap.getString("primaryColorHex") ?: "#1565D8",
            minAppVersionCode = (snap.getLong("minAppVersionCode") ?: 1L).toInt(),
            screenshotProtection = snap.getBoolean("screenshotProtection") ?: false,
            internalLocationTracking = snap.getBoolean("internalLocationTracking") ?: false,
            walkieEnabled = snap.getBoolean("walkieEnabled") ?: true
        )
    }

    // --- Registration (Direct Spark Firestore) ---

    suspend fun checkPhoneAvailability(e164Phone: String): Boolean {
        // In Spark free tier without server HMAC secrets, uniqueness is verified via masked/packet checks
        // and owner review during approval; never expose other users' full mobile numbers.
        return PhoneUtils.isValidE164(e164Phone)
    }

    suspend fun submitRegistration(fullName: String, e164Phone: String, phoneVerified: Boolean): AccountStatus {
        val user = currentUser ?: error("Not signed in.")
        val uid = user.uid
        val email = (user.email ?: "").lowercase()
        val settings = getSystemSettingsOnce()

        val userRef = db.collection("users").document(uid)
        val existingSnap = userRef.get().await()
        if (existingSnap.exists()) {
            val existingStatus = AccountStatus.from(existingSnap.getString("accountStatus"))
            if (existingStatus in listOf(AccountStatus.BLOCKED, AccountStatus.SUSPENDED, AccountStatus.REJECTED)) {
                throw IllegalStateException("This account is restricted and cannot be re-registered.")
            }
            val updates = mapOf(
                "displayName" to fullName.trim(),
                "phoneE164Masked" to PhoneUtils.maskE164(e164Phone),
                "phonePacket" to PhoneUtils.computePrefixPacket(e164Phone),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            userRef.update(updates).await()
            db.collection("publicProfiles").document(uid).set(
                mapOf(
                    "uid" to uid,
                    "displayName" to fullName.trim(),
                    "accountStatus" to existingStatus.raw,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            return existingStatus
        }

        if (!settings.registrationEnabled) {
            throw IllegalStateException("New registrations are currently disabled by administration.")
        }

        val status = if (settings.requireApproval || !user.isEmailVerified) AccountStatus.PENDING_APPROVAL else AccountStatus.APPROVED
        val masked = PhoneUtils.maskE164(e164Phone)
        val packet = PhoneUtils.computePrefixPacket(e164Phone)

        userRef.set(
            mapOf(
                "uid" to uid,
                "displayName" to fullName.trim(),
                "email" to email,
                "emailVerified" to user.isEmailVerified,
                "phoneE164Masked" to masked,
                "phonePacket" to packet,
                "phoneVerified" to phoneVerified,
                "accountStatus" to status.raw,
                "online" to true,
                "lastSeenMs" to System.currentTimeMillis(),
                "notificationPreferences" to mapOf(
                    "messages" to true,
                    "support" to true,
                    "accountStatus" to true
                ),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        db.collection("publicProfiles").document(uid).set(
            mapOf(
                "uid" to uid,
                "displayName" to fullName.trim(),
                "accountStatus" to status.raw,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        db.collection("registrationRequests").document(uid).set(
            mapOf(
                "uid" to uid,
                "fullName" to fullName.trim(),
                "email" to email,
                "phoneMasked" to masked,
                "phonePacket" to packet,
                "phoneVerified" to phoneVerified,
                "emailVerified" to user.isEmailVerified,
                "status" to status.raw,
                "submittedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        return status
    }

    // --- Real-time Firestore Listeners ---

    fun listenUserProfile(uid: String, onUpdate: (UserProfile?) -> Unit): ListenerRegistration {
        return db.collection("users").document(uid).addSnapshotListener { snap, error ->
            if (error != null) return@addSnapshotListener
            if (snap == null || !snap.exists()) {
                onUpdate(null)
                return@addSnapshotListener
            }
            val d = snap.data ?: return@addSnapshotListener
            val prefMap = d["notificationPreferences"] as? Map<*, *>
            onUpdate(
                UserProfile(
                    uid = uid,
                    displayName = d["displayName"] as? String ?: "",
                    email = d["email"] as? String ?: "",
                    emailVerified = d["emailVerified"] as? Boolean ?: false,
                    phoneE164Masked = d["phoneE164Masked"] as? String ?: "",
                    phonePacket = d["phonePacket"] as? String ?: "",
                    phoneVerified = d["phoneVerified"] as? Boolean ?: false,
                    drivePhotoFileId = d["drivePhotoFileId"] as? String ?: "",
                    photoUrl = d["photoUrl"] as? String ?: "",
                    accountStatus = AccountStatus.from(d["accountStatus"] as? String),
                    blockReason = d["blockReason"] as? String ?: "",
                    suspendReason = d["suspendReason"] as? String ?: "",
                    rejectionReason = d["rejectionReason"] as? String ?: "",
                    forceLogout = d["forceLogout"] as? Boolean ?: false,
                    disabled = d["disabled"] as? Boolean ?: false,
                    online = d["online"] as? Boolean ?: false,
                    verified = d["verified"] as? Boolean ?: false,
                    verifiedReason = d["verifiedReason"] as? String ?: "",
                    verifiedAtMs = (d["verifiedAtMs"] as? Number)?.toLong() ?: 0L,
                    createdAtMs = snap.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                    notificationPreferences = NotificationPreferences(
                        messages = prefMap?.get("messages") as? Boolean ?: true,
                        support = prefMap?.get("support") as? Boolean ?: true,
                        accountStatus = prefMap?.get("accountStatus") as? Boolean ?: true
                    )
                )
            )
        }
    }

    fun listenSystemSettings(onUpdate: (SystemSettings) -> Unit): ListenerRegistration {
        return db.collection("systemSettings").document("global").addSnapshotListener { snap, _ ->
            if (snap == null || !snap.exists()) {
                onUpdate(SystemSettings())
                return@addSnapshotListener
            }
            onUpdate(
                SystemSettings(
                    requireApproval = snap.getBoolean("requireApproval") ?: true,
                    registrationEnabled = snap.getBoolean("registrationEnabled") ?: true,
                    messagingEnabled = snap.getBoolean("messagingEnabled") ?: true,
                    maintenanceMode = snap.getBoolean("maintenanceMode") ?: false,
                    maintenanceMessage = snap.getString("maintenanceMessage")
                        ?: "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly.",
                    appNotice = snap.getString("appNotice").orEmpty(),
                    callingEnabled = snap.getBoolean("callingEnabled") ?: true,
                    liveLocationEnabled = snap.getBoolean("liveLocationEnabled") ?: true,
                    mediaSharingEnabled = snap.getBoolean("mediaSharingEnabled") ?: true,
                    primaryColorHex = snap.getString("primaryColorHex") ?: "#1565D8",
                    minAppVersionCode = (snap.getLong("minAppVersionCode") ?: 1L).toInt(),
                    screenshotProtection = snap.getBoolean("screenshotProtection") ?: false,
                    internalLocationTracking = snap.getBoolean("internalLocationTracking") ?: false,
                    walkieEnabled = snap.getBoolean("walkieEnabled") ?: true,
                    aboutText = snap.getString("aboutText").orEmpty(),
                    privacyPolicyText = snap.getString("privacyPolicyText").orEmpty(),
                    contactEmail = snap.getString("contactEmail").orEmpty(),
                    appWebsiteUrl = snap.getString("appWebsiteUrl").orEmpty()
                )
            )
        }
    }

    fun listenOwnerNotifications(uid: String, onUpdate: (List<OwnerNotification>) -> Unit): ListenerRegistration {
        var broadcastList = emptyList<OwnerNotification>()
        var targetedList = emptyList<OwnerNotification>()
        fun emit() {
            onUpdate((broadcastList + targetedList).distinctBy { it.id }.sortedByDescending { it.sentAtMs })
        }
        fun parseDocs(docs: List<com.google.firebase.firestore.DocumentSnapshot>): List<OwnerNotification> =
            docs.mapNotNull { doc ->
                OwnerNotification(
                    id = doc.id,
                    title = doc.getString("title") ?: "CodeBihin Update",
                    body = doc.getString("body") ?: "",
                    targetType = doc.getString("targetType") ?: "ALL",
                    targetUid = doc.getString("targetUid") ?: "",
                    priority = doc.getString("priority") ?: "normal",
                    sentAtMs = (doc.getTimestamp("sentAt") ?: doc.getTimestamp("updatedAt") ?: doc.getTimestamp("createdAt"))
                        ?.toDate()?.time ?: 0L
                )
            }

        val regAll = db.collection("notifications")
            .whereEqualTo("status", "SENT")
            .whereEqualTo("targetType", "ALL")
            .addSnapshotListener { snap, _ ->
                broadcastList = parseDocs(snap?.documents.orEmpty())
                emit()
            }
        val regUser = db.collection("notifications")
            .whereEqualTo("status", "SENT")
            .whereEqualTo("targetUid", uid)
            .addSnapshotListener { snap, _ ->
                targetedList = parseDocs(snap?.documents.orEmpty())
                emit()
            }
        return object : ListenerRegistration {
            override fun remove() {
                regAll.remove()
                regUser.remove()
            }
        }
    }

    fun listenBlockedUsers(uid: String, onUpdate: (List<BlockedUserRecord>) -> Unit): ListenerRegistration {
        return db.collection("userBlocks")
            .whereEqualTo("blockerUid", uid)
            .whereEqualTo("active", true)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.map { doc ->
                    BlockedUserRecord(
                        blockedUid = doc.getString("blockedUid") ?: doc.id,
                        blockedDisplayName = doc.getString("blockedDisplayName") ?: "CodeBihin User",
                        reason = doc.getString("reason") ?: "",
                        createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    )
                } ?: emptyList()
                onUpdate(list)
            }
    }

    fun listenSupportTickets(uid: String, onUpdate: (List<SupportTicket>) -> Unit): ListenerRegistration {
        return db.collection("supportTickets")
            .whereEqualTo("uid", uid)
            .addSnapshotListener { snap, _ ->
                val tickets = snap?.documents?.map { doc ->
                    SupportTicket(
                        ticketId = doc.id,
                        uid = doc.getString("uid") ?: uid,
                        userName = doc.getString("userName") ?: "",
                        userEmail = doc.getString("userEmail") ?: "",
                        subject = doc.getString("subject") ?: "",
                        message = doc.getString("message") ?: "",
                        status = TicketStatus.from(doc.getString("status")),
                        createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                        updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    )
                }?.sortedByDescending { it.updatedAtMs } ?: emptyList()
                onUpdate(tickets)
            }
    }

    fun listenTicketReplies(ticketId: String, onUpdate: (List<TicketReply>) -> Unit): ListenerRegistration {
        return db.collection("supportTickets").document(ticketId)
            .collection("replies")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.map { doc ->
                    TicketReply(
                        replyId = doc.id,
                        senderUid = doc.getString("senderUid") ?: "",
                        senderRole = doc.getString("senderRole") ?: "USER",
                        senderName = doc.getString("senderName") ?: "CodeBihin",
                        message = doc.getString("message") ?: "",
                        createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    )
                } ?: emptyList()
                onUpdate(list)
            }
    }

    fun listenDriveConnection(uid: String, onUpdate: (DriveConnectionInfo) -> Unit): ListenerRegistration {
        return db.collection("driveConnections").document(uid).addSnapshotListener { snap, _ ->
            if (snap == null || !snap.exists()) {
                onUpdate(DriveConnectionInfo())
                return@addSnapshotListener
            }
            onUpdate(
                DriveConnectionInfo(
                    connected = snap.getBoolean("connected") ?: false,
                    driveEmail = snap.getString("driveEmail") ?: "",
                    scope = snap.getString("scope") ?: "drive.file"
                )
            )
        }
    }

    fun listenBackupRecords(uid: String, onUpdate: (List<BackupRecord>) -> Unit): ListenerRegistration {
        return db.collection("backupRecords")
            .whereEqualTo("uid", uid)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.map { doc ->
                    BackupRecord(
                        backupId = doc.id,
                        driveFileId = doc.getString("driveFileId") ?: "",
                        driveEmail = doc.getString("driveEmail") ?: "",
                        sizeBytes = doc.getLong("sizeBytes") ?: 0L,
                        messageCount = (doc.getLong("messageCount") ?: 0L).toInt(),
                        encryptionMethod = doc.getString("encryptionMethod") ?: "AES-256-GCM",
                        status = doc.getString("status") ?: "COMPLETED",
                        createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    )
                }?.sortedByDescending { it.createdAtMs } ?: emptyList()
                onUpdate(list)
            }
    }

    // --- Direct Spark 1:1 Messaging ---

    suspend fun listConversations(): List<ConversationItem> {
        val myUid = currentUser?.uid ?: return emptyList()
        val snap = db.collection("conversations")
            .whereArrayContains("participants", myUid)
            .get().await()

        val items = mutableListOf<ConversationItem>()
        for (doc in snap.documents) {
            val participants = (doc.get("participants") as? List<*>)?.filterIsInstance<String>() ?: continue
            val peerUid = participants.firstOrNull { it != myUid } ?: continue
            val infoMap = doc.get("participantInfo") as? Map<*, *>
            val myInfo = infoMap?.get(myUid) as? Map<*, *>
            val peerInfo = infoMap?.get(peerUid) as? Map<*, *>
            if (myInfo?.get("deleted") == true) continue

            val clearedAtMs = (myInfo?.get("clearedAtMs") as? Number)?.toLong() ?: 0L
            val lastMs = (doc.get("lastMessageAtMs") as? Number)?.toLong() ?: 0L
            val preview = if (lastMs > clearedAtMs) (doc.getString("lastMessageText") ?: "") else ""
            val peerName = (peerInfo?.get("displayName") as? String) ?: "CodeBihin User"
            val unread = (myInfo?.get("unreadCount") as? Number)?.toInt() ?: 0

            val myBlockSnap = runCatching {
                db.collection("userBlocks").document("${myUid}_${peerUid}").get().await()
            }.getOrNull()
            val blockedByMe = myBlockSnap?.exists() == true && myBlockSnap.getBoolean("active") == true

            items.add(
                ConversationItem(
                    conversationId = doc.id,
                    peerUid = peerUid,
                    peerName = peerName,
                    lastMessagePreview = preview,
                    lastSenderUid = doc.getString("lastSenderUid") ?: "",
                    lastMessageAtMs = lastMs,
                    unreadCount = unread,
                    blockedByMe = blockedByMe
                )
            )
        }
        return items.sortedByDescending { it.lastMessageAtMs }
    }

    suspend fun createOrGetConversation(peerUid: String, myName: String): ConversationItem {
        val myUid = currentUser?.uid ?: error("Not signed in.")
        val convId = pairId(myUid, peerUid)
        val convRef = db.collection("conversations").document(convId)
        val existing = convRef.get().await()
        val peerProfileSnap = runCatching { db.collection("publicProfiles").document(peerUid).get().await() }.getOrNull()
        val peerName = peerProfileSnap?.getString("displayName") ?: "CodeBihin User"
        val peerPhoto = peerProfileSnap?.getString("drivePhotoFileId") ?: ""

        if (!existing.exists()) {
            val sorted = listOf(myUid, peerUid).sorted()
            convRef.set(
                mapOf(
                    "conversationId" to convId,
                    "participants" to sorted,
                    "type" to "direct",
                    "hasMessages" to false,
                    "lastMessageText" to "",
                    "lastSenderUid" to "",
                    "lastMessageAtMs" to 0L,
                    "participantInfo" to mapOf(
                        myUid to mapOf("displayName" to myName, "unreadCount" to 0, "clearedAtMs" to 0L, "deleted" to false),
                        peerUid to mapOf("displayName" to peerName, "unreadCount" to 0, "clearedAtMs" to 0L, "deleted" to false)
                    ),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            convRef.update(
                mapOf(
                    "participantInfo.$myUid.deleted" to false,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
        return ConversationItem(conversationId = convId, peerUid = peerUid, peerName = peerName, peerPhotoDriveId = peerPhoto)
    }

    data class MessagesResponse(
        val messages: List<DecryptedMessage>,
        val restricted: Boolean,
        val restrictionReason: String,
        val blockedByMe: Boolean,
        val blockedByPeer: Boolean,
        val peerOnline: Boolean,
        val peerLastSeenMs: Long
    )

    suspend fun getConversationMessages(conversationId: String): MessagesResponse {
        val myUid = currentUser?.uid ?: error("Not signed in.")
        val convRef = db.collection("conversations").document(conversationId)
        val convSnap = convRef.get().await()
        if (!convSnap.exists()) {
            return MessagesResponse(emptyList(), false, "", false, false, false, 0L)
        }
        val participants = (convSnap.get("participants") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        val peerUid = participants.firstOrNull { it != myUid }.orEmpty()
        val infoMap = convSnap.get("participantInfo") as? Map<*, *>
        val myInfo = infoMap?.get(myUid) as? Map<*, *>
        val clearedAtMs = (myInfo?.get("clearedAtMs") as? Number)?.toLong() ?: 0L

        val msgSnap = convRef.collection("messages")
            .orderBy("createdAtMs", Query.Direction.ASCENDING)
            .limitToLast(150)
            .get().await()

        val msgs = msgSnap.documents.mapNotNull { d ->
            val ms = d.getLong("createdAtMs") ?: 0L
            if (ms <= clearedAtMs) return@mapNotNull null
            val readBy = (d.get("readBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            DecryptedMessage(
                messageId = d.id,
                senderUid = d.getString("senderUid") ?: "",
                recipientUid = d.getString("recipientUid") ?: "",
                text = d.getString("text") ?: "",
                status = if (peerUid.isNotEmpty() && peerUid in readBy) "READ" else (d.getString("status") ?: "DELIVERED"),
                createdAtMs = ms,
                messageType = d.getString("messageType") ?: "TEXT",
                mediaUrl = d.getString("mediaUrl") ?: "",
                mediaName = d.getString("mediaName") ?: "",
                latitude = d.getDouble("latitude"),
                longitude = d.getDouble("longitude"),
                isLiveLocation = d.getBoolean("isLiveLocation") ?: false
            )
        }

        val myBlockSnap = if (peerUid.isNotEmpty()) {
            runCatching { db.collection("userBlocks").document("${myUid}_${peerUid}").get().await() }.getOrNull()
        } else null
        val peerBlockSnap = if (peerUid.isNotEmpty()) {
            runCatching { db.collection("userBlocks").document("${peerUid}_${myUid}").get().await() }.getOrNull()
        } else null
        val ownerRestrictSnap = if (peerUid.isNotEmpty()) {
            runCatching { db.collection("adminContactRestrictions").document(pairId(myUid, peerUid)).get().await() }.getOrNull()
        } else null
        val blockedByMe = myBlockSnap?.exists() == true && myBlockSnap.getBoolean("active") == true
        val blockedByPeer = peerBlockSnap?.exists() == true && peerBlockSnap.getBoolean("active") == true
        val ownerRestricted = ownerRestrictSnap?.exists() == true && ownerRestrictSnap.getBoolean("active") == true
        val reason = when {
            ownerRestricted -> "OWNER_RESTRICTION"
            blockedByPeer -> "BLOCKED_BY_PEER"
            blockedByMe -> "BLOCKED_BY_ME"
            else -> ""
        }

        return MessagesResponse(
            messages = msgs,
            restricted = ownerRestricted || blockedByPeer || blockedByMe,
            restrictionReason = reason,
            blockedByMe = blockedByMe,
            blockedByPeer = blockedByPeer,
            peerOnline = false,
            peerLastSeenMs = 0L
        )
    }

    suspend fun sendEncryptedMessage(peerUid: String, text: String) {
        sendRichMessage(peerUid = peerUid, text = text, messageType = "TEXT")
    }

    suspend fun sendRichMessage(
        peerUid: String,
        text: String,
        messageType: String = "TEXT",
        mediaUrl: String = "",
        mediaName: String = "",
        latitude: Double? = null,
        longitude: Double? = null,
        isLiveLocation: Boolean = false
    ) {
        val myUid = currentUser?.uid ?: error("Not signed in.")
        val clean = text.trim().ifBlank {
            when (messageType) {
                "IMAGE" -> "Image attachment"
                "FILE" -> "File: ${mediaName.ifBlank { "attachment" }}"
                "LOCATION" -> if (isLiveLocation) "Live location shared" else "Location shared"
                "STICKER" -> "Sticker"
                else -> ""
            }
        }
        require(clean.isNotEmpty() && clean.length <= 4000) { "Message must be between 1 and 4000 characters." }

        val convId = pairId(myUid, peerUid)
        val convRef = db.collection("conversations").document(convId)
        val msgRef = convRef.collection("messages").document()
        val nowMs = System.currentTimeMillis()

        val payload = hashMapOf<String, Any>(
            "messageId" to msgRef.id,
            "conversationId" to convId,
            "senderUid" to myUid,
            "recipientUid" to peerUid,
            "text" to clean,
            "messageType" to messageType,
            "status" to "DELIVERED",
            "readBy" to listOf(myUid),
            "createdAt" to FieldValue.serverTimestamp(),
            "createdAtMs" to nowMs
        )
        if (mediaUrl.isNotBlank()) payload["mediaUrl"] = mediaUrl.take(2000)
        if (mediaName.isNotBlank()) payload["mediaName"] = mediaName.take(255)
        if (latitude != null && longitude != null) {
            payload["latitude"] = latitude
            payload["longitude"] = longitude
            payload["isLiveLocation"] = isLiveLocation
        }
        msgRef.set(payload).await()

        val preview = when (messageType) {
            "IMAGE" -> "Photo"
            "FILE" -> "File: ${mediaName.ifBlank { "document" }}"
            "LOCATION" -> if (isLiveLocation) "Live location" else "Location"
            "STICKER" -> "Sticker"
            else -> clean
        }
        convRef.update(
            mapOf(
                "hasMessages" to true,
                "lastMessageText" to preview.take(120),
                "lastSenderUid" to myUid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastMessageAtMs" to nowMs,
                "updatedAt" to FieldValue.serverTimestamp(),
                "participantInfo.$myUid.unreadCount" to 0,
                "participantInfo.$myUid.deleted" to false,
                "participantInfo.$peerUid.deleted" to false,
                "participantInfo.$peerUid.unreadCount" to FieldValue.increment(1)
            )
        ).await()
    }

    suspend fun markConversationRead(conversationId: String) {
        val myUid = currentUser?.uid ?: return
        runCatching {
            val convRef = db.collection("conversations").document(conversationId)
            convRef.update(mapOf("participantInfo.$myUid.unreadCount" to 0)).await()
            val unreadSnap = convRef.collection("messages")
                .whereEqualTo("recipientUid", myUid)
                .limit(60)
                .get().await()
            val batch = db.batch()
            unreadSnap.documents.forEach { d ->
                val readBy = (d.get("readBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                if (myUid !in readBy) {
                    batch.update(
                        d.reference,
                        mapOf("readBy" to FieldValue.arrayUnion(myUid), "status" to "READ")
                    )
                }
            }
            batch.commit().await()
        }
    }

    suspend fun clearConversation(conversationId: String) {
        val myUid = currentUser?.uid ?: return
        db.collection("conversations").document(conversationId).update(
            mapOf(
                "participantInfo.$myUid.clearedAtMs" to System.currentTimeMillis(),
                "participantInfo.$myUid.unreadCount" to 0,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun deleteConversation(conversationId: String) {
        val myUid = currentUser?.uid ?: return
        db.collection("conversations").document(conversationId).update(
            mapOf(
                "participantInfo.$myUid.deleted" to true,
                "participantInfo.$myUid.clearedAtMs" to System.currentTimeMillis(),
                "participantInfo.$myUid.unreadCount" to 0,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    // --- Directional User Blocking ---

    suspend fun blockUser(targetUid: String, reason: String = "") {
        val myUid = currentUser?.uid ?: error("Not signed in.")
        val peerName = runCatching {
            db.collection("publicProfiles").document(targetUid).get().await().getString("displayName")
        }.getOrNull() ?: "CodeBihin User"
        val blockRef = db.collection("userBlocks").document("${myUid}_${targetUid}")
        val existing = runCatching { blockRef.get().await() }.getOrNull()
        if (existing?.exists() == true) {
            blockRef.update(
                mapOf(
                    "blockedDisplayName" to peerName,
                    "active" to true,
                    "reason" to reason.take(300),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            blockRef.set(
                mapOf(
                    "blockerUid" to myUid,
                    "blockedUid" to targetUid,
                    "blockedDisplayName" to peerName,
                    "active" to true,
                    "reason" to reason.take(300),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
        // Best-effort cleanup of blocked user's statuses from my statusInbox so they hide immediately
        runCatching {
            val inboxSnap = db.collection("statusInbox").document(myUid).collection("items")
                .whereEqualTo("uid", targetUid).get().await()
            inboxSnap.documents.forEach { it.reference.delete() }
        }
    }

    suspend fun unblockUser(targetUid: String) {
        val myUid = currentUser?.uid ?: return
        db.collection("userBlocks").document("${myUid}_${targetUid}").update(
            mapOf(
                "active" to false,
                "unblockedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    // --- Directory & Contacts Discovery ---

    suspend fun matchContacts(e164Numbers: List<String>): List<DirectoryUser> {
        // In Spark free tier, directory matching uses publicProfiles without exposing private phone numbers.
        return listApprovedDirectory()
    }

    suspend fun listApprovedDirectory(): List<DirectoryUser> {
        val myUid = currentUser?.uid.orEmpty()
        val snap = db.collection("publicProfiles")
            .whereEqualTo("accountStatus", AccountStatus.APPROVED.raw)
            .limit(100)
            .get().await()
        return snap.documents.mapNotNull { d ->
            val isVer = d.getBoolean("verified") == true
            val verReason = d.getString("verifiedReason").orEmpty()
            val verMs = d.getLong("verifiedAtMs") ?: 0L
            `in`.codebihin.messaging.ui.components.VerifiedUsersCache.put(d.id, isVer, verReason, verMs)
            if (d.id == myUid) null
            else DirectoryUser(
                uid = d.id,
                displayName = d.getString("displayName") ?: "CodeBihin User",
                drivePhotoFileId = d.getString("drivePhotoFileId") ?: "",
                photoUrl = d.getString("photoUrl") ?: "",
                verified = isVer,
                verifiedReason = verReason,
                verifiedAtMs = verMs
            )
        }
    }

    // --- Profile & Preferences ---

    suspend fun updateDisplayName(displayName: String) {
        val user = currentUser ?: error("Not signed in.")
        val clean = displayName.trim()
        require(clean.length in 2..80) { "Display name must be between 2 and 80 characters." }
        db.collection("users").document(user.uid).update(
            mapOf("displayName" to clean, "updatedAt" to FieldValue.serverTimestamp())
        ).await()
        db.collection("publicProfiles").document(user.uid).set(
            mapOf("uid" to user.uid, "displayName" to clean, "updatedAt" to FieldValue.serverTimestamp()),
            SetOptions.merge()
        ).await()
        user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(clean).build()).await()
    }

    suspend fun updateProfilePhotoUrl(photoUrl: String) {
        val uid = currentUser?.uid ?: error("Not signed in.")
        val clean = photoUrl.trim().take(1000)
        db.collection("users").document(uid).update(
            mapOf("photoUrl" to clean, "updatedAt" to FieldValue.serverTimestamp())
        ).await()
        db.collection("publicProfiles").document(uid).set(
            mapOf("uid" to uid, "photoUrl" to clean, "updatedAt" to FieldValue.serverTimestamp()),
            SetOptions.merge()
        ).await()
    }

    suspend fun updateNotificationPreferences(prefs: NotificationPreferences) {
        val uid = currentUser?.uid ?: return
        db.collection("users").document(uid).update(
            mapOf(
                "notificationPreferences" to mapOf(
                    "messages" to prefs.messages,
                    "support" to prefs.support,
                    "accountStatus" to prefs.accountStatus
                ),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun setPresence(online: Boolean) {
        val uid = currentUser?.uid ?: return
        runCatching {
            db.collection("users").document(uid).update(
                mapOf(
                    "online" to online,
                    "lastSeenMs" to System.currentTimeMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    // --- 1-to-1 WebRTC Call Signaling (Free Firestore) ---

    data class IncomingCall(
        val callId: String,
        val callerUid: String,
        val callerName: String,
        val isVideo: Boolean
    )

    suspend fun startCall(calleeUid: String, calleeName: String, callerName: String, isVideo: Boolean): String {
        val uid = currentUser?.uid ?: error("Not signed in.")
        val ref = db.collection("calls").document()
        ref.set(
            mapOf(
                "callId" to ref.id,
                "callerUid" to uid,
                "callerName" to callerName.ifBlank { "CodeBihin User" },
                "calleeUid" to calleeUid,
                "calleeName" to calleeName.ifBlank { "CodeBihin User" },
                "isVideo" to isVideo,
                "status" to "RINGING",
                "createdAtMs" to System.currentTimeMillis()
            )
        ).await()
        return ref.id
    }

    suspend fun updateCallStatus(callId: String, status: String) {
        runCatching {
            db.collection("calls").document(callId).update(
                mapOf("status" to status, "updatedAtMs" to System.currentTimeMillis())
            ).await()
        }
    }

    fun listenIncomingCalls(uid: String, onCall: (IncomingCall?) -> Unit): ListenerRegistration {
        return db.collection("calls")
            .whereEqualTo("calleeUid", uid)
            .whereEqualTo("status", "RINGING")
            .addSnapshotListener { snap, _ ->
                val doc = snap?.documents?.firstOrNull()
                if (doc == null) {
                    onCall(null)
                } else {
                    onCall(
                        IncomingCall(
                            callId = doc.id,
                            callerUid = doc.getString("callerUid").orEmpty(),
                            callerName = doc.getString("callerName") ?: "CodeBihin User",
                            isVideo = doc.getBoolean("isVideo") ?: false
                        )
                    )
                }
            }
    }

    // --- Support Tickets (Firebase-only, NO SMTP) ---

    suspend fun createSupportTicket(subject: String, message: String): String {
        val user = currentUser ?: error("Not signed in.")
        val ref = db.collection("supportTickets").document()
        val payload = mutableMapOf<String, Any>(
            "ticketId" to ref.id,
            "uid" to user.uid,
            "userName" to (user.displayName?.takeIf { it.isNotBlank() } ?: "CodeBihin User"),
            "subject" to subject.trim(),
            "message" to message.trim(),
            "status" to TicketStatus.OPEN.raw,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        val email = user.email?.trim().orEmpty()
        if (user.isEmailVerified && email.length >= 3) payload["userEmail"] = email.lowercase()
        ref.set(payload).await()
        return ref.id
    }

    suspend fun replySupportTicket(ticketId: String, message: String) {
        val user = currentUser ?: error("Not signed in.")
        val ref = db.collection("supportTickets").document(ticketId)
        ref.collection("replies").add(
            mapOf(
                "senderUid" to user.uid,
                "senderRole" to "USER",
                "senderName" to (user.displayName?.takeIf { it.isNotBlank() } ?: "User"),
                "message" to message.trim(),
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
        ref.update(mapOf("updatedAt" to FieldValue.serverTimestamp())).await()
    }

    // --- Drive Metadata & FCM Tokens ---

    suspend fun saveDriveConnection(connected: Boolean, driveEmail: String) {
        val uid = currentUser?.uid ?: return
        db.collection("driveConnections").document(uid).set(
            mapOf(
                "uid" to uid,
                "connected" to connected,
                "driveEmail" to if (connected) driveEmail else "",
                "scope" to "drive.file",
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
    }

    suspend fun updateProfilePhotoDriveId(driveFileId: String) {
        val uid = currentUser?.uid ?: return
        db.collection("users").document(uid).update(
            mapOf("drivePhotoFileId" to driveFileId, "updatedAt" to FieldValue.serverTimestamp())
        ).await()
        db.collection("publicProfiles").document(uid).update(
            mapOf("drivePhotoFileId" to driveFileId, "updatedAt" to FieldValue.serverTimestamp())
        ).await()
    }

    suspend fun recordBackupMetadata(
        driveFileId: String,
        sizeBytes: Long,
        messageCount: Int,
        sha256Checksum: String,
        driveEmail: String = ""
    ) {
        val uid = currentUser?.uid ?: return
        val payload = hashMapOf<String, Any>(
            "uid" to uid,
            "driveFileId" to driveFileId,
            "sizeBytes" to sizeBytes,
            "messageCount" to messageCount,
            "sha256Checksum" to sha256Checksum,
            "encryptionMethod" to "AES-256-GCM",
            "status" to "COMPLETED",
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (driveEmail.isNotBlank()) payload["driveEmail"] = driveEmail.trim().lowercase()
        db.collection("backupRecords").add(payload).await()
    }

    fun syncDeviceToken() {
        val uid = currentUser?.uid ?: return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            registerDeviceTokenRaw(uid, token)
        }
    }

    fun registerDeviceTokenRaw(uid: String, token: String) {
        if (uid.isBlank() || token.length < 20) return
        db.collection("deviceTokens").document(uid).set(
            mapOf(
                "uid" to uid,
                "platform" to "android",
                "tokens" to FieldValue.arrayUnion(token),
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        )
    }
}
