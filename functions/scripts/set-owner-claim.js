/**
 * TRUSTED LOCAL PROVISIONING SCRIPT — DO NOT COMMIT SERVICE ACCOUNT KEYS!
 *
 * Grants the server-issued custom claim { owner: true } ONLY to the verified
 * authorized owner Google account: priyabratapatra2007@gmail.com
 *
 * Usage:
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/service-account.json \
 *     node functions/scripts/set-owner-claim.js
 */
const { initializeApp, applicationDefault } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");

const OWNER_EMAIL = "priyabratapatra2007@gmail.com";

async function main() {
  if (!process.env.GOOGLE_APPLICATION_CREDENTIALS) {
    console.error("Error: Set GOOGLE_APPLICATION_CREDENTIALS to your local service account JSON path.");
    process.exit(1);
  }

  initializeApp({
    credential: applicationDefault(),
    projectId: "codebihin-messaging",
  });

  const auth = getAuth();
  const db = getFirestore();

  const user = await auth.getUserByEmail(OWNER_EMAIL);
  if (!user.emailVerified) {
    console.error(`Refusing to grant owner claim: ${OWNER_EMAIL} is not email-verified.`);
    process.exit(1);
  }

  const existingClaims = user.customClaims || {};
  await auth.setCustomUserClaims(user.uid, { ...existingClaims, owner: true });

  // Also ensure compatibility with admins/{uid} lookup in Firestore Rules
  await db.collection("admins").doc(user.uid).set(
    {
      uid: user.uid,
      email: OWNER_EMAIL,
      role: "owner",
      active: true,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await db.collection("adminLogs").add({
    actorUid: "provisioning-script",
    actorEmail: OWNER_EMAIL,
    action: "PROVISIONED_OWNER_CLAIM",
    targetUid: user.uid,
    reason: "Initial trusted owner claim provisioning",
    createdAt: FieldValue.serverTimestamp(),
  });

  console.log(`SUCCESS: Granted { owner: true } claim to ${OWNER_EMAIL} (UID: ${user.uid}).`);
  console.log("Ask the owner to sign out and sign back in to refresh their ID token.");
}

main().catch((err) => {
  console.error("Failed to set owner claim:", err);
  process.exit(1);
});
