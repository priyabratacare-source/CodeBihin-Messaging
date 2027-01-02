const { initializeApp } = require("firebase-admin/app");
const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { sendSafeNotification, getDb } = require("./src/security");

initializeApp();

const authRegistration = require("./src/authRegistration");
const blocking = require("./src/blocking");
const messaging = require("./src/messaging");
const support = require("./src/support");
const adminOps = require("./src/adminOps");

// Registration, Phone Uniqueness, Contacts, Drive, Tokens
exports.submitRegistration = authRegistration.submitRegistration;
exports.checkPhoneAvailability = authRegistration.checkPhoneAvailability;
exports.matchContacts = authRegistration.matchContacts;
exports.registerDeviceToken = authRegistration.registerDeviceToken;
exports.saveDriveConnection = authRegistration.saveDriveConnection;
exports.updateProfilePhotoDriveId = authRegistration.updateProfilePhotoDriveId;
exports.recordBackupMetadata = authRegistration.recordBackupMetadata;
exports.updateDisplayName = authRegistration.updateDisplayName;

// Blocking & Owner Restrictions
exports.blockUser = blocking.blockUser;
exports.unblockUser = blocking.unblockUser;
exports.adminBlockAccount = blocking.adminBlockAccount;
exports.adminUnblockAccount = blocking.adminUnblockAccount;
exports.adminSuspendAccount = blocking.adminSuspendAccount;
exports.adminReactivateAccount = blocking.adminReactivateAccount;
exports.adminCreateContactRestriction = blocking.adminCreateContactRestriction;
exports.adminRemoveContactRestriction = blocking.adminRemoveContactRestriction;

// KMS-Encrypted 1:1 Messaging
exports.createOrGetConversation = messaging.createOrGetConversation;
exports.sendEncryptedMessage = messaging.sendEncryptedMessage;
exports.listConversations = messaging.listConversations;
exports.getConversationMessages = messaging.getConversationMessages;
exports.markConversationRead = messaging.markConversationRead;
exports.clearConversationForUser = messaging.clearConversationForUser;
exports.deleteConversationForUser = messaging.deleteConversationForUser;
exports.updatePresence = messaging.updatePresence;

// Support Tickets (Firebase-only, no SMTP)
exports.createSupportTicket = support.createSupportTicket;
exports.replySupportTicket = support.replySupportTicket;
exports.adminReplySupportTicket = support.adminReplySupportTicket;
exports.adminUpdateTicketStatus = support.adminUpdateTicketStatus;

// Owner Operations
exports.adminRecordLogin = adminOps.adminRecordLogin;
exports.adminGetDashboardStats = adminOps.adminGetDashboardStats;
exports.adminApproveRegistration = adminOps.adminApproveRegistration;
exports.adminRejectRegistration = adminOps.adminRejectRegistration;
exports.adminUpdateSystemSettings = adminOps.adminUpdateSystemSettings;
exports.adminDeleteUserAccount = adminOps.adminDeleteUserAccount;
exports.adminClearConversation = adminOps.adminClearConversation;
exports.adminDeleteConversation = adminOps.adminDeleteConversation;
exports.adminDeleteMessage = adminOps.adminDeleteMessage;

// Legacy announcement trigger preserved (privacy-safe)
exports.onAnnouncementCreated = onDocumentCreated(
  "announcements/{announcementId}",
  async (event) => {
    const announcement = event.data && event.data.data();
    if (!announcement) return;
    const users = await getDb().collection("users").get();
    const tasks = [];
    users.forEach((doc) =>
      tasks.push(
        sendSafeNotification(
          doc.id,
          announcement.title || "CodeBihin Update",
          "There is a new official CodeBihin update.",
          { type: "announcement", announcementId: event.params.announcementId },
          "accountStatus"
        )
      )
    );
    await Promise.all(tasks);
  }
);
