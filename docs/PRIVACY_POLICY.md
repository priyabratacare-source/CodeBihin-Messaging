# CodeBihin Messaging — Privacy Policy

**Effective Date:** December 26, 2026  
**Platform:** CodeBihin Messaging (`in.codebihin.messaging`) & CodeBihin Owner Portal (`owner.messaging.codebihin.in`)  
**Official Contact:** admin@codebihin.in

## 1. Information We Collect
- **Authentication Data:** Firebase UID (permanent user identity), display name, verified email address, and authentication provider metadata (Google Sign-In or Email/Password). Passwords are NEVER stored in Cloud Firestore.
- **Mobile Number:** A mandatory mobile number normalized to international E.164 format. Stored securely using keyed HMAC-SHA256 hashing (`phoneIndex`) with masked display representation (`+91••••678`) to enforce account uniqueness and prevent duplicate registrations. Private mobile numbers are never exposed in public profiles or contact discovery.
- **Contacts Discovery (Optional):** Android `READ_CONTACTS` permission is requested ONLY when you open Contacts. Contact numbers are matched securely server-side using HMAC hashes without exposing phone numbers to other users.
- **Messages & Security Disclosure:** Messages are encrypted at the application layer using **Google Cloud KMS envelope encryption (AES-256-GCM)** before being stored in Cloud Firestore. **Important:** This is **server-side encryption, NOT end-to-end encryption (E2EE)**. CodeBihin's trusted backend processes plaintext during authorized message delivery and permitted administrative moderation. Plaintext message contents are never written to Firestore message documents or push notification payloads by default.
- **Google Drive Data:** Profile pictures and encrypted chat backups (AES-256-GCM encrypted on-device with your backup passphrase) are stored **solely inside your own personal Google Drive** using the narrow `drive.file` scope. CodeBihin never stores access/refresh tokens in public documents or backups in the owner's Drive.
- **Support Tickets:** In-app support requests and replies are stored in Cloud Firestore (`supportTickets`). We do not use automated SMTP or third-party email delivery tools.
- **Security & Audit Logs:** Administrative actions, approvals, blocks, contact restrictions, and setting changes are recorded in immutable `adminLogs`.

## 2. User Blocking & Administrative Restrictions
- Users may block other users directionally; blocked users are not notified.
- Authorized CodeBihin administration may suspend or block accounts, revoke active sessions, or apply mutual contact restrictions to protect platform safety.

## 3. Data Retention & Deletion
- Account deletion requests may be submitted via **Contact Us** or `admin@codebihin.in`. Owner-initiated deletions remove Firebase Auth records, profile documents, and phone uniqueness indexes.

## 4. Contact
For privacy or support inquiries, email **admin@codebihin.in** using your email app or submit a ticket inside the CodeBihin Android application.
