import { readFileSync } from "node:fs";
import { test, before, after, beforeEach } from "node:test";
import {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} from "@firebase/rules-unit-testing";
import { doc, getDoc, setDoc, updateDoc } from "firebase/firestore";

const PROJECT_ID = "codebihin-messaging";
let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: readFileSync(new URL("../firestore.rules", import.meta.url), "utf8"),
    },
  });
});

after(async () => {
  await testEnv?.cleanup();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "users", "userA"), {
      uid: "userA", displayName: "Alice", accountStatus: "APPROVED", email: "a@example.com",
    });
    await setDoc(doc(db, "users", "userB"), {
      uid: "userB", displayName: "Bob", accountStatus: "APPROVED", email: "b@example.com",
    });
    await setDoc(doc(db, "users", "userC"), {
      uid: "userC", displayName: "Charlie", accountStatus: "PENDING_APPROVAL", email: "c@example.com",
    });
    await setDoc(doc(db, "users", "userBlocked"), {
      uid: "userBlocked", displayName: "Blocked", accountStatus: "BLOCKED", email: "x@example.com",
    });
    await setDoc(doc(db, "publicProfiles", "userA"), { uid: "userA", displayName: "Alice", accountStatus: "APPROVED" });
    await setDoc(doc(db, "publicProfiles", "userC"), { uid: "userC", displayName: "Charlie", accountStatus: "PENDING_APPROVAL" });
    await setDoc(doc(db, "conversations", "userA_userB"), { participants: ["userA", "userB"] });
    await setDoc(doc(db, "conversations", "userA_userB", "messages", "m1"), { senderUid: "userA", encryption: {} });
    await setDoc(doc(db, "phoneIndex", "hash1"), { uid: "userA" });
    await setDoc(doc(db, "userBlocks", "userA_userB"), { blockerUid: "userA", blockedUid: "userB", active: true });
    await setDoc(doc(db, "supportTickets", "t1"), { uid: "userA", status: "OPEN", subject: "Help" });
    await setDoc(doc(db, "adminLogs", "l1"), { action: "OWNER_LOGIN" });
    await setDoc(doc(db, "systemSettings", "global"), { requireApproval: true });
    await setDoc(doc(db, "admins", "ownerUid"), { uid: "ownerUid", email: "priyabratapatra2007@gmail.com", active: true, role: "owner" });
  });
});

test("User cannot modify own accountStatus or assign owner claim", async () => {
  const ctx = testEnv.authenticatedContext("userC", { email: "c@example.com", email_verified: true });
  await assertFails(updateDoc(doc(ctx.firestore(), "users", "userC"), { accountStatus: "APPROVED" }));
  await assertFails(updateDoc(doc(ctx.firestore(), "users", "userC"), { owner: true }));
});

test("Users cannot access phoneIndex or adminLogs", async () => {
  const ctx = testEnv.authenticatedContext("userA", { email: "a@example.com", email_verified: true });
  await assertFails(getDoc(doc(ctx.firestore(), "phoneIndex", "hash1")));
  await assertFails(setDoc(doc(ctx.firestore(), "phoneIndex", "hash2"), { uid: "userA" }));
  await assertFails(getDoc(doc(ctx.firestore(), "adminLogs", "l1")));
  await assertFails(setDoc(doc(ctx.firestore(), "adminLogs", "l2"), { action: "SPOOF" }));
});

test("Non-participants cannot read conversations or messages; clients cannot write plaintext", async () => {
  const userA = testEnv.authenticatedContext("userA", { email: "a@example.com", email_verified: true }).firestore();
  const userC = testEnv.authenticatedContext("userC", { email: "c@example.com", email_verified: true }).firestore();
  await assertSucceeds(getDoc(doc(userA, "conversations", "userA_userB")));
  await assertSucceeds(getDoc(doc(userA, "conversations", "userA_userB", "messages", "m1")));
  await assertFails(getDoc(doc(userC, "conversations", "userA_userB")));
  await assertFails(setDoc(doc(userA, "conversations", "userA_userB", "messages", "m2"), { text: "plaintext!" }));
});

test("Blocked user cannot read blocker's block list", async () => {
  const userA = testEnv.authenticatedContext("userA", { email: "a@example.com", email_verified: true }).firestore();
  const userB = testEnv.authenticatedContext("userB", { email: "b@example.com", email_verified: true }).firestore();
  await assertSucceeds(getDoc(doc(userA, "userBlocks", "userA_userB")));
  await assertFails(getDoc(doc(userB, "userBlocks", "userA_userB")));
});

test("Only approved publicProfiles are readable by other approved users", async () => {
  const userB = testEnv.authenticatedContext("userB", { email: "b@example.com", email_verified: true }).firestore();
  await assertSucceeds(getDoc(doc(userB, "publicProfiles", "userA")));
  await assertFails(getDoc(doc(userB, "publicProfiles", "userC")));
});

test("Users can only read own support tickets and cannot alter status", async () => {
  const userA = testEnv.authenticatedContext("userA", { email: "a@example.com", email_verified: true }).firestore();
  const userB = testEnv.authenticatedContext("userB", { email: "b@example.com", email_verified: true }).firestore();
  await assertSucceeds(getDoc(doc(userA, "supportTickets", "t1")));
  await assertFails(getDoc(doc(userB, "supportTickets", "t1")));
  await assertFails(updateDoc(doc(userA, "supportTickets", "t1"), { status: "RESOLVED" }));
});

test("Verified owner with custom claim can read adminLogs & tickets; spoofed owner without claim fails", async () => {
  const realOwner = testEnv.authenticatedContext("ownerUid", {
    email: "priyabratapatra2007@gmail.com",
    email_verified: true,
    owner: true,
  }).firestore();
  const fakeOwner = testEnv.authenticatedContext("fakeUid", {
    email: "priyabratapatra2007@gmail.com",
    email_verified: true,
  }).firestore();
  await assertSucceeds(getDoc(doc(realOwner, "adminLogs", "l1")));
  await assertSucceeds(getDoc(doc(realOwner, "supportTickets", "t1")));
  await assertFails(getDoc(doc(fakeOwner, "adminLogs", "l1")));
});
