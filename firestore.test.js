const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validReport(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    visibility: "COMMUNITY",
    phoneNumber: "+34912345678",
    countryCode: "ES",
    channelType: "SMS",
    threatVector: "SMISHING",
    scamCategory: "PACKAGE_DELIVERY",
    stirShakenStatus: "NOT_AUTHENTICATED",
    attestationLevel: "C",
    reason: "SMS falso de paqueteria con enlace acortado",
    userActionTaken: "BLOCKED_LOCALLY",
    landingUrlDomain: "correos-entrega-fake.xyz",
    messageBodyHash: "a".repeat(64),
    reportCount: 1,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated user cannot read or write fraudNumbers", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("fraudNumbers").where("visibility", "==", "COMMUNITY").get()
  );
  await assertFails(
    unauthDb.collection("fraudNumbers").doc("rep_1").set(validReport(ALICE_UID))
  );
});

test("Authenticated user can create, query community, update own metadata, and delete own report", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const payload = validReport(ALICE_UID);

  await assertSucceeds(aliceDb.collection("fraudNumbers").doc("rep_1").set(payload));
  await assertSucceeds(
    aliceDb.collection("fraudNumbers").where("visibility", "==", "COMMUNITY").get()
  );
  await assertSucceeds(
    aliceDb.collection("fraudNumbers").where("userId", "==", ALICE_UID).get()
  );
  await assertSucceeds(
    aliceDb.collection("fraudNumbers").doc("rep_1").update({
      reason: "Actualizado: suplanta a servicio postal con enlace fraudulento",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(aliceDb.collection("fraudNumbers").doc("rep_1").delete());
});

test("Unfiltered list query and invalid payloads are denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("fraudNumbers").get());
  await assertFails(
    aliceDb.collection("fraudNumbers").doc("bad_phone").set(
      validReport(ALICE_UID, { phoneNumber: "612345678" })
    )
  );
  await assertFails(
    aliceDb.collection("fraudNumbers").doc("extra_id").set({
      ...validReport(ALICE_UID),
      id: "extra_id",
    })
  );
  await assertFails(
    aliceDb.collection("fraudNumbers").doc("future_ts").set(
      validReport(ALICE_UID, { createdAt: new Date(Date.now() + 60000) })
    )
  );
  await assertFails(
    aliceDb.collection("fraudNumbers").doc("spoof_uid").set(
      validReport(BOB_UID)
    )
  );
});

test("Other user cannot edit/delete owner report, but can atomically confirm (+1) once", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("fraudNumbers").doc("rep_alice").set(
      validReport(ALICE_UID)
    );
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  // Read allowed for community intel
  await assertSucceeds(bobDb.collection("fraudNumbers").doc("rep_alice").get());
  // Unauthorized edit/delete rejected
  await assertFails(
    bobDb.collection("fraudNumbers").doc("rep_alice").update({
      reason: "Hijacked reason text",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobDb.collection("fraudNumbers").doc("rep_alice").delete());

  // Increment without confirmation doc fails (atomicity guard)
  await assertFails(
    bobDb.collection("fraudNumbers").doc("rep_alice").update({
      reportCount: 2,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Atomic batch: confirmation + increment by 1 succeeds
  const batch = bobDb.batch();
  const now = new Date(Date.now() - 500);
  batch.set(
    bobDb.collection("users").doc(BOB_UID).collection("confirmations").doc("rep_alice"),
    { reportId: "rep_alice", createdAt: now }
  );
  batch.update(bobDb.collection("fraudNumbers").doc("rep_alice"), {
    reportCount: 2,
    updatedAt: now,
  });
  await assertSucceeds(batch.commit());

  // Second confirmation by same user fails
  await assertFails(
    bobDb.collection("fraudNumbers").doc("rep_alice").update({
      reportCount: 3,
      updatedAt: new Date(Date.now() - 200),
    })
  );
});
