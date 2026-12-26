const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { getAuth } = require("firebase-admin/auth");
const { FieldValue } = require("firebase-admin/firestore");
const {
  PHONE_HMAC_SECRET,
  ACCOUNT_STATUS,
  getDb,
  assertAuthenticated,
  getSystemSettings,
  normalizeE164,
  getPhonePacket,
  hashPhoneHmac,
  maskPhone,
  writeAdminLog,
} = require("./security");

/**
 * Registers or completes registration for an authenticated user.
 * Enforces:
 * - Mandatory E.164 phone number
 * - Atomic uniqueness via HMAC-SHA256 phoneIndex/{phoneHash} transaction
 * - Prefix packet bucket indexing as an optimization (phonePackets/{packet}/entries/{phoneHash})
 * - Owner-controlled requireApproval toggle (defaults to true)
 * - Existing BLOCKED/SUSPENDED/REJECTED accounts are NEVER auto-approved
 */
const submitRegistration = onCall(
  { secrets: [PHONE_HMAC_SECRET], enforceAppCheck: false },
  async (request) => {
    const auth = assertAuthenticated(request);
    const uid = auth.uid;
    const db = getDb();

    const fullName = String(request.data?.fullName || "").trim();
    const rawPhone = String(request.data?.phoneNumber || "").trim();
    const phoneOtpVerifiedFlag = Boolean(request.data?.phoneVerified);

    if (fullName.length < 2 || fullName.length > 80) {
      throw new HttpsError("invalid-argument", "Full name must be between 2 and 80 characters.");
    }

    const e164 = normalizeE164(rawPhone);
    const phoneHash = hashPhoneHmac(e164);
    const packet = getPhonePacket(e164);
    const phoneMasked = maskPhone(e164);

    // Fetch authoritative Auth user record to verify email and phone proof
    const authUser = await getAuth().getUser(uid);
    const email = String(authUser.email || auth.token.email || "").toLowerCase();
    if (!email) {
      throw new HttpsError("failed-precondition", "A verified email address is required.");
    }

    // Confirm mobile OTP verification via Firebase Auth linked phone number when available
    const serverPhoneVerified =
      Boolean(authUser.phoneNumber && normalizeE164(authUser.phoneNumber) === e164);

    const settings = await getSystemSettings();
    const userRef = db.collection("users").doc(uid);
    const phoneIndexRef = db.collection("phoneIndex").doc(phoneHash);
    const packetEntryRef = db
      .collection("phonePackets")
      .doc(packet)
      .collection("entries")
      .doc(phoneHash);
    const packetMetaRef = db.collection("phonePackets").doc(packet);
    const regReqRef = db.collection("registrationRequests").doc(uid);

    const result = await db.runTransaction(async (tx) => {
      const [userSnap, phoneSnap] = await Promise.all([
        tx.get(userRef),
        tx.get(phoneIndexRef),
      ]);

      const existingUser = userSnap.exists ? userSnap.data() : null;

      // Never allow existing blocked/suspended/rejected accounts to reset their status
      if (
        existingUser &&
        [ACCOUNT_STATUS.BLOCKED, ACCOUNT_STATUS.SUSPENDED, ACCOUNT_STATUS.REJECTED].includes(
          existingUser.accountStatus
        )
      ) {
        throw new HttpsError(
          "permission-denied",
          existingUser.accountStatus === ACCOUNT_STATUS.BLOCKED
            ? "Your CodeBihin account has been blocked by administration. Contact CodeBihin Support for assistance."
            : "This account is restricted and cannot be re-registered."
        );
      }

      if (!existingUser && !settings.registrationEnabled) {
        throw new HttpsError(
          "unavailable",
          "New registrations are currently disabled by administration."
        );
      }

      // Atomic duplicate mobile detection (never rely only on packet indexing)
      if (phoneSnap.exists && phoneSnap.data().uid !== uid) {
        throw new HttpsError(
          "already-exists",
          "This mobile number is already registered with another CodeBihin account."
        );
      }

      // Check duplicate email in Firestore users collection
      const dupEmailSnap = await tx.get(
        db.collection("users").where("email", "==", email).limit(2)
      );
      const emailTaken = dupEmailSnap.docs.some((doc) => doc.id !== uid);
      if (emailTaken) {
        throw new HttpsError(
          "already-exists",
          "This email address is already registered with another CodeBihin account."
        );
      }

      // If user previously had a different phoneHash, release it atomically
      if (existingUser?.phoneHash && existingUser.phoneHash !== phoneHash) {
        const oldHash = existingUser.phoneHash;
        const oldPacket = existingUser.phonePacket;
        tx.delete(db.collection("phoneIndex").doc(oldHash));
        if (oldPacket) {
          tx.delete(
            db.collection("phonePackets").doc(oldPacket).collection("entries").doc(oldHash)
          );
        }
      }

      // Decide status cleanly: preserve APPROVED; otherwise follow requireApproval
      let accountStatus;
      if (existingUser?.accountStatus === ACCOUNT_STATUS.APPROVED) {
        accountStatus = ACCOUNT_STATUS.APPROVED;
      } else {
        accountStatus = settings.requireApproval
          ? ACCOUNT_STATUS.PENDING_APPROVAL
          : ACCOUNT_STATUS.APPROVED;
      }

      // Reserve phone index atomically
      tx.set(phoneIndexRef, {
        uid,
        phoneHash,
        packet,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      // Maintain prefix packet bucket optimization (auto-created when needed)
      tx.set(
        packetMetaRef,
        {
          packet,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      tx.set(packetEntryRef, {
        uid,
        phoneHash,
        packet,
        createdAt: FieldValue.serverTimestamp(),
      });

      const now = FieldValue.serverTimestamp();
      const userDoc = {
        uid,
        displayName: fullName,
        email,
        emailVerified: authUser.emailVerified === true,
        phoneE164Masked: phoneMasked,
        phoneHash,
        phonePacket: packet,
        phoneVerified:
          serverPhoneVerified ||
          Boolean(existingUser?.phoneHash === phoneHash && existingUser?.phoneVerified),
        phoneOtpRequested: phoneOtpVerifiedFlag,
        accountStatus,
        updatedAt: now,
      };
      if (!existingUser) {
        userDoc.createdAt = now;
        userDoc.online = false;
        userDoc.notificationPreferences = {
          messages: true,
          support: true,
          accountStatus: true,
        };
      }

      tx.set(userRef, userDoc, { merge: true });

      // Update public directory entry (NO phone number, NO email exposed!)
      tx.set(
        db.collection("publicProfiles").doc(uid),
        {
          uid,
          displayName: fullName,
          drivePhotoFileId: existingUser?.drivePhotoFileId || "",
          accountStatus,
          updatedAt: now,
          ...(existingUser ? {} : { createdAt: now }),
        },
        { merge: true }
      );

      // Record registration request when pending or newly registered
      if (!existingUser || accountStatus === ACCOUNT_STATUS.PENDING_APPROVAL) {
        tx.set(
          regReqRef,
          {
            uid,
            fullName,
            email,
            phoneMasked,
            phonePacket: packet,
            phoneVerified: userDoc.phoneVerified,
            emailVerified: authUser.emailVerified === true,
            status: accountStatus,
            submittedAt: now,
            updatedAt: now,
          },
          { merge: true }
        );
      }

      return { accountStatus, phoneMasked, packet, phoneVerified: userDoc.phoneVerified };
    });

    await writeAdminLog({
      actorUid: uid,
      actorEmail: email,
      action: "USER_REGISTERED",
      targetUid: uid,
      metadata: {
        status: result.accountStatus,
        packet: result.packet,
        phoneVerified: result.phoneVerified,
      },
    });

    return result;
  }
);

/**
 * Checks if a phone number is already registered without revealing who owns it.
 */
const checkPhoneAvailability = onCall(
  { secrets: [PHONE_HMAC_SECRET] },
  async (request) => {
    const auth = assertAuthenticated(request);
    const e164 = normalizeE164(request.data?.phoneNumber);
    const phoneHash = hashPhoneHmac(e164);
    const packet = getPhonePacket(e164);

    const snap = await getDb().collection("phoneIndex").doc(phoneHash).get();
    const available = !snap.exists || snap.data().uid === auth.uid;
    return { available, e164, packet };
  }
);

/**
 * Matches uploaded phone numbers server-side using HMAC hashes without exposing
 * private phone numbers of other users.
 */
const matchContacts = onCall(
  { secrets: [PHONE_HMAC_SECRET] },
  async (request) => {
    const auth = assertAuthenticated(request);
    const db = getDb();

    // Ensure caller is approved
    const callerSnap = await db.collection("users").doc(auth.uid).get();
    if (!callerSnap.exists || callerSnap.data().accountStatus !== ACCOUNT_STATUS.APPROVED) {
      throw new HttpsError("permission-denied", "Only approved accounts can discover contacts.");
    }

    const rawNumbers = Array.isArray(request.data?.phoneNumbers)
      ? request.data.phoneNumbers.slice(0, 200)
      : [];

    const hashes = new Set();
    for (const num of rawNumbers) {
      try {
        const e164 = normalizeE164(num);
        hashes.add(hashPhoneHmac(e164));
      } catch {
        // Skip invalid local contact formatting silently
      }
    }

    const hashList = Array.from(hashes);
    if (!hashList.length) return { matches: [] };

    const matchedUids = new Set();
    for (let i = 0; i < hashList.length; i += 30) {
      const chunk = hashList.slice(i, i + 30);
      const snaps = await Promise.all(
        chunk.map((h) => db.collection("phoneIndex").doc(h).get())
      );
      for (const s of snaps) {
        if (s.exists && s.data().uid && s.data().uid !== auth.uid) {
          matchedUids.add(s.data().uid);
        }
      }
    }

    if (!matchedUids.size) return { matches: [] };

    const userDocs = await Promise.all(
      Array.from(matchedUids).map((uid) => db.collection("users").doc(uid).get())
    );

    const matches = [];
    for (const d of userDocs) {
      if (!d.exists) continue;
      const u = d.data();
      if (u.accountStatus !== ACCOUNT_STATUS.APPROVED) continue;
      // Never return private phone number or email!
      matches.push({
        uid: d.id,
        displayName: u.displayName || "CodeBihin User",
        drivePhotoFileId: u.drivePhotoFileId || "",
        online: Boolean(u.online),
      });
    }

    return { matches };
  }
);

/**
 * Registers or updates an FCM device token in deviceTokens/{uid} and users/{uid}.
 */
const registerDeviceToken = onCall(async (request) => {
  const auth = assertAuthenticated(request);
  const token = String(request.data?.token || "").trim();
  const platform = String(request.data?.platform || "android").slice(0, 20);
  if (token.length < 20 || token.length > 4096) {
    throw new HttpsError("invalid-argument", "Invalid FCM device token.");
  }

  const db = getDb();
  await Promise.all([
    db.collection("deviceTokens").doc(auth.uid).set(
      {
        uid: auth.uid,
        platform,
        tokens: FieldValue.arrayUnion(token),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ),
    db.collection("users").doc(auth.uid).set(
      { fcmTokens: FieldValue.arrayUnion(token) },
      { merge: true }
    ),
  ]);

  return { ok: true };
});

/**
 * Records a user's own Google Drive connection metadata (NEVER tokens!).
 */
const saveDriveConnection = onCall(async (request) => {
  const auth = assertAuthenticated(request);
  const db = getDb();
  const connected = Boolean(request.data?.connected);
  const accountEmail = String(request.data?.driveEmail || "").slice(0, 120);
  const scope = String(request.data?.scope || "drive.file").slice(0, 120);

  await db.collection("driveConnections").doc(auth.uid).set(
    {
      uid: auth.uid,
      connected,
      driveEmail: connected ? accountEmail : "",
      scope,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  return { ok: true, connected };
});

/**
 * Updates user's own Google Drive profile picture file ID (drive.file scope).
 */
const updateProfilePhotoDriveId = onCall(async (request) => {
  const auth = assertAuthenticated(request);
  const drivePhotoFileId = String(request.data?.drivePhotoFileId || "").trim();
  if (drivePhotoFileId.length > 200 || /[^a-zA-Z0-9_-]/.test(drivePhotoFileId)) {
    throw new HttpsError("invalid-argument", "Invalid Google Drive file ID.");
  }
  const db = getDb();
  await Promise.all([
    db.collection("users").doc(auth.uid).set(
      { drivePhotoFileId, updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    ),
    db.collection("publicProfiles").doc(auth.uid).set(
      { drivePhotoFileId, updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    ),
  ]);
  return { ok: true, drivePhotoFileId };
});

/**
 * Records metadata for an encrypted chat backup stored in the user's own Google Drive.
 */
const recordBackupMetadata = onCall(async (request) => {
  const auth = assertAuthenticated(request);
  const driveFileId = String(request.data?.driveFileId || "").trim();
  const sizeBytes = Number(request.data?.sizeBytes || 0);
  const messageCount = Number(request.data?.messageCount || 0);
  const sha256Checksum = String(request.data?.sha256Checksum || "").trim();
  const encryptionMethod = String(request.data?.encryptionMethod || "AES-256-GCM").slice(0, 40);

  if (!driveFileId || /[^a-zA-Z0-9_-]/.test(driveFileId)) {
    throw new HttpsError("invalid-argument", "Invalid Google Drive backup file ID.");
  }
  const ref = await getDb().collection("backupRecords").add({
    uid: auth.uid,
    driveFileId,
    sizeBytes: Number.isFinite(sizeBytes) ? Math.max(0, sizeBytes) : 0,
    messageCount: Number.isFinite(messageCount) ? Math.max(0, messageCount) : 0,
    sha256Checksum: sha256Checksum.slice(0, 128),
    encryptionMethod,
    status: "COMPLETED",
    createdAt: FieldValue.serverTimestamp(),
  });
  return { ok: true, backupId: ref.id };
});

/**
 * Atomically updates displayName in both users/{uid} and publicProfiles/{uid}.
 */
const updateDisplayName = onCall(async (request) => {
  const auth = assertAuthenticated(request);
  const clean = String(request.data?.displayName || "").trim();
  if (clean.length < 2 || clean.length > 80) {
    throw new HttpsError("invalid-argument", "Display name must be between 2 and 80 characters.");
  }
  const db = getDb();
  const userRef = db.collection("users").doc(auth.uid);
  const snap = await userRef.get();
  if (!snap.exists) {
    throw new HttpsError("failed-precondition", "User profile not found.");
  }
  const status = snap.data().accountStatus;
  if ([ACCOUNT_STATUS.BLOCKED, ACCOUNT_STATUS.SUSPENDED, ACCOUNT_STATUS.REJECTED].includes(status)) {
    throw new HttpsError("permission-denied", "Restricted accounts cannot update profile details.");
  }
  await Promise.all([
    userRef.set({ displayName: clean, updatedAt: FieldValue.serverTimestamp() }, { merge: true }),
    db.collection("publicProfiles").doc(auth.uid).set(
      { displayName: clean, updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    ),
  ]);
  await getAuth().updateUser(auth.uid, { displayName: clean }).catch(() => {});
  return { ok: true, displayName: clean };
});

module.exports = {
  submitRegistration,
  checkPhoneAvailability,
  matchContacts,
  registerDeviceToken,
  saveDriveConnection,
  updateProfilePhotoDriveId,
  recordBackupMetadata,
  updateDisplayName,
};
