const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { FieldValue } = require("firebase-admin/firestore");
const {
  TICKET_STATUS,
  getDb,
  assertApprovedUser,
  assertOwner,
  writeAdminLog,
  sendSafeNotification,
} = require("./security");

/**
 * In-app Firebase-backed support tickets.
 * NO SMTP, NO EmailJS, NO SendGrid, NO Mailgun, NO Nodemailer, NO Gmail API sending.
 */
const createSupportTicket = onCall(async (request) => {
  const { uid, user, auth } = await assertApprovedUser(request, {
    allowMaintenance: true,
    allowMessagingDisabled: true,
  });

  const subject = String(request.data?.subject || "").trim();
  const message = String(request.data?.message || "").trim();

  if (subject.length < 3 || subject.length > 140) {
    throw new HttpsError("invalid-argument", "Subject must be between 3 and 140 characters.");
  }
  if (message.length < 5 || message.length > 4000) {
    throw new HttpsError("invalid-argument", "Message must be between 5 and 4000 characters.");
  }

  const db = getDb();
  const ticketRef = db.collection("supportTickets").doc();

  await ticketRef.set({
    ticketId: ticketRef.id,
    uid,
    userName: user.displayName || auth.token.name || "CodeBihin User",
    userEmail: user.email || auth.token.email || "",
    subject,
    message,
    status: TICKET_STATUS.OPEN,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });

  return { ok: true, ticketId: ticketRef.id, status: TICKET_STATUS.OPEN };
});

const replySupportTicket = onCall(async (request) => {
  const { uid, user } = await assertApprovedUser(request, {
    allowMaintenance: true,
    allowMessagingDisabled: true,
  });
  const ticketId = String(request.data?.ticketId || "").trim();
  const message = String(request.data?.message || "").trim();

  if (!ticketId || message.length < 1 || message.length > 4000) {
    throw new HttpsError("invalid-argument", "Valid ticket ID and message are required.");
  }

  const db = getDb();
  const ticketRef = db.collection("supportTickets").doc(ticketId);
  const snap = await ticketRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "Support ticket not found.");
  if (snap.data().uid !== uid) {
    throw new HttpsError("permission-denied", "You can only reply to your own support tickets.");
  }
  if (snap.data().status === TICKET_STATUS.CLOSED) {
    throw new HttpsError("failed-precondition", "This ticket is closed.");
  }

  const replyRef = ticketRef.collection("replies").doc();
  await Promise.all([
    replyRef.set({
      replyId: replyRef.id,
      senderUid: uid,
      senderRole: "USER",
      senderName: user.displayName || "User",
      message,
      createdAt: FieldValue.serverTimestamp(),
    }),
    ticketRef.set(
      { updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    ),
  ]);

  return { ok: true, replyId: replyRef.id };
});

const adminReplySupportTicket = onCall(async (request) => {
  const owner = assertOwner(request);
  const ticketId = String(request.data?.ticketId || "").trim();
  const message = String(request.data?.message || "").trim();
  const newStatus = request.data?.status ? String(request.data.status).toUpperCase() : null;

  if (!ticketId || message.length < 1 || message.length > 4000) {
    throw new HttpsError("invalid-argument", "Valid ticket ID and reply message are required.");
  }
  if (newStatus && !Object.values(TICKET_STATUS).includes(newStatus)) {
    throw new HttpsError("invalid-argument", "Invalid support ticket status.");
  }

  const db = getDb();
  const ticketRef = db.collection("supportTickets").doc(ticketId);
  const snap = await ticketRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "Support ticket not found.");

  const replyRef = ticketRef.collection("replies").doc();
  const ticketUpdates = { updatedAt: FieldValue.serverTimestamp() };
  if (newStatus) ticketUpdates.status = newStatus;

  await Promise.all([
    replyRef.set({
      replyId: replyRef.id,
      senderUid: owner.uid,
      senderRole: "OWNER",
      senderName: "CodeBihin Support",
      message,
      createdAt: FieldValue.serverTimestamp(),
    }),
    ticketRef.set(ticketUpdates, { merge: true }),
  ]);

  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_REPLIED_SUPPORT_TICKET",
    targetUid: snap.data().uid,
    metadata: { ticketId, status: newStatus || snap.data().status },
  });

  await sendSafeNotification(
    snap.data().uid,
    "CodeBihin Support",
    "You received a reply on your support request.",
    { type: "support", ticketId },
    "support"
  );

  return { ok: true, replyId: replyRef.id, status: newStatus || snap.data().status };
});

const adminUpdateTicketStatus = onCall(async (request) => {
  const owner = assertOwner(request);
  const ticketId = String(request.data?.ticketId || "").trim();
  const status = String(request.data?.status || "").toUpperCase();
  if (!ticketId || !Object.values(TICKET_STATUS).includes(status)) {
    throw new HttpsError("invalid-argument", "Valid ticket ID and status are required.");
  }
  const ticketRef = getDb().collection("supportTickets").doc(ticketId);
  const snap = await ticketRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "Support ticket not found.");

  await ticketRef.set({ status, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
  await writeAdminLog({
    actorUid: owner.uid,
    actorEmail: owner.token.email || "",
    action: "OWNER_UPDATED_TICKET_STATUS",
    targetUid: snap.data().uid,
    metadata: { ticketId, status },
  });
  return { ok: true, ticketId, status };
});

module.exports = {
  createSupportTicket,
  replySupportTicket,
  adminReplySupportTicket,
  adminUpdateTicketStatus,
};
