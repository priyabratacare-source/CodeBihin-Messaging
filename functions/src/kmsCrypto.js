const crypto = require("crypto");
const { KeyManagementServiceClient } = require("@google-cloud/kms");
const { HttpsError } = require("firebase-functions/v2/https");
const { KMS_KEY_RESOURCE } = require("./security");

let kmsClient = null;
function getKmsClient() {
  if (!kmsClient) {
    kmsClient = new KeyManagementServiceClient();
  }
  return kmsClient;
}

/**
 * Envelope encryption using Google Cloud KMS + AES-256-GCM.
 *
 * IMPORTANT DISCLOSURE:
 * This is application-level server-side envelope encryption (NOT E2EE).
 * Plaintext messages are NEVER stored in Firestore message documents.
 * Authorized backend operations can decrypt messages for intended recipients
 * or permitted administrative actions.
 *
 * Key rotation is supported natively: KMS records the exact CryptoKeyVersion
 * used to wrap each per-message Data Encryption Key (DEK), and KMS decrypt
 * automatically resolves the version from the ciphertext envelope.
 */
async function encryptMessageEnvelope(plaintext, aadContext) {
  const keyName = KMS_KEY_RESOURCE.value();
  if (!keyName) {
    throw new HttpsError(
      "failed-precondition",
      "Cloud KMS key (KMS_KEY_RESOURCE) is not configured. Refusing to store plaintext message."
    );
  }

  const dek = crypto.randomBytes(32); // AES-256
  const iv = crypto.randomBytes(12); // GCM standard nonce
  const cipher = crypto.createCipheriv("aes-256-gcm", dek, iv);
  const aad = Buffer.from(String(aadContext || "codebihin-msg-v1"), "utf8");
  cipher.setAAD(aad);

  const encrypted = Buffer.concat([
    cipher.update(String(plaintext), "utf8"),
    cipher.final(),
  ]);
  const authTag = cipher.getAuthTag();

  const client = getKmsClient();
  const [wrapResult] = await client.encrypt({
    name: keyName,
    plaintext: dek,
    additionalAuthenticatedData: aad,
  });

  // Zero out raw DEK buffer after wrapping
  dek.fill(0);

  return {
    encVersion: "kms-aes256gcm-v1",
    ciphertext: encrypted.toString("base64"),
    iv: iv.toString("base64"),
    authTag: authTag.toString("base64"),
    wrappedDek: Buffer.from(wrapResult.ciphertext).toString("base64"),
    kmsKeyVersion: wrapResult.name || keyName,
    aadContext: String(aadContext || "codebihin-msg-v1"),
  };
}

async function decryptMessageEnvelope(envelope) {
  if (!envelope || envelope.encVersion !== "kms-aes256gcm-v1") {
    throw new HttpsError("data-loss", "Unsupported or missing message encryption envelope.");
  }

  const keyName = KMS_KEY_RESOURCE.value();
  if (!keyName) {
    throw new HttpsError(
      "failed-precondition",
      "Cloud KMS key (KMS_KEY_RESOURCE) is not configured."
    );
  }

  const aad = Buffer.from(String(envelope.aadContext || "codebihin-msg-v1"), "utf8");
  const client = getKmsClient();

  const [unwrapResult] = await client.decrypt({
    name: keyName,
    ciphertext: Buffer.from(envelope.wrappedDek, "base64"),
    additionalAuthenticatedData: aad,
  });

  const dek = Buffer.from(unwrapResult.plaintext);
  try {
    const decipher = crypto.createDecipheriv(
      "aes-256-gcm",
      dek,
      Buffer.from(envelope.iv, "base64")
    );
    decipher.setAAD(aad);
    decipher.setAuthTag(Buffer.from(envelope.authTag, "base64"));

    const decrypted = Buffer.concat([
      decipher.update(Buffer.from(envelope.ciphertext, "base64")),
      decipher.final(),
    ]);
    return decrypted.toString("utf8");
  } finally {
    dek.fill(0);
  }
}

module.exports = {
  encryptMessageEnvelope,
  decryptMessageEnvelope,
};
