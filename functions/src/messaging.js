const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { FieldValue } = require("firebase-admin/firestore");
const {
  ACCOUNT_STATUS,
  getDb,
  sortedPairId,
  assertApprovedUser,
  checkCommunicationRestriction,
  sendSafeNotification,
} = require("./security");
const { encryptMessageEnvelope, decryptMessageEnvelope } = require("./kmsCrypto");

/**
 * Starts or retrieves a 1:1 conversation between two approved users.
 * Enforces owner mutual contact restrictions and directional user blocks.
 */
const createOrGetConversation = onCall(async (request) => {
  const { uid } = await assertApprovedUser(request, { allowMessagingDisabled: false });
  const peerUid = String(request.data?.peerUid || "").trim();

  if (!peerUid || peerUid === uid) {
    throw new HttpsError("invalid-argument", "Select a valid recipient.");
  }

  const db = getDb();
  const peerSnap = await db.collection("users").doc(peerUid).get();
  if (!peerSnap.exists) {
    throw new HttpsError("not-found", "Recipient account not found.");
  }
  if (peerSnap.data().accountStatus !== ACCOUNT_STATUS.APPROVED) {
    throw new HttpsError("permission-denied", "Recipient is not eligible for messaging.");
  }

  const restriction = await checkCommunicationRestriction(uid, peerUid);
  if (!restriction.allowed) {
    throw new HttpsError("permission-denied", restriction.message);
  }

  const conversationId = sortedPairId(uid, peerUid);
  const convRef = db.collection("conversations").doc(conversationId);
  const convSnap = await convRef.get();

  if (!convSnap.exists) {
    await convRef.set({
      conversationId,
      participants: [uid, peerUid].sort(),
      participantInfo: {
        [uid]: {
          displayName: request.data?.senderDisplayName || "User",
          unreadCount: 0,
          clearedAtMs: 0,
          deleted: false,
        },
        [peerUid]: {
          displayName: peerSnap.data().displayName || "User",
          unreadCount: 0,
          clearedAtMs: 0,
          deleted: false,
        },
      },
      type: "direct",
      hasMessages: false,
      lastMessageCipher: null,
      lastSenderUid: "",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
  } else {
    // Re-open if caller previously deleted it locally
    await convRef.set(
      {
        [`participantInfo.${uid}.deleted`]: false,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
  }

  return {
    conversationId,
    peerUid,
    peerName: peerSnap.data().displayName || "CodeBihin User",
    peerPhotoDriveId: peerSnap.data().drivePhotoFileId || "",
  };
});

/**
 * Encrypts message with Cloud KMS envelope encryption and stores ONLY ciphertext
 * in Firestore. Plaintext is never written to Firestore message documents.
 * Sends privacy-safe FCM notification without sensitive message plaintext.
 */
const sendEncryptedMessage = onCall(async (request) => {
  const { uid, user } = await assertApprovedUser(request, { allowMessagingDisabled: false });
  const peerUid = String(request.data?.peerUid || "").trim();
  const text = String(request.data?.text || "").trim();

  if (!peerUid || peerUid === uid) {
    throw new HttpsError("invalid-argument", "Invalid recipient.");
  }
  if (!text || text.length > 4000) {
    throw new HttpsError("invalid-argument", "Message must be between 1 and 4000 characters.");
  }

  const db = getDb();
  const peerSnap = await db.collection("users").doc(peerUid).get();
  if (!peerSnap.exists || peerSnap.data().accountStatus !== ACCOUNT_STATUS.APPROVED) {
    throw new HttpsError("permission-denied", "Recipient cannot receive messages right now.");
  }

  const restriction = await checkCommunicationRestriction(uid, peerUid);
  if (!restriction.allowed) {
    throw new HttpsError("permission-denied", restriction.message);
  }

  const conversationId = sortedPairId(uid, peerUid);
  const convRef = db.collection("conversations").doc(conversationId);
  const msgRef = convRef.collection("messages").doc();
  const aadContext = `codebihin:${conversationId}:${msgRef.id}`;

  // Encrypt before writing to Firestore
  const envelope = await encryptMessageEnvelope(text, aadContext);
  const nowMs = Date.now();

  await db.runTransaction(async (tx) => {
    const convSnap = await tx.get(convRef);
    const existingInfo = convSnap.exists ? convSnap.data().participantInfo || {} : {};
    const peerUnread = Number(existingInfo[peerUid]?.unreadCount || 0) + 1;

    tx.set(msgRef, {
      messageId: msgRef.id,
      conversationId,
      senderUid: uid,
      recipientUid: peerUid,
      status: "DELIVERED", // Server accepted & persisted ciphertext
      readBy: [uid],
      deliveredAt: FieldValue.serverTimestamp(),
      createdAt: FieldValue.serverTimestamp(),
      createdAtMs: nowMs,
      encryption: envelope,
    });

    tx.set(
      convRef,
      {
        conversationId,
        participants: [uid, peerUid].sort(),
        type: "direct",
        hasMessages: true,
        lastMessageCipher: envelope,
        lastSenderUid: uid,
        lastMessageAt: FieldValue.serverTimestamp(),
        lastMessageAtMs: nowMs,
        updatedAt: FieldValue.serverTimestamp(),
        [`participantInfo.${uid}.displayName`]: user.displayName || "User",
        [`participantInfo.${uid}.deleted`]: false,
        [`participantInfo.${uid}.unreadCount`]: 0,
        [`participantInfo.${peerUid}.displayName`]: peerSnap.data().displayName || "User",
        [`participantInfo.${peerUid}.deleted`]: false,
        [`participantInfo.${peerUid}.unreadCount`]: peerUnread,
      },
      { merge: true }
    );
  });

  // Privacy-safe FCM notification — NO plaintext message content in payload
  await sendSafeNotification(
    peerUid,
    "CodeBihin",
    "You have a new message",
    { type: "message", conversationId },
    "messages"
  );

  return {
    ok: true,
    conversationId,
    messageId: msgRef.id,
    status: "DELIVERED",
    createdAtMs: nowMs,
  };
});

/**
 * Returns the caller's conversations with server-decrypted last message previews
 * and peer online status (NO private phone numbers exposed).
 */
const listConversations = onCall(async (request) => {
  const { uid } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const db = getDb();

  const snap = await db
    .collection("conversations")
    .where("participants", "array-contains", uid)
    .orderBy("updatedAt", "desc")
    .limit(100)
    .get();

  const items = [];
  for (const doc of snap.docs) {
    const data = doc.data();
    const myInfo = data.participantInfo?.[uid] || {};
    if (myInfo.deleted === true) continue;

    const peerUid = (data.participants || []).find((p) => p !== uid);
    if (!peerUid) continue;

    const [peerSnap, restriction] = await Promise.all([
      db.collection("users").doc(peerUid).get(),
      checkCommunicationRestriction(uid, peerUid),
    ]);

    let preview = "";
    if (data.lastMessageCipher && (data.lastMessageAtMs || 0) > (myInfo.clearedAtMs || 0)) {
      try {
        preview = await decryptMessageEnvelope(data.lastMessageCipher);
      } catch {
        preview = "[Encrypted message]";
      }
    }

    const peer = peerSnap.exists ? peerSnap.data() : {};
    items.push({
      conversationId: doc.id,
      peerUid,
      peerName: peer.displayName || data.participantInfo?.[peerUid]?.displayName || "CodeBihin User",
      peerPhotoDriveId: peer.drivePhotoFileId || "",
      peerOnline: Boolean(peer.online),
      peerLastSeenMs: Number(peer.lastSeenMs || 0),
      lastMessagePreview: preview.slice(0, 120),
      lastSenderUid: data.lastSenderUid || "",
      lastMessageAtMs: Number(data.lastMessageAtMs || 0),
      unreadCount: Number(myInfo.unreadCount || 0),
      restricted: !restriction.allowed,
      restrictionReason: restriction.reason || "",
      blockedByMe: Boolean(restriction.senderHasBlockedRecipient),
    });
  }

  return { conversations: items };
});

/**
 * Fetches & decrypts messages for an authorized conversation participant.
 */
const getConversationMessages = onCall(async (request) => {
  const { uid } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const conversationId = String(request.data?.conversationId || "").trim();
  const limitCount = Math.min(Math.max(Number(request.data?.limit || 100), 1), 250);

  if (!conversationId) throw new HttpsError("invalid-argument", "conversationId is required.");

  const db = getDb();
  const convRef = db.collection("conversations").doc(conversationId);
  const convSnap = await convRef.get();
  if (!convSnap.exists) return { messages: [], restricted: false };

  const conv = convSnap.data();
  if (!(conv.participants || []).includes(uid)) {
    throw new HttpsError("permission-denied", "You are not a participant in this conversation.");
  }

  const peerUid = (conv.participants || []).find((p) => p !== uid);
  const clearedAtMs = Number(conv.participantInfo?.[uid]?.clearedAtMs || 0);

  const [msgSnap, restriction, peerSnap] = await Promise.all([
    convRef.collection("messages").orderBy("createdAtMs", "asc").limitToLast(limitCount).get(),
    peerUid ? checkCommunicationRestriction(uid, peerUid) : Promise.resolve({ allowed: true }),
    peerUid ? db.collection("users").doc(peerUid).get() : Promise.resolve(null),
  ]);

  const messages = [];
  for (const d of msgSnap.docs) {
    const m = d.data();
    if (Number(m.createdAtMs || 0) <= clearedAtMs) continue;
    let text = "[Encrypted message]";
    try {
      text = await decryptMessageEnvelope(m.encryption);
    } catch {
      text = "[Unable to decrypt message]";
    }
    messages.push({
      messageId: d.id,
      senderUid: m.senderUid,
      recipientUid: m.recipientUid,
      text,
      status: (m.readBy || []).includes(peerUid) ? "READ" : m.status || "DELIVERED",
      createdAtMs: Number(m.createdAtMs || 0),
    });
  }

  const peer = peerSnap && peerSnap.exists ? peerSnap.data() : {};
  return {
    messages,
    restricted: !restriction.allowed,
    restrictionReason: restriction.reason || "",
    blockedByMe: Boolean(restriction.senderHasBlockedRecipient),
    peerOnline: Boolean(peer.online),
    peerLastSeenMs: Number(peer.lastSeenMs || 0),
  };
});

const markConversationRead = onCall(async (request) => {
  const { uid } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const conversationId = String(request.data?.conversationId || "").trim();
  if (!conversationId) throw new HttpsError("invalid-argument", "conversationId is required.");

  const db = getDb();
  const convRef = db.collection("conversations").doc(conversationId);
  const convSnap = await convRef.get();
  if (!convSnap.exists) return { ok: true };
  if (!(convSnap.data().participants || []).includes(uid)) {
    throw new HttpsError("permission-denied", "Unauthorized.");
  }

  await convRef.set(
    { [`participantInfo.${uid}.unreadCount`]: 0, updatedAt: FieldValue.serverTimestamp() },
    { merge: true }
  );

  const unreadMsgs = await convRef
    .collection("messages")
    .where("recipientUid", "==", uid)
    .limit(100)
    .get();

  const batch = db.batch();
  unreadMsgs.docs.forEach((doc) => {
    const readBy = Array.isArray(doc.data().readBy) ? doc.data().readBy : [];
    if (!readBy.includes(uid)) {
      batch.update(doc.ref, {
        readBy: FieldValue.arrayUnion(uid),
        status: "READ",
        readAt: FieldValue.serverTimestamp(),
      });
    }
  });
  await batch.commit();
  return { ok: true };
});

const clearConversationForUser = onCall(async (request) => {
  const { uid } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const conversationId = String(request.data?.conversationId || "").trim();
  const convRef = getDb().collection("conversations").doc(conversationId);
  const snap = await convRef.get();
  if (!snap.exists) return { ok: true };
  if (!(snap.data().participants || []).includes(uid)) {
    throw new HttpsError("permission-denied", "Unauthorized.");
  }
  await convRef.set(
    {
      [`participantInfo.${uid}.clearedAtMs`]: Date.now(),
      [`participantInfo.${uid}.unreadCount`]: 0,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  return { ok: true };
});

const deleteConversationForUser = onCall(async (request) => {
  const { uid } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const conversationId = String(request.data?.conversationId || "").trim();
  const convRef = getDb().collection("conversations").doc(conversationId);
  const snap = await convRef.get();
  if (!snap.exists) return { ok: true };
  if (!(snap.data().participants || []).includes(uid)) {
    throw new HttpsError("permission-denied", "Unauthorized.");
  }
  await convRef.set(
    {
      [`participantInfo.${uid}.deleted`]: true,
      [`participantInfo.${uid}.clearedAtMs`]: Date.now(),
      [`participantInfo.${uid}.unreadCount`]: 0,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  return { ok: true };
});

const updatePresence = onCall(async (request) => {
  const { uid } = await assertApprovedUser(request, { allowMessagingDisabled: true });
  const online = Boolean(request.data?.online);
  await getDb().collection("users").doc(uid).set(
    {
      online,
      lastSeenMs: Date.now(),
      lastSeen: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  return { ok: true };
});

module.exports = {
  createOrGetConversation,
  sendEncryptedMessage,
  listConversations,
  getConversationMessages,
  markConversationRead,
  clearConversationForUser,
  deleteConversationForUser,
  updatePresence,
};
