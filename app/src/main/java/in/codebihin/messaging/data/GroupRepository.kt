package `in`.codebihin.messaging.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * 100% Free Spark-tier Firestore Repository for WhatsApp-style Groups.
 * Preserves existing 1-to-1 messaging completely untouched.
 */
class GroupRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private val myUid: String get() = auth.currentUser?.uid.orEmpty()

    suspend fun createGroup(
        name: String,
        description: String,
        selectedMembers: List<DirectoryUser>,
        creatorName: String,
        privacy: String = "PRIVATE"
    ): GroupItem {
        val uid = myUid
        require(uid.isNotBlank()) { "Please sign in first." }
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "Group name is required." }

        val groupRef = db.collection("groups").document()
        val groupId = groupRef.id
        val now = System.currentTimeMillis()

        val groupData = mapOf(
            "groupId" to groupId,
            "name" to cleanName,
            "description" to description.trim(),
            "photoUrl" to "",
            "ownerId" to uid,
            "privacy" to privacy,
            "memberIds" to listOf(uid),
            "memberCount" to 1,
            "messagePermission" to "EVERYONE",
            "infoPermission" to "ADMINS_ONLY",
            "inviteLinkEnabled" to true,
            "requireJoinApproval" to false,
            "lastMessagePreview" to "Group created",
            "lastSenderName" to creatorName,
            "lastMessageAtMs" to now,
            "createdAtMs" to now,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        // Atomic 2-doc creation: group with [creator] + OWNER member doc (stays well below 20-lookup batch limit)
        val createBatch = db.batch()
        createBatch.set(groupRef, groupData)
        createBatch.set(
            groupRef.collection("members").document(uid),
            mapOf(
                "userId" to uid,
                "displayName" to creatorName.ifBlank { "Owner" },
                "photoUrl" to "",
                "role" to GroupRole.OWNER.raw,
                "status" to "ACTIVE",
                "muted" to false,
                "restricted" to false,
                "joinedAtMs" to now
            )
        )
        createBatch.commit().await()

        // System welcome message + audit
        sendMessage(groupId, "Group \"$cleanName\" created by $creatorName", creatorName, messageType = "SYSTEM")
        logAudit(groupId, "GROUP_CREATED", uid, "Created group $cleanName")

        // Add selected members individually in atomic 2-doc batches (member doc + group memberIds/memberCount/lastMemberOpUid)
        val addedIds = mutableListOf(uid)
        for (member in selectedMembers) {
            if (member.uid == uid || member.uid in addedIds) continue
            runCatching {
                addMember(groupId, member)
                addedIds.add(member.uid)
            }
        }

        return GroupItem(
            groupId = groupId,
            name = cleanName,
            description = description.trim(),
            ownerId = uid,
            createdAtMs = now,
            privacy = privacy,
            memberCount = addedIds.size,
            memberIds = addedIds,
            lastMessagePreview = "Group created",
            lastMessageAtMs = now
        )
    }

    suspend fun listMyGroups(): List<GroupItem> {
        val uid = myUid
        if (uid.isBlank()) return emptyList()
        val snap = db.collection("groups")
            .whereArrayContains("memberIds", uid)
            .get().await()
        return snap.documents.mapNotNull { doc ->
            if (doc.getBoolean("deleted") == true) return@mapNotNull null
            GroupItem(
                groupId = doc.id,
                name = doc.getString("name").orEmpty(),
                description = doc.getString("description").orEmpty(),
                photoUrl = doc.getString("photoUrl").orEmpty(),
                ownerId = doc.getString("ownerId").orEmpty(),
                createdAtMs = doc.getLong("createdAtMs") ?: 0L,
                privacy = doc.getString("privacy") ?: "PRIVATE",
                memberCount = (doc.getLong("memberCount") ?: 1L).toInt(),
                memberIds = (doc.get("memberIds") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                messagePermission = doc.getString("messagePermission") ?: "EVERYONE",
                infoPermission = doc.getString("infoPermission") ?: "ADMINS_ONLY",
                inviteLinkEnabled = doc.getBoolean("inviteLinkEnabled") ?: true,
                requireJoinApproval = doc.getBoolean("requireJoinApproval") ?: false,
                lastMessagePreview = doc.getString("lastMessagePreview").orEmpty(),
                lastMessageAtMs = doc.getLong("lastMessageAtMs") ?: 0L,
                lastSenderName = doc.getString("lastSenderName").orEmpty()
            )
        }.sortedByDescending { it.lastMessageAtMs }
    }

    fun observeMessages(groupId: String): Flow<List<GroupMessage>> = callbackFlow {
        val reg = db.collection("groups").document(groupId)
            .collection("messages")
            .orderBy("createdAtMs", Query.Direction.ASCENDING)
            .limitToLast(150)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    close(err)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.map { doc ->
                    val rawReactions = (doc.get("reactions") as? Map<*, *>)?.entries
                        ?.associate { (k, v) -> k.toString() to v.toString() }
                        ?: emptyMap()
                    GroupMessage(
                        messageId = doc.id,
                        senderId = doc.getString("senderId").orEmpty(),
                        senderName = doc.getString("senderName").orEmpty(),
                        messageType = doc.getString("messageType") ?: "TEXT",
                        text = doc.getString("text").orEmpty(),
                        mediaUrl = doc.getString("mediaUrl").orEmpty(),
                        replyToId = doc.getString("replyToId").orEmpty(),
                        replyToText = doc.getString("replyToText").orEmpty(),
                        reactions = rawReactions,
                        pinned = doc.getBoolean("pinned") ?: false,
                        edited = doc.getBoolean("edited") ?: false,
                        deletedForEveryone = doc.getBoolean("deletedForEveryone") ?: false,
                        latitude = doc.getDouble("latitude"),
                        longitude = doc.getDouble("longitude"),
                        status = doc.getString("status") ?: "SENT",
                        createdAtMs = doc.getLong("createdAtMs") ?: 0L
                    )
                } ?: emptyList()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun sendMessage(
        groupId: String,
        text: String,
        senderName: String,
        messageType: String = "TEXT",
        mediaUrl: String = "",
        replyToId: String = "",
        replyToText: String = "",
        latitude: Double? = null,
        longitude: Double? = null
    ) {
        val uid = myUid
        if (uid.isBlank() || (text.isBlank() && mediaUrl.isBlank())) return
        val now = System.currentTimeMillis()
        val msgRef = db.collection("groups").document(groupId).collection("messages").document()
        val data = hashMapOf<String, Any?>(
            "senderId" to uid,
            "senderName" to senderName,
            "messageType" to messageType,
            "text" to text.trim(),
            "mediaUrl" to mediaUrl.trim(),
            "replyToId" to replyToId,
            "replyToText" to replyToText,
            "reactions" to emptyMap<String, String>(),
            "pinned" to false,
            "edited" to false,
            "deletedForEveryone" to false,
            "status" to "SENT",
            "createdAtMs" to now
        )
        if (latitude != null && longitude != null) {
            data["latitude"] = latitude
            data["longitude"] = longitude
        }
        msgRef.set(data).await()
        db.collection("groups").document(groupId).update(
            mapOf(
                "lastMessagePreview" to when (messageType) {
                    "LOCATION" -> "📍 Location shared"
                    "STICKER" -> "Sticker"
                    else -> text.trim().take(80)
                },
                "lastSenderName" to senderName,
                "lastMessageAtMs" to now,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun toggleReaction(groupId: String, messageId: String, emoji: String, currentReactions: Map<String, String>) {
        val uid = myUid
        if (uid.isBlank()) return
        val updated = currentReactions.toMutableMap()
        if (updated[uid] == emoji) updated.remove(uid) else updated[uid] = emoji
        db.collection("groups").document(groupId)
            .collection("messages").document(messageId)
            .update("reactions", updated).await()
    }

    suspend fun deleteMessageForEveryone(groupId: String, messageId: String) {
        db.collection("groups").document(groupId)
            .collection("messages").document(messageId)
            .update(
                mapOf(
                    "deletedForEveryone" to true,
                    "text" to "This message was deleted",
                    "mediaUrl" to "",
                    "latitude" to null,
                    "longitude" to null
                )
            ).await()
    }

    suspend fun listMembers(groupId: String): List<GroupMember> {
        val snap = db.collection("groups").document(groupId).collection("members").get().await()
        return snap.documents.map { doc ->
            GroupMember(
                userId = doc.id,
                displayName = doc.getString("displayName").orEmpty(),
                photoUrl = doc.getString("photoUrl").orEmpty(),
                role = GroupRole.from(doc.getString("role")),
                status = doc.getString("status") ?: "ACTIVE",
                joinedAtMs = doc.getLong("joinedAtMs") ?: 0L,
                muted = doc.getBoolean("muted") ?: false,
                restricted = doc.getBoolean("restricted") ?: false
            )
        }.sortedWith(compareBy({ it.role.ordinal }, { it.displayName }))
    }

    suspend fun getGroup(groupId: String): GroupItem? {
        val doc = db.collection("groups").document(groupId).get().await()
        if (!doc.exists()) return null
        return GroupItem(
            groupId = doc.id,
            name = doc.getString("name").orEmpty(),
            description = doc.getString("description").orEmpty(),
            photoUrl = doc.getString("photoUrl").orEmpty(),
            ownerId = doc.getString("ownerId").orEmpty(),
            createdAtMs = doc.getLong("createdAtMs") ?: 0L,
            privacy = doc.getString("privacy") ?: "PRIVATE",
            memberCount = (doc.getLong("memberCount") ?: 1L).toInt(),
            memberIds = (doc.get("memberIds") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        )
    }

    suspend fun addMember(groupId: String, user: DirectoryUser) {
        val gRef = db.collection("groups").document(groupId)
        val mRef = gRef.collection("members").document(user.uid)
        val existing = mRef.get().await()
        if (existing.exists()) return
        val batch = db.batch()
        batch.set(
            mRef,
            mapOf(
                "userId" to user.uid,
                "displayName" to user.displayName,
                "photoUrl" to user.photoUrl,
                "role" to GroupRole.MEMBER.raw,
                "status" to "ACTIVE",
                "muted" to false,
                "restricted" to false,
                "joinedAtMs" to System.currentTimeMillis()
            )
        )
        batch.update(
            gRef,
            mapOf(
                "memberIds" to FieldValue.arrayUnion(user.uid),
                "memberCount" to FieldValue.increment(1),
                "lastMemberOpUid" to user.uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
        logAudit(groupId, "MEMBER_ADDED", user.uid, "Added ${user.displayName}")
    }

    suspend fun updateMemberRole(groupId: String, targetUid: String, newRole: GroupRole) {
        db.collection("groups").document(groupId)
            .collection("members").document(targetUid)
            .update("role", newRole.raw).await()
        logAudit(groupId, "ROLE_CHANGED", targetUid, "Set role to ${newRole.raw}")
    }

    suspend fun restrictMember(groupId: String, targetUid: String, restricted: Boolean) {
        db.collection("groups").document(groupId)
            .collection("members").document(targetUid)
            .update(
                mapOf(
                    "restricted" to restricted,
                    "role" to if (restricted) GroupRole.RESTRICTED.raw else GroupRole.MEMBER.raw
                )
            ).await()
        logAudit(groupId, if (restricted) "MEMBER_RESTRICTED" else "MEMBER_UNRESTRICTED", targetUid, "Restricted=$restricted")
    }

    suspend fun removeMember(groupId: String, targetUid: String) {
        val gRef = db.collection("groups").document(groupId)
        // Log audit BEFORE atomic 2-doc batch so non-admin self-leave succeeds under Firestore rules
        logAudit(groupId, if (targetUid == myUid) "MEMBER_LEFT" else "MEMBER_REMOVED", targetUid, if (targetUid == myUid) "Left group" else "Removed from group")
        val updates = mutableMapOf<String, Any>(
            "memberIds" to FieldValue.arrayRemove(targetUid),
            "memberCount" to FieldValue.increment(-1),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (targetUid != myUid) {
            updates["lastMemberOpUid"] = targetUid
        }
        val batch = db.batch()
        batch.update(gRef, updates)
        batch.delete(gRef.collection("members").document(targetUid))
        batch.commit().await()
    }

    suspend fun reportGroup(groupId: String, reason: String) {
        logAudit(groupId, "GROUP_REPORTED", groupId, reason.ifBlank { "Reported by member" }.take(300))
    }

    suspend fun transferOwnership(groupId: String, newOwnerUid: String) {
        val uid = myUid
        if (uid.isBlank() || uid == newOwnerUid) return
        val gRef = db.collection("groups").document(groupId)
        val batch = db.batch()
        batch.update(gRef, mapOf("ownerId" to newOwnerUid, "updatedAt" to FieldValue.serverTimestamp()))
        batch.update(gRef.collection("members").document(newOwnerUid), mapOf("role" to GroupRole.OWNER.raw, "restricted" to false))
        batch.update(gRef.collection("members").document(uid), mapOf("role" to GroupRole.ADMIN.raw))
        batch.commit().await()
        logAudit(groupId, "OWNERSHIP_TRANSFERRED", newOwnerUid, "Transferred group ownership")
    }

    suspend fun deleteGroup(groupId: String) {
        db.collection("groups").document(groupId)
            .update(mapOf("deleted" to true, "updatedAt" to FieldValue.serverTimestamp()))
            .await()
    }

    suspend fun createInviteLink(groupId: String): String {
        val token = UUID.randomUUID().toString().replace("-", "").take(16)
        db.collection("groups").document(groupId).collection("invitations").document(token).set(
            mapOf(
                "token" to token,
                "active" to true,
                "maxUses" to 0,
                "useCount" to 0,
                "createdBy" to myUid,
                "createdAtMs" to System.currentTimeMillis()
            )
        ).await()
        return "https://codebihin.in/join/$groupId?token=$token"
    }

    suspend fun leaveGroup(groupId: String) {
        val uid = myUid
        if (uid.isBlank()) return
        removeMember(groupId, uid)
    }

    private suspend fun logAudit(groupId: String, action: String, targetUid: String, note: String) {
        try {
            db.collection("groups").document(groupId).collection("auditLogs").add(
                mapOf(
                    "actorUid" to myUid,
                    "action" to action,
                    "targetUid" to targetUid,
                    "note" to note,
                    "createdAtMs" to System.currentTimeMillis()
                )
            ).await()
        } catch (_: Exception) {
            // Non-blocking audit log
        }
    }
}
