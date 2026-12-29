const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_jarvis_123";
const BOB_UID = "bob_jarvis_456";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated user is denied all reads and writes", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("history").doc("h1").set({
      userId: ALICE_UID,
      directive: "battery",
      toolId: "device.battery",
      riskLevel: "LOW",
      decision: "AUTO",
      status: "VERIFIED",
      latencyMs: 10,
      summary: "78%",
      createdAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create and partially update profile, denying ghost fields and cross-user access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      operatorName: "Mahi",
      autoSpeak: true,
      speechRate: 1.0,
      batterySaverParticles: false,
      strictMediumConfirm: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      operatorName: "Commander Mahi",
      wakeWordEnabled: true,
      wakePhrase: "hey mahi, hey buddy",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid oversized wakePhrase
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      wakePhrase: "x".repeat(81),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject cross-user read & write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      operatorName: "Mallory",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp & ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      speechRate: 1.5,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Owner can manage memories, tasks, notes, messages, and immutable history", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  // Memory
  const memRef = aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1");
  await assertSucceeds(memRef.set({
    userId: ALICE_UID,
    factKey: "music_preference",
    factValue: "Prefers Telugu songs",
    category: "preference",
    source: "auto_extracted",
    createdAt: ts,
    updatedAt: ts,
  }));
  await assertSucceeds(memRef.update({ factValue: "Prefers upbeat Telugu songs", updatedAt: new Date(Date.now() - 1000) }));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("memories").get());

  // Task with numeric runCount update
  const taskRef = aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1");
  await assertSucceeds(taskRef.set({
    userId: ALICE_UID,
    title: "Battery Report",
    directive: "what is my battery?",
    scheduleLabel: "On demand",
    riskLevel: "LOW",
    enabled: true,
    runCount: 0,
    createdAt: ts,
    updatedAt: ts,
  }));
  await assertSucceeds(taskRef.update({ runCount: 1, updatedAt: new Date(Date.now() - 1000) }));

  // Note without optional attachment keys and reject extra @DocumentId 'id'
  const noteRef = aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1");
  await assertSucceeds(noteRef.set({
    userId: ALICE_UID,
    title: "Sprint Notes",
    content: "Ship Jarvis V2 mobile",
    createdAt: ts,
    updatedAt: ts,
  }));
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_bad").set({
      id: "note_bad",
      userId: ALICE_UID,
      title: "Bad Note",
      content: "Has forbidden id",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Message
  const msgRef = aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1");
  await assertSucceeds(msgRef.set({
    userId: ALICE_UID,
    role: "assistant",
    text: "Battery is 77% discharging.",
    toolId: "device.battery",
    cardTitle: "Battery Telemetry",
    cardSubtitle: "77% • Discharging",
    riskLevel: "LOW",
    createdAt: ts,
  }));

  // History (immutable update)
  const histRef = aliceDb.collection("users").doc(ALICE_UID).collection("history").doc("hist_1");
  await assertSucceeds(histRef.set({
    userId: ALICE_UID,
    directive: "delete system file",
    toolId: "system.delete_protected",
    riskLevel: "HIGH",
    decision: "DENIED",
    status: "VERIFIED",
    latencyMs: 12,
    summary: "Blocked by 3-Tier Security Gatekeeper",
    createdAt: ts,
  }));
  await assertFails(histRef.update({ decision: "APPROVED" }));
  await assertSucceeds(histRef.delete());
});
