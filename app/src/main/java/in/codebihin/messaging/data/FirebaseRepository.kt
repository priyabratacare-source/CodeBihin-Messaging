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
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import `in`.codebihin.messaging.BuildConfig
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Single repository bridging Firebase Authentication, Android Credential Manager,
 * Cloud Firestore real-time listeners, and trusted Cloud Functions callables.
 */
object CodeBihinRepository {
    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()
    private val functions get() = FirebaseFunctions.getInstance()

    val currentUser: FirebaseUser? get() = auth.currentUser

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
            functions.getHttpsCallable("updatePresence").call(mapOf("online" to false))
        }
        auth.signOut()
    }

    // --- Cloud Functions: Registration & Phone Uniqueness ---

    suspend fun checkPhoneAvailability(e164Phone: String): Boolean {
        val res = functions.getHttpsCallable("checkPhoneAvailability")
            .call(mapOf("phoneNumber" to e164Phone)).await()
        val map = res.getData() as? Map<*, *> ?: return false
        return map["available"] == true
    }

    suspend fun submitRegistration(fullName: String, e164Phone: String, phoneVerified: Boolean): AccountStatus {
        val res = functions.getHttpsCallable("submitRegistration").call(
            mapOf(
                "fullName" to fullName.trim(),
                "phoneNumber" to e164Phone,
                "phoneVerified" to phoneVerified
            )
        ).await()
        val map = res.getData() as? Map<*, *> ?: emptyMap<String, Any>()
        return AccountStatus.from(map["accountStatus"] as? String)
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
                    accountStatus = AccountStatus.from(d["accountStatus"] as? String),
                    blockReason = d["blockReason"] as? String ?: "",
                    suspendReason = d["suspendReason"] as? String ?: "",
                    rejectionReason = d["rejectionReason"] as? String ?: "",
                    online = d["online"] as? Boolean ?: false,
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
                    maintenanceMode = snap.getBoolean("maintenanceMode") ?: false
                )
            )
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
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(50)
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
                } ?: emptyList()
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
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(20)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.map { doc ->
                    BackupRecord(
                        backupId = doc.id,
                        driveFileId = doc.getString("driveFileId") ?: "",
                        sizeBytes = doc.getLong("sizeBytes") ?: 0L,
                        messageCount = (doc.getLong("messageCount") ?: 0L).toInt(),
                        encryptionMethod = doc.getString("encryptionMethod") ?: "AES-256-GCM",
                        status = doc.getString("status") ?: "COMPLETED",
                        createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    )
                } ?: emptyList()
                onUpdate(list)
            }
    }

    // --- Encrypted Messaging Callables ---

    suspend fun listConversations(): List<ConversationItem> {
        val res = functions.getHttpsCallable("listConversations").call().await()
        val root = res.getData() as? Map<*, *> ?: return emptyList()
        val list = root["conversations"] as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            ConversationItem(
                conversationId = m["conversationId"] as? String ?: return@mapNotNull null,
                peerUid = m["peerUid"] as? String ?: "",
                peerName = m["peerName"] as? String ?: "CodeBihin User",
                peerPhotoDriveId = m["peerPhotoDriveId"] as? String ?: "",
                peerOnline = m["peerOnline"] as? Boolean ?: false,
                peerLastSeenMs = (m["peerLastSeenMs"] as? Number)?.toLong() ?: 0L,
                lastMessagePreview = m["lastMessagePreview"] as? String ?: "",
                lastSenderUid = m["lastSenderUid"] as? String ?: "",
                lastMessageAtMs = (m["lastMessageAtMs"] as? Number)?.toLong() ?: 0L,
                unreadCount = (m["unreadCount"] as? Number)?.toInt() ?: 0,
                restricted = m["restricted"] as? Boolean ?: false,
                restrictionReason = m["restrictionReason"] as? String ?: "",
                blockedByMe = m["blockedByMe"] as? Boolean ?: false
            )
        }
    }

    suspend fun createOrGetConversation(peerUid: String, myName: String): ConversationItem {
        val res = functions.getHttpsCallable("createOrGetConversation").call(
            mapOf("peerUid" to peerUid, "senderDisplayName" to myName)
        ).await()
        val m = res.getData() as? Map<*, *> ?: error("Invalid conversation response.")
        return ConversationItem(
            conversationId = m["conversationId"] as? String ?: "",
            peerUid = m["peerUid"] as? String ?: peerUid,
            peerName = m["peerName"] as? String ?: "CodeBihin User",
            peerPhotoDriveId = m["peerPhotoDriveId"] as? String ?: ""
        )
    }

    data class MessagesResponse(
        val messages: List<DecryptedMessage>,
        val restricted: Boolean,
        val restrictionReason: String,
        val blockedByMe: Boolean,
        val peerOnline: Boolean,
        val peerLastSeenMs: Long
    )

    suspend fun getConversationMessages(conversationId: String): MessagesResponse {
        val res = functions.getHttpsCallable("getConversationMessages")
            .call(mapOf("conversationId" to conversationId, "limit" to 150)).await()
        val root = res.getData() as? Map<*, *> ?: emptyMap<String, Any>()
        val rawMsgs = root["messages"] as? List<*> ?: emptyList<Any>()
        val msgs = rawMsgs.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            DecryptedMessage(
                messageId = m["messageId"] as? String ?: return@mapNotNull null,
                senderUid = m["senderUid"] as? String ?: "",
                recipientUid = m["recipientUid"] as? String ?: "",
                text = m["text"] as? String ?: "",
                status = m["status"] as? String ?: "DELIVERED",
                createdAtMs = (m["createdAtMs"] as? Number)?.toLong() ?: 0L
            )
        }
        return MessagesResponse(
            messages = msgs,
            restricted = root["restricted"] == true,
            restrictionReason = root["restrictionReason"] as? String ?: "",
            blockedByMe = root["blockedByMe"] == true,
            peerOnline = root["peerOnline"] == true,
            peerLastSeenMs = (root["peerLastSeenMs"] as? Number)?.toLong() ?: 0L
        )
    }

    suspend fun sendEncryptedMessage(peerUid: String, text: String) {
        functions.getHttpsCallable("sendEncryptedMessage").call(
            mapOf("peerUid" to peerUid, "text" to text.trim())
        ).await()
    }

    suspend fun markConversationRead(conversationId: String) {
        runCatching {
            functions.getHttpsCallable("markConversationRead")
                .call(mapOf("conversationId" to conversationId)).await()
        }
    }

    suspend fun clearConversation(conversationId: String) {
        functions.getHttpsCallable("clearConversationForUser")
            .call(mapOf("conversationId" to conversationId)).await()
    }

    suspend fun deleteConversation(conversationId: String) {
        functions.getHttpsCallable("deleteConversationForUser")
            .call(mapOf("conversationId" to conversationId)).await()
    }

    // --- User Blocking ---

    suspend fun blockUser(targetUid: String, reason: String = "") {
        functions.getHttpsCallable("blockUser").call(
            mapOf("targetUid" to targetUid, "reason" to reason)
        ).await()
    }

    suspend fun unblockUser(targetUid: String) {
        functions.getHttpsCallable("unblockUser").call(
            mapOf("targetUid" to targetUid)
        ).await()
    }

    // --- Contacts Discovery (Server-side HMAC Matching) ---

    suspend fun matchContacts(e164Numbers: List<String>): List<DirectoryUser> {
        val res = functions.getHttpsCallable("matchContacts")
            .call(mapOf("phoneNumbers" to e164Numbers.take(200))).await()
        val root = res.getData() as? Map<*, *> ?: return emptyList()
        val list = root["matches"] as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            DirectoryUser(
                uid = m["uid"] as? String ?: return@mapNotNull null,
                displayName = m["displayName"] as? String ?: "CodeBihin User",
                drivePhotoFileId = m["drivePhotoFileId"] as? String ?: "",
                online = m["online"] as? Boolean ?: false
            )
        }
    }

    suspend fun listApprovedDirectory(): List<DirectoryUser> {
        val myUid = currentUser?.uid.orEmpty()
        val snap = db.collection("publicProfiles")
            .whereEqualTo("accountStatus", AccountStatus.APPROVED.raw)
            .limit(100)
            .get().await()
        return snap.documents.mapNotNull { d ->
            if (d.id == myUid) null
            else DirectoryUser(
                uid = d.id,
                displayName = d.getString("displayName") ?: "CodeBihin User",
                drivePhotoFileId = d.getString("drivePhotoFileId") ?: ""
            )
        }
    }

    // --- Profile & Preferences ---

    suspend fun updateDisplayName(displayName: String) {
        val clean = displayName.trim()
        require(clean.length in 2..80) { "Display name must be between 2 and 80 characters." }
        functions.getHttpsCallable("updateDisplayName").call(
            mapOf("displayName" to clean)
        ).await()
        currentUser?.reload()?.await()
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
        if (currentUser == null) return
        runCatching {
            functions.getHttpsCallable("updatePresence").call(mapOf("online" to online)).await()
        }
    }

    // --- Support Tickets (Firebase-only, NO SMTP) ---

    suspend fun createSupportTicket(subject: String, message: String): String {
        val res = functions.getHttpsCallable("createSupportTicket").call(
            mapOf("subject" to subject.trim(), "message" to message.trim())
        ).await()
        val m = res.getData() as? Map<*, *> ?: emptyMap<String, Any>()
        return m["ticketId"] as? String ?: ""
    }

    suspend fun replySupportTicket(ticketId: String, message: String) {
        functions.getHttpsCallable("replySupportTicket").call(
            mapOf("ticketId" to ticketId, "message" to message.trim())
        ).await()
    }

    // --- Drive Metadata & FCM Tokens ---

    suspend fun saveDriveConnection(connected: Boolean, driveEmail: String) {
        functions.getHttpsCallable("saveDriveConnection").call(
            mapOf("connected" to connected, "driveEmail" to driveEmail, "scope" to "drive.file")
        ).await()
    }

    suspend fun updateProfilePhotoDriveId(driveFileId: String) {
        functions.getHttpsCallable("updateProfilePhotoDriveId").call(
            mapOf("drivePhotoFileId" to driveFileId)
        ).await()
    }

    suspend fun recordBackupMetadata(
        driveFileId: String,
        sizeBytes: Long,
        messageCount: Int,
        sha256Checksum: String
    ) {
        functions.getHttpsCallable("recordBackupMetadata").call(
            mapOf(
                "driveFileId" to driveFileId,
                "sizeBytes" to sizeBytes,
                "messageCount" to messageCount,
                "sha256Checksum" to sha256Checksum,
                "encryptionMethod" to "AES-256-GCM"
            )
        ).await()
    }

    fun syncDeviceToken() {
        val uid = currentUser?.uid ?: return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            registerDeviceTokenRaw(uid, token)
        }
    }

    fun registerDeviceTokenRaw(uid: String, token: String) {
        if (uid.isBlank() || token.length < 20) return
        functions.getHttpsCallable("registerDeviceToken").call(
            mapOf("token" to token, "platform" to "android")
        )
    }
}
