const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const ADMIN_UID = "admin_uid_999";
const ALICE_EMAIL = "alice@school.org";
const BOB_EMAIL = "bob@school.org";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write staff or users", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("staff").doc(ALICE_EMAIL).get());
  await assertFails(unauthDb.collection("staff").where("email", "==", ALICE_EMAIL).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      providerId: "google.com",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Verified staff user can read own staff record by doc ID or filtered query, cannot read others", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("staff").doc(ALICE_EMAIL).set({
      email: ALICE_EMAIL,
      name: "Alice Staff",
      role: "staff",
      active: true,
      createdAt: new Date(Date.now() - 5000),
      updatedAt: new Date(Date.now() - 5000),
    });
    await db.collection("staff").doc("auto_id_bob").set({
      email: BOB_EMAIL,
      name: "Bob Staff",
      role: "staff",
      active: true,
      createdAt: new Date(Date.now() - 5000),
      updatedAt: new Date(Date.now() - 5000),
    });
  });

  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();

  await assertSucceeds(aliceDb.collection("staff").doc(ALICE_EMAIL).get());
  await assertSucceeds(aliceDb.collection("staff").where("email", "==", ALICE_EMAIL).get());
  await assertSucceeds(bobDb.collection("staff").where("email", "==", BOB_EMAIL).get());

  // Cannot read another user's staff document or list entire collection
  await assertFails(aliceDb.collection("staff").doc("auto_id_bob").get());
  await assertFails(aliceDb.collection("staff").get());
  await assertFails(aliceDb.collection("staff").where("email", "==", BOB_EMAIL).get());
});

test("Email spoofing with email_verified: false is rejected on staff read", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("staff").doc(ALICE_EMAIL).set({
      email: ALICE_EMAIL,
      name: "Alice Staff",
      role: "staff",
      active: true,
      createdAt: new Date(Date.now() - 5000),
      updatedAt: new Date(Date.now() - 5000),
    });
  });

  const unverifiedAliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: false })
    .firestore();

  await assertFails(unverifiedAliceDb.collection("staff").doc(ALICE_EMAIL).get());
  await assertFails(unverifiedAliceDb.collection("staff").where("email", "==", ALICE_EMAIL).get());
});

test("Non-admin cannot write to staff; admin can create and update staff", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("admins").doc(ADMIN_UID).set({ role: "admin" });
  });

  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: "admin@school.org", email_verified: true })
    .firestore();

  await assertFails(
    aliceDb.collection("staff").doc(ALICE_EMAIL).set({
      email: ALICE_EMAIL,
      name: "Self Promoted",
      role: "admin",
      active: true,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const created = new Date(Date.now() - 5000);
  await assertSucceeds(
    adminDb.collection("staff").doc(ALICE_EMAIL).set({
      email: ALICE_EMAIL,
      name: "Alice Staff",
      role: "staff",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    adminDb.collection("staff").doc(ALICE_EMAIL).update({
      name: "Alice Updated",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated user can create and update own profile, isolated from other users", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();

  const created = new Date(Date.now() - 5000);
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      providerId: "google.com",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Sharma",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable userId / createdAt change or ghost fields
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user isolation
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
