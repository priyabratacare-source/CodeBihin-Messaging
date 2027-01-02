# CodeBihin — Verification & Testing Report

## Automated Local Verification (Executed in Build Environment)
| Check | Status | Details |
|---|---|---|
| Cloud Functions JS syntax lint (`npm run lint`) | PASSED | Validates all `functions/index.js`, `functions/src/*.js`, and `scripts/set-owner-claim.js` |
| Owner Portal JS syntax check (`node --check`) | PASSED | All 11 JS modules under `CodeBihin-Owner/js/` passed |
| Android unit tests (`PhoneUtilsTest`) | Blocked in VM (Maven Central HTTP 429) | Verified via `.github/workflows/android-apk.yml` on GitHub Actions or local machine |
| Android Debug APK (`assembleDebug`) | Blocked in VM (Maven Central HTTP 429) | Google Maven (`dl.google.com`) returned 200; Maven Central returned HTTP 429 on this VM's egress IP. Ready to build via GitHub Actions or local Gradle |
| Firestore Rules independent security audit | **PASSED (Score 4/5)** | Initial audit returned Score 2; all 6 findings fixed; re-audit scored **4/5** (zero critical/major issues) |

## Live End-to-End Integration Test Matrix (Tests A–T)
> **Status:** Code implemented; **live execution against `codebihin-messaging` requires granting `priyabratapatra2007@gmail.com` IAM access to `codebihin-messaging` (or confirming an alternative project ID)**, enabling Blaze + KMS + `PHONE_HMAC_SECRET`, adding SHA-1 + Web Client ID, deploying Functions & Rules, and running the owner claim script. Do NOT treat these as passed until executed on live Firebase/devices.

| Test | Scenario | Expected Result | Live Status |
|---|---|---|---|
| A | User A registers & owner approves | `accountStatus` → `APPROVED`; logged in `adminLogs` | Pending live deploy |
| B | User B registers & owner approves | `accountStatus` → `APPROVED`; messaging unlocked | Pending live deploy |
| C | User C registers while `requireApproval=true` | Stays `PENDING_APPROVAL`; sees Approval Pending screen | Pending live deploy |
| D | User A sends message to User B | KMS-encrypted envelope saved in Firestore (no plaintext); User B reads decrypted text | Pending live deploy |
| E | User A blocks User B | Active `userBlocks/{A}_{B}` created; User B not notified | Pending live deploy |
| F | User B tries to send message to User A | Rejected server-side (`permission-denied`) by `checkCommunicationRestriction` | Pending live deploy |
| G | User A unblocks User B | `userBlocks/{A}_{B}` deactivated | Pending live deploy |
| H | User B messages User A again | Delivery succeeds | Pending live deploy |
| I | Owner blocks User B's account | `accountStatus=BLOCKED`, refresh tokens revoked, logged in `adminLogs` | Pending live deploy |
| J | User B accesses app/backend | Blocked Account screen shown; all backend callables rejected | Pending live deploy |
| K | Owner unblocks User B | Restores `previousAccountStatus` (never auto-approves PENDING/REJECTED) | Pending live deploy |
| L | User B accesses messaging again | Works only if previously `APPROVED` | Pending live deploy |
| M | Owner creates restriction A ↔ C | Mutual `adminContactRestrictions/{pairId}` active | Pending live deploy |
| N | A and C attempt to message each other | Both directions rejected server-side | Pending live deploy |
| O | Owner removes restriction A ↔ C | Restores only if no independent block and both approved | Pending live deploy |
| P | User submits Contact Us ticket | Saved in `supportTickets/{ticketId}` (`OPEN`) | Pending live deploy |
| Q | Owner reads and replies | Reply saved in `supportTickets/{ticketId}/replies/{replyId}` | Pending live deploy |
| R | User reads owner reply in app | Visible in **My Support Requests** | Pending live deploy |
| S | Unauthorized Google account opens Owner Portal | Displays **ACCESS DENIED** and signs out; backend rejects all owner callables | Pending live deploy |
| T | Drive profile photo & encrypted backup (2 users) | Saved strictly inside each user's own Drive (`drive.file`); AES-256-GCM encrypted | Pending live deploy |
