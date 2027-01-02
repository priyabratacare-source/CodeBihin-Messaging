const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { getAuth } = require("firebase-admin/auth");
const { FieldValue } = require("firebase-admin/firestore");
const {
  ACCOUNT_STATUS,
  TICKET_STATUS,
  getDb,
  assertOwner,
  getSystemSettings,
  writeAdminLog,
  sendSafeNotification,
} = require("./security");

const adminRecordLogin = onCall(async (request) => {
  const owner = assertOwner(request);
  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_LOGIN",
    targetUid: owner.uid,
  });
  return { ok: true, email: owner.token.email, uid: owner.uid };
});

const adminGetDashboardStats = onCall(async (request) => {
  assertOwner(request);
  const db = getDb();

  const [
    totalUsersSnap,
    approvedSnap,
    pendingSnap,
    blockedSnap,
    suspendedSnap,
    convSnap,
    openTicketsSnap,
    activeRestrictionsSnap,
    packetsSnap,
    backupsSnap,
  ] = await Promise.all([
    db.collection("users").count().get(),
    db.collection("users").where("accountStatus", "==", ACCOUNT_STATUS.APPROVED).count().get(),
    db.collection("users").where("accountStatus", "==", ACCOUNT_STATUS.PENDING_APPROVAL).count().get(),
    db.collection("users").where("accountStatus", "==", ACCOUNT_STATUS.BLOCKED).count().get(),
    db.collection("users").where("accountStatus", "==", ACCOUNT_STATUS.SUSPENDED).count().get(),
    db.collection("conversations").count().get(),
    db.collection("supportTickets").where("status", "in", [TICKET_STATUS.OPEN, TICKET_STATUS.IN_PROGRESS]).count().get(),
    db.collection("adminContactRestrictions").where("active", "==", true).count().get(),
    db.collection("phonePackets").count().get(),
    db.collection("backupRecords").count().get(),
  ]);

  return {
    totalUsers: totalUsersSnap.data().count,
    approvedUsers: approvedSnap.data().count,
    pendingRegistrations: pendingSnap.data().count,
    blockedAccounts: blockedSnap.data().count,
    suspendedAccounts: suspendedSnap.data().count,
    totalConversations: convSnap.data().count,
    openSupportTickets: openTicketsSnap.data().count,
    activeRestrictions: activeRestrictionsSnap.data().count,
    phonePacketBuckets: packetsSnap.data().count,
    backupRecords: backupsSnap.data().count,
  };
});

const adminApproveRegistration = onCall(async (request) => {
  const owner = assertOwner(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");

  const db = getDb();
  const userRef = db.collection("users").doc(targetUid);
  const snap = await userRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "User not found.");

  await Promise.all([
    userRef.set(
      {
        accountStatus: ACCOUNT_STATUS.APPROVED,
        approvedAt: FieldValue.serverTimestamp(),
        approvedByUid: owner.uid,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ),
    db.collection("publicProfiles").doc(targetUid).set(
      { accountStatus: ACCOUNT_STATUS.APPROVED, updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    ),
    db.collection("registrationRequests").doc(targetUid).set(
      {
        status: ACCOUNT_STATUS.APPROVED,
        reviewedByUid: owner.uid,
        reviewedByEmail: owner.token.email || "",
        reviewedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ),
  ]);

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_APPROVED_REGISTRATION",
    targetUid,
  });

  await sendSafeNotification(
    targetUid,
    "Welcome to CodeBihin",
    "Your CodeBihin account has been approved. You can now start messaging.",
    { type: "account_status", status: ACCOUNT_STATUS.APPROVED },
    "accountStatus"
  );

  return { ok: true, targetUid, accountStatus: ACCOUNT_STATUS.APPROVED };
});

const adminRejectRegistration = onCall(async (request) => {
  const owner = assertOwner(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const reason = String(request.data?.reason || "Registration rejected by administration.").trim().slice(0, 500);
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");

  const db = getDb();
  const userRef = db.collection("users").doc(targetUid);
  const snap = await userRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "User not found.");

  await Promise.all([
    userRef.set(
      {
        accountStatus: ACCOUNT_STATUS.REJECTED,
        rejectionReason: reason,
        rejectedAt: FieldValue.serverTimestamp(),
        rejectedByUid: owner.uid,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ),
    db.collection("publicProfiles").doc(targetUid).set(
      { accountStatus: ACCOUNT_STATUS.REJECTED, updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    ),
    db.collection("registrationRequests").doc(targetUid).set(
      {
        status: ACCOUNT_STATUS.REJECTED,
        reason,
        reviewedByUid: owner.uid,
        reviewedByEmail: owner.token.email || "",
        reviewedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ),
  ]);

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_REJECTED_REGISTRATION",
    targetUid,
    reason,
  });

  return { ok: true, targetUid, accountStatus: ACCOUNT_STATUS.REJECTED };
});

const adminUpdateSystemSettings = onCall(async (request) => {
  const owner = assertOwner(request);
  const current = await getSystemSettings();
  const incoming = request.data || {};
  const next = {
    requireApproval:
      typeof incoming.requireApproval === "boolean"
        ? incoming.requireApproval
        : current.requireApproval,
    registrationEnabled:
      typeof incoming.registrationEnabled === "boolean"
        ? incoming.registrationEnabled
        : current.registrationEnabled,
    messagingEnabled:
      typeof incoming.messagingEnabled === "boolean"
        ? incoming.messagingEnabled
        : current.messagingEnabled,
    maintenanceMode:
      typeof incoming.maintenanceMode === "boolean"
        ? incoming.maintenanceMode
        : current.maintenanceMode,
    updatedAt: FieldValue.serverTimestamp(),
  };

  // NOTE: Turning requireApproval OFF does NOT alter existing BLOCKED, SUSPENDED,
  // REJECTED, or PENDING accounts automatically. Only eligible new registrations qualify.
  await getDb().collection("systemSettings").doc("global").set(next, { merge: true });

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_UPDATED_SYSTEM_SETTINGS",
    metadata: {
      requireApproval: next.requireApproval,
      registrationEnabled: next.registrationEnabled,
      messagingEnabled: next.messagingEnabled,
      maintenanceMode: next.maintenanceMode,
    },
  });

  return { ok: true, settings: next };
});

const adminDeleteUserAccount = onCall(async (request) => {
  const owner = assertOwner(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const reason = String(request.data?.reason || "Deleted by owner.").trim().slice(0, 500);
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");
  if (targetUid === owner.uid) {
    throw new HttpsError("failed-precondition", "Owner cannot delete their own account.");
  }

  const db = getDb();
  const userRef = db.collection("users").doc(targetUid);
  const snap = await userRef.get();
  if (snap.exists) {
    const u = snap.data();
    const batch = db.batch();
    batch.delete(userRef);
    batch.delete(db.collection("publicProfiles").doc(targetUid));
    batch.delete(db.collection("registrationRequests").doc(targetUid));
    batch.delete(db.collection("deviceTokens").doc(targetUid));
    batch.delete(db.collection("driveConnections").doc(targetUid));
    if (u.phoneHash) {
      batch.delete(db.collection("phoneIndex").doc(u.phoneHash));
      if (u.phonePacket) {
        batch.delete(
          db.collection("phonePackets").doc(u.phonePacket).collection("entries").doc(u.phoneHash)
        );
      }
    }
    await batch.commit();
  }

  try {
    await getAuth().deleteUser(targetUid);
  } catch (err) {
    if (err.code !== "auth/user-not-found") {
      throw new HttpsError("internal", `Failed to delete auth account: ${err.message}`);
    }
  }

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_DELETED_USER",
    targetUid,
    reason,
  });

  return { ok: true, targetUid };
});

const adminClearConversation = onCall(async (request) => {
  const owner = assertOwner(request);
  const conversationId = String(request.data?.conversationId || "").trim();
  const reason = String(request.data?.reason || "Cleared by owner.").trim().slice(0, 500);
  if (!conversationId) throw new HttpsError("invalid-argument", "conversationId is required.");

  const db = getDb();
  const convRef = db.collection("conversations").doc(conversationId);
  const msgsSnap = await convRef.collection("messages").limit(500).get();
  const batch = db.batch();
  msgsSnap.docs.forEach((doc) => batch.delete(doc.ref));
  batch.set(
    convRef,
    {
      hasMessages: false,
      lastMessageCipher: null,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  await batch.commit();

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_CLEARED_CONVERSATION",
    targetUid: conversationId,
    reason,
    metadata: { deletedMessages: msgsSnap.size },
  });

  return { ok: true, conversationId, deletedMessages: msgsSnap.size };
});

const adminDeleteConversation = onCall(async (request) => {
  const owner = assertOwner(request);
  const conversationId = String(request.data?.conversationId || "").trim();
  const reason = String(request.data?.reason || "Deleted by owner.").trim().slice(0, 500);
  if (!conversationId) throw new HttpsError("invalid-argument", "conversationId is required.");

  const db = getDb();
  const convRef = db.collection("conversations").doc(conversationId);
  const msgsSnap = await convRef.collection("messages").limit(500).get();
  const batch = db.batch();
  msgsSnap.docs.forEach((doc) => batch.delete(doc.ref));
  batch.delete(convRef);
  await batch.commit();

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_DELETED_CONVERSATION",
    targetUid: conversationId,
    reason,
  });

  return { ok: true, conversationId };
});

const adminDeleteMessage = onCall(async (request) => {
  const owner = assertOwner(request);
  const conversationId = String(request.data?.conversationId || "").trim();
  const messageId = String(request.data?.messageId || "").trim();
  const reason = String(request.data?.reason || "Removed by owner.").trim().slice(0, 500);
  if (!conversationId || !messageId) {
    throw new HttpsError("invalid-argument", "conversationId and messageId are required.");
  }

  await getDb()
    .collection("conversations")
    .doc(conversationId)
    .collection("messages")
    .doc(messageId)
    .delete();

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_DELETED_MESSAGE",
    targetUid: conversationId,
    reason,
    metadata: { messageId },
  });

  return { ok: true, conversationId, messageId };
});

module.exports = {
  adminRecordLogin,
  adminGetDashboardStats,
  adminApproveRegistration,
  adminRejectRegistration,
  adminUpdateSystemSettings,
  adminDeleteUserAccount,
  adminClearConversation,
  adminDeleteConversation,
  adminDeleteMessage,
};
