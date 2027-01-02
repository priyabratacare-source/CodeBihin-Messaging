const crypto = require("crypto");
const { HttpsError } = require("firebase-functions/v2/https");
const { defineSecret, defineString } = require("firebase-functions/params");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

const OWNER_EMAIL = "priyabratapatra2007@gmail.com";
const PHONE_HMAC_SECRET = defineSecret("PHONE_HMAC_SECRET");
const KMS_KEY_RESOURCE = defineString("KMS_KEY_RESOURCE", {
  default: "",
  description:
    "Full Cloud KMS CryptoKey resource name: projects/codebihin-messaging/locations/<loc>/keyRings/<ring>/cryptoKeys/<key>",
});

const ACCOUNT_STATUS = Object.freeze({
  PENDING_APPROVAL: "PENDING_APPROVAL",
  APPROVED: "APPROVED",
  REJECTED: "REJECTED",
  SUSPENDED: "SUSPENDED",
  BLOCKED: "BLOCKED",
});

const TICKET_STATUS = Object.freeze({
  OPEN: "OPEN",
  IN_PROGRESS: "IN_PROGRESS",
  RESOLVED: "RESOLVED",
  CLOSED: "CLOSED",
});

const DEFAULT_SYSTEM_SETTINGS = Object.freeze({
  requireApproval: true,
  registrationEnabled: true,
  messagingEnabled: true,
  maintenanceMode: false,
});

function getDb() {
  return getFirestore();
}

function sortedPairId(uidA, uidB) {
  return [String(uidA), String(uidB)].sort().join("_");
}

function blockDocId(blockerUid, blockedUid) {
  return `${String(blockerUid)}_${String(blockedUid)}`;
}

function assertAuthenticated(request) {
  if (!request.auth || !request.auth.uid) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  return request.auth;
}

function assertOwner(request) {
  const auth = assertAuthenticated(request);
  const email = String(auth.token.email || "").toLowerCase();
  const emailVerified = auth.token.email_verified === true;
  const isOwnerClaim = auth.token.owner === true;

  if (!emailVerified || email !== OWNER_EMAIL || !isOwnerClaim) {
    throw new HttpsError(
      "permission-denied",
      "ACCESS DENIED: Authorized owner claim and verified owner account required."
    );
  }
  return auth;
}

async function getSystemSettings() {
  const snap = await getDb().collection("systemSettings").doc("global").get();
  if (!snap.exists) return { ...DEFAULT_SYSTEM_SETTINGS };
  return { ...DEFAULT_SYSTEM_SETTINGS, ...snap.data() };
}

async function assertApprovedUser(request, options = {}) {
  const { allowMaintenance = false, allowMessagingDisabled = true } = options;
  const auth = assertAuthenticated(request);
  const uid = auth.uid;
  const db = getDb();

  const [userSnap, settings] = await Promise.all([
    db.collection("users").doc(uid).get(),
    getSystemSettings(),
  ]);

  if (!userSnap.exists) {
    throw new HttpsError("failed-precondition", "Registration profile is incomplete.");
  }

  const user = userSnap.data();
  const status = user.accountStatus || ACCOUNT_STATUS.PENDING_APPROVAL;

  if (status === ACCOUNT_STATUS.BLOCKED) {
    throw new HttpsError(
      "permission-denied",
      "Your CodeBihin account has been blocked by administration. Contact CodeBihin Support for assistance."
    );
  }
  if (status === ACCOUNT_STATUS.SUSPENDED) {
    throw new HttpsError(
      "permission-denied",
      "Your CodeBihin account is currently suspended. Contact CodeBihin Support for assistance."
    );
  }
  if (status === ACCOUNT_STATUS.REJECTED) {
    throw new HttpsError(
      "permission-denied",
      "Your CodeBihin registration was not approved."
    );
  }
  if (status !== ACCOUNT_STATUS.APPROVED) {
    throw new HttpsError(
      "permission-denied",
      "Your account is awaiting owner approval."
    );
  }

  // Enforce revocation check: reject tokens issued prior to tokensValidAfterTime.
  if (user.tokensInvalidBeforeMs && auth.token.auth_time) {
    const tokenIssuedMs = auth.token.auth_time * 1000;
    if (tokenIssuedMs < user.tokensInvalidBeforeMs) {
      throw new HttpsError("unauthenticated", "Your session has been revoked. Please sign in again.");
    }
  }

  if (!allowMaintenance && settings.maintenanceMode) {
    throw new HttpsError(
      "unavailable",
      "CodeBihin is currently undergoing maintenance. Please try again later."
    );
  }
  if (!allowMessagingDisabled && !settings.messagingEnabled) {
    throw new HttpsError(
      "unavailable",
      "Messaging is temporarily disabled by administration."
    );
  }

  return { auth, uid, user, settings };
}

function normalizeE164(rawPhone) {
  const cleaned = String(rawPhone || "").replace(/[^\d+]/g, "");
  if (!cleaned.startsWith("+")) {
    throw new HttpsError(
      "invalid-argument",
      "Mobile number must be in international E.164 format (for example +919412345678)."
    );
  }
  const digits = cleaned.slice(1);
  if (!/^[1-9]\d{6,14}$/.test(digits)) {
    throw new HttpsError("invalid-argument", "Invalid international mobile number.");
  }
  return `+${digits}`;
}

/**
 * Computes prefix packet bucket purely as an indexing optimization.
 * Example: +919412345678 -> national digits 9412345678 -> bucket "94"
 * Uniqueness is NEVER determined by packet alone; it uses atomic HMAC index docs.
 */
function getPhonePacket(e164) {
  const digits = e164.replace(/^\+/, "");
  let national = digits;
  if (digits.startsWith("91") && digits.length === 12) {
    national = digits.slice(2);
  } else if (digits.length > 10) {
    national = digits.slice(digits.length - 10);
  }
  return national.slice(0, 2) || "00";
}

function hashPhoneHmac(e164, secretOverride) {
  const secret = secretOverride || PHONE_HMAC_SECRET.value();
  if (!secret || secret.length < 16) {
    throw new HttpsError(
      "failed-precondition",
      "PHONE_HMAC_SECRET is not configured on the backend."
    );
  }
  return crypto.createHmac("sha256", secret).update(e164, "utf8").digest("hex");
}

function maskPhone(e164) {
  if (!e164 || e164.length < 6) return "••••";
  return `${e164.slice(0, 3)}••••${e164.slice(-3)}`;
}

async function checkCommunicationRestriction(senderUid, recipientUid) {
  const db = getDb();
  const [ownerRestrictionSnap, recipientBlockSnap, senderBlockSnap] = await Promise.all([
    db.collection("adminContactRestrictions").doc(sortedPairId(senderUid, recipientUid)).get(),
    db.collection("userBlocks").doc(blockDocId(recipientUid, senderUid)).get(),
    db.collection("userBlocks").doc(blockDocId(senderUid, recipientUid)).get(),
  ]);

  if (ownerRestrictionSnap.exists && ownerRestrictionSnap.data().active === true) {
    return {
      allowed: false,
      reason: "OWNER_RESTRICTION",
      message: "Communication between these accounts is restricted by administration.",
    };
  }
  // Directional block: if recipient (A) blocked sender (B), B cannot contact A.
  // Do not tell B explicitly that A blocked them.
  if (recipientBlockSnap.exists && recipientBlockSnap.data().active === true) {
    return {
      allowed: false,
      reason: "USER_BLOCKED",
      message: "Unable to send message to this recipient.",
    };
  }
  return {
    allowed: true,
    senderHasBlockedRecipient:
      senderBlockSnap.exists && senderBlockSnap.data().active === true,
  };
}

async function writeAdminLog({ actorUid, actorEmail = "", action, targetUid = null, reason = "", metadata = {} }) {
  const db = getDb();
  await db.collection("adminLogs").add({
    actorUid: String(actorUid || "system"),
    actorEmail: String(actorEmail || ""),
    action: String(action),
    targetUid: targetUid ? String(targetUid) : null,
    reason: String(reason || "").slice(0, 500),
    metadata: metadata || {},
    createdAt: FieldValue.serverTimestamp(),
  });
}

async function sendSafeNotification(targetUid, title, body, data = {}, preferenceKey = "messages") {
  const db = getDb();
  const [userSnap, tokenSnap] = await Promise.all([
    db.collection("users").doc(targetUid).get(),
    db.collection("deviceTokens").doc(targetUid).get(),
  ]);

  if (!userSnap.exists) return;
  const user = userSnap.data();
  if (user.accountStatus === ACCOUNT_STATUS.BLOCKED || user.accountStatus === ACCOUNT_STATUS.SUSPENDED) {
    return;
  }
  const prefs = user.notificationPreferences || {};
  if (prefs[preferenceKey] === false) return;

  const tokenSet = new Set();
  if (Array.isArray(user.fcmTokens)) user.fcmTokens.forEach((t) => t && tokenSet.add(t));
  if (tokenSnap.exists && Array.isArray(tokenSnap.data().tokens)) {
    tokenSnap.data().tokens.forEach((t) => t && tokenSet.add(t));
  }
  const tokens = Array.from(tokenSet);
  if (!tokens.length) return;

  const invalid = [];
  for (let i = 0; i < tokens.length; i += 500) {
    const batch = tokens.slice(i, i + 500);
    const result = await getMessaging().sendEachForMulticast({
      tokens: batch,
      notification: { title, body },
      data: Object.fromEntries(Object.entries(data).map(([k, v]) => [k, String(v)])),
      android: {
        priority: "high",
        notification: {
          channelId: "codebihin_messages",
          visibility: "PRIVATE",
        },
      },
    });
    result.responses.forEach((res, idx) => {
      const code = res.error && res.error.code;
      if (
        code === "messaging/invalid-registration-token" ||
        code === "messaging/registration-token-not-registered"
      ) {
        invalid.push(batch[idx]);
      }
    });
  }

  if (invalid.length) {
    await Promise.all([
      db.collection("deviceTokens").doc(targetUid).set(
        { tokens: FieldValue.arrayRemove(...invalid), updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      ),
      db.collection("users").doc(targetUid).set(
        { fcmTokens: FieldValue.arrayRemove(...invalid) },
        { merge: true }
      ),
    ]);
  }
}

module.exports = {
  OWNER_EMAIL,
  PHONE_HMAC_SECRET,
  KMS_KEY_RESOURCE,
  ACCOUNT_STATUS,
  TICKET_STATUS,
  DEFAULT_SYSTEM_SETTINGS,
  getDb,
  sortedPairId,
  blockDocId,
  assertAuthenticated,
  assertOwner,
  assertApprovedUser,
  getSystemSettings,
  normalizeE164,
  getPhonePacket,
  hashPhoneHmac,
  maskPhone,
  checkCommunicationRestriction,
  writeAdminLog,
  sendSafeNotification,
};
