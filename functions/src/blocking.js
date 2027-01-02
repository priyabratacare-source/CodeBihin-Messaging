const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { getAuth } = require("firebase-admin/auth");
const { FieldValue } = require("firebase-admin/firestore");
const {
  ACCOUNT_STATUS,
  getDb,
  sortedPairId,
  blockDocId,
  assertApprovedUser,
  assertOwner,
  writeAdminLog,
  sendSafeNotification,
} = require("./security");

/**
 * Directional user block: A blocks B -> B cannot send messages or initiate conversations with A.
 * Does NOT notify B that they were blocked.
 */
const blockUser = onCall(async (request) => {
  const { uid, auth } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const targetUid = String(request.data?.targetUid || "").trim();
  const reason = String(request.data?.reason || "").trim().slice(0, 300);

  if (!targetUid || targetUid === uid) {
    throw new HttpsError("invalid-argument", "Please select a valid user to block.");
  }

  const db = getDb();
  const targetSnap = await db.collection("users").doc(targetUid).get();
  if (!targetSnap.exists) {
    throw new HttpsError("not-found", "User not found.");
  }

  const docId = blockDocId(uid, targetUid);
  const blockRef = db.collection("userBlocks").doc(docId);

  await db.runTransaction(async (tx) => {
    const existing = await tx.get(blockRef);
    if (existing.exists && existing.data().active === true) {
      // Idempotent — prevent duplicate active block records
      return;
    }
    tx.set(blockRef, {
      blockerUid: uid,
      blockedUid: targetUid,
      blockedDisplayName: targetSnap.data().displayName || "CodeBihin User",
      active: true,
      reason,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
  });

  await writeAdminLog({
    actorUid: uid,
    actorEmail: auth.token.email || "",
    action: "USER_BLOCKED_USER",
    targetUid,
    reason,
  });

  return { ok: true, blockedUid: targetUid, active: true };
});

const unblockUser = onCall(async (request) => {
  const { uid, auth } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const targetUid = String(request.data?.targetUid || "").trim();
  if (!targetUid || targetUid === uid) {
    throw new HttpsError("invalid-argument", "Invalid target user.");
  }

  const db = getDb();
  const blockRef = db.collection("userBlocks").doc(blockDocId(uid, targetUid));
  const snap = await blockRef.get();
  if (!snap.exists || snap.data().blockerUid !== uid) {
    return { ok: true, blockedUid: targetUid, active: false };
  }

  await blockRef.set(
    {
      active: false,
      unblockedAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await writeAdminLog({
    actorUid: uid,
    actorEmail: auth.token.email || "",
    action: "USER_UNBLOCKED_USER",
    targetUid,
  });

  return { ok: true, blockedUid: targetUid, active: false };
});

/**
 * Owner-level account block: updates status to BLOCKED, revokes refresh tokens,
 * records history in adminAccountBlocks and adminLogs.
 */
const adminBlockAccount = onCall(async (request) => {
  const owner = assertOwner(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const reason = String(request.data?.reason || "Blocked by administration.").trim().slice(0, 500);

  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");
  if (targetUid === owner.uid) {
    throw new HttpsError("failed-precondition", "Owner cannot block their own account.");
  }

  const db = getDb();
  const userRef = db.collection("users").doc(targetUid);
  const userSnap = await userRef.get();
  if (!userSnap.exists) throw new HttpsError("not-found", "User account not found.");

  const prevStatus = userSnap.data().accountStatus || ACCOUNT_STATUS.PENDING_APPROVAL;
  const nowMs = Date.now();

  await db.runTransaction(async (tx) => {
    tx.set(
      userRef,
      {
        accountStatus: ACCOUNT_STATUS.BLOCKED,
        previousAccountStatus:
          prevStatus === ACCOUNT_STATUS.BLOCKED
            ? userSnap.data().previousAccountStatus || ACCOUNT_STATUS.PENDING_APPROVAL
            : prevStatus,
        blockReason: reason,
        blockedAt: FieldValue.serverTimestamp(),
        blockedByUid: owner.uid,
        blockedByEmail: owner.token.email || "",
        tokensInvalidBeforeMs: nowMs,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(
      db.collection("publicProfiles").doc(targetUid),
      { accountStatus: ACCOUNT_STATUS.BLOCKED, updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    );

    tx.set(
      db.collection("adminAccountBlocks").doc(targetUid),
      {
        uid: targetUid,
        userEmail: userSnap.data().email || "",
        displayName: userSnap.data().displayName || "",
        active: true,
        action: "BLOCK",
        reason,
        previousStatus: prevStatus,
        adminUid: owner.uid,
        adminEmail: owner.token.email || "",
        blockedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(db.collection("adminAccountBlocks").doc(targetUid).collection("history").doc(), {
      action: "BLOCK",
      reason,
      previousStatus: prevStatus,
      adminUid: owner.uid,
      adminEmail: owner.token.email || "",
      createdAt: FieldValue.serverTimestamp(),
    });
  });

  // Revoke Firebase Auth refresh tokens so existing sessions cannot mint new ID tokens
  try {
    await getAuth().revokeRefreshTokens(targetUid);
  } catch (err) {
    // Log warning without failing block state already enforced in Firestore
    console.warn("revokeRefreshTokens warning:", err.message);
  }

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_BLOCKED_ACCOUNT",
    targetUid,
    reason,
    metadata: { previousStatus: prevStatus },
  });

  return { ok: true, targetUid, accountStatus: ACCOUNT_STATUS.BLOCKED };
});

/**
 * Owner-level account unblock. Does NOT auto-approve PENDING_APPROVAL or REJECTED accounts!
 */
const adminUnblockAccount = onCall(async (request) => {
  const owner = assertOwner(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const reason = String(request.data?.reason || "Unblocked by administration.").trim().slice(0, 500);
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");

  const db = getDb();
  const userRef = db.collection("users").doc(targetUid);
  const userSnap = await userRef.get();
  if (!userSnap.exists) throw new HttpsError("not-found", "User account not found.");

  const prev = userSnap.data().previousAccountStatus;
  // Never auto-approve unapproved accounts on unblock
  const restoredStatus = [
    ACCOUNT_STATUS.APPROVED,
    ACCOUNT_STATUS.REJECTED,
    ACCOUNT_STATUS.PENDING_APPROVAL,
    ACCOUNT_STATUS.SUSPENDED,
  ].includes(prev)
    ? prev
    : ACCOUNT_STATUS.PENDING_APPROVAL;

  await db.runTransaction(async (tx) => {
    tx.set(
      userRef,
      {
        accountStatus: restoredStatus,
        blockReason: "",
        unblockedAt: FieldValue.serverTimestamp(),
        unblockedByUid: owner.uid,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
    tx.set(
      db.collection("publicProfiles").doc(targetUid),
      { accountStatus: restoredStatus, updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    );
    tx.set(
      db.collection("adminAccountBlocks").doc(targetUid),
      {
        active: false,
        action: "UNBLOCK",
        restoredStatus,
        unblockReason: reason,
        adminUid: owner.uid,
        adminEmail: owner.token.email || "",
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
    tx.set(db.collection("adminAccountBlocks").doc(targetUid).collection("history").doc(), {
      action: "UNBLOCK",
      reason,
      restoredStatus,
      adminUid: owner.uid,
      adminEmail: owner.token.email || "",
      createdAt: FieldValue.serverTimestamp(),
    });
  });

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_UNBLOCKED_ACCOUNT",
    targetUid,
    reason,
    metadata: { restoredStatus },
  });

  await sendSafeNotification(
    targetUid,
    "CodeBihin Account Update",
    "Your account status has been updated by administration.",
    { type: "account_status", status: restoredStatus },
    "accountStatus"
  );

  return { ok: true, targetUid, accountStatus: restoredStatus };
});

const adminSuspendAccount = onCall(async (request) => {
  const owner = assertOwner(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const reason = String(request.data?.reason || "Suspended by administration.").trim().slice(0, 500);
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");
  if (targetUid === owner.uid) {
    throw new HttpsError("failed-precondition", "Owner cannot suspend their own account.");
  }

  const db = getDb();
  const userRef = db.collection("users").doc(targetUid);
  const snap = await userRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "User not found.");

  const prevStatus = snap.data().accountStatus || ACCOUNT_STATUS.PENDING_APPROVAL;
  await userRef.set(
    {
      accountStatus: ACCOUNT_STATUS.SUSPENDED,
      previousAccountStatus: prevStatus,
      suspendReason: reason,
      tokensInvalidBeforeMs: Date.now(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  await db.collection("publicProfiles").doc(targetUid).set(
    { accountStatus: ACCOUNT_STATUS.SUSPENDED, updatedAt: FieldValue.serverTimestamp() },
    { merge: true }
  );
  try {
    await getAuth().revokeRefreshTokens(targetUid);
  } catch (err) {
    console.warn("revokeRefreshTokens warning:", err.message);
  }

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_SUSPENDED_ACCOUNT",
    targetUid,
    reason,
    metadata: { previousStatus: prevStatus },
  });

  return { ok: true, targetUid, accountStatus: ACCOUNT_STATUS.SUSPENDED };
});

const adminReactivateAccount = onCall(async (request) => {
  const owner = assertOwner(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const reason = String(request.data?.reason || "Reactivated by administration.").trim().slice(0, 500);
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");

  const db = getDb();
  const userRef = db.collection("users").doc(targetUid);
  const snap = await userRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "User not found.");

  const prev = snap.data().previousAccountStatus;
  const restoredStatus = [
    ACCOUNT_STATUS.APPROVED,
    ACCOUNT_STATUS.PENDING_APPROVAL,
    ACCOUNT_STATUS.REJECTED,
  ].includes(prev)
    ? prev
    : ACCOUNT_STATUS.PENDING_APPROVAL;

  await userRef.set(
    {
      accountStatus: restoredStatus,
      suspendReason: "",
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  await db.collection("publicProfiles").doc(targetUid).set(
    { accountStatus: restoredStatus, updatedAt: FieldValue.serverTimestamp() },
    { merge: true }
  );

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_REACTIVATED_ACCOUNT",
    targetUid,
    reason,
    metadata: { restoredStatus },
  });

  return { ok: true, targetUid, accountStatus: restoredStatus };
});

/**
 * Mutual owner contact restriction: A <-> B.
 */
const adminCreateContactRestriction = onCall(async (request) => {
  const owner = assertOwner(request);
  const userAUid = String(request.data?.userAUid || "").trim();
  const userBUid = String(request.data?.userBUid || "").trim();
  const reason = String(request.data?.reason || "Administrative restriction.").trim().slice(0, 500);

  if (!userAUid || !userBUid || userAUid === userBUid) {
    throw new HttpsError("invalid-argument", "Select two distinct users.");
  }

  const db = getDb();
  const [snapA, snapB] = await Promise.all([
    db.collection("users").doc(userAUid).get(),
    db.collection("users").doc(userBUid).get(),
  ]);
  if (!snapA.exists || !snapB.exists) {
    throw new HttpsError("not-found", "One or both users do not exist.");
  }

  const pairId = sortedPairId(userAUid, userBUid);
  const ref = db.collection("adminContactRestrictions").doc(pairId);

  await ref.set(
    {
      pairId,
      participants: [userAUid, userBUid].sort(),
      userAUid,
      userAName: snapA.data().displayName || "User",
      userBUid,
      userBName: snapB.data().displayName || "User",
      active: true,
      reason,
      adminUid: owner.uid,
      adminEmail: owner.token.email || "",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await ref.collection("history").add({
    action: "RESTRICT",
    reason,
    adminUid: owner.uid,
    adminEmail: owner.token.email || "",
    createdAt: FieldValue.serverTimestamp(),
  });

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_CREATED_CONTACT_RESTRICTION",
    targetUid: pairId,
    reason,
    metadata: { userAUid, userBUid },
  });

  return { ok: true, pairId, active: true };
});

const adminRemoveContactRestriction = onCall(async (request) => {
  const owner = assertOwner(request);
  const pairId = String(request.data?.pairId || "").trim();
  const reason = String(request.data?.reason || "Restriction lifted.").trim().slice(0, 500);
  if (!pairId) throw new HttpsError("invalid-argument", "pairId is required.");

  const db = getDb();
  const ref = db.collection("adminContactRestrictions").doc(pairId);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError("not-found", "Restriction not found.");

  await ref.set(
    {
      active: false,
      removedReason: reason,
      removedByUid: owner.uid,
      removedAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  await ref.collection("history").add({
    action: "REMOVE_RESTRICTION",
    reason,
    adminUid: owner.uid,
    adminEmail: owner.token.email || "",
    createdAt: FieldValue.serverTimestamp(),
  });

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_REMOVED_CONTACT_RESTRICTION",
    targetUid: pairId,
    reason,
  });

  return { ok: true, pairId, active: false };
});

module.exports = {
  blockUser,
  unblockUser,
  adminBlockAccount,
  adminUnblockAccount,
  adminSuspendAccount,
  adminReactivateAccount,
  adminCreateContactRestriction,
  adminRemoveContactRestriction,
};
