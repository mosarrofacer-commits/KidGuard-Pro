const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const PARENT_UID = "parent_alice_01";
const CHILD_UID = "child_leo_01";
const STRANGER_UID = "stranger_eve_99";
const DEVICE_ID = "dev_leo_pixel8";
const PAIR_CODE = "KGP92X";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

function futureDate(offsetMs = 600000) {
  return new Date(Date.now() + offsetMs);
}

async function seedPairedDevice() {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const ts = pastDate(10000);
    await db.collection("pairing_sessions").doc(PAIR_CODE).set({
      code: PAIR_CODE,
      parentUid: PARENT_UID,
      parentName: "Alice Guardian",
      parentEmail: "alice@example.com",
      childLabel: "Leo",
      pinSalt: "salt_12345678",
      pinHash: "hash_1234567890abcdef1234567890abcdef",
      status: "CLAIMED",
      expiresAtMillis: Date.now() + 600000,
      claimedByChildUid: CHILD_UID,
      claimedDeviceId: DEVICE_ID,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("child_devices").doc(DEVICE_ID).set({
      deviceId: DEVICE_ID,
      childUid: CHILD_UID,
      parentUid: PARENT_UID,
      pairingCode: PAIR_CODE,
      childName: "Leo",
      deviceName: "Leo's Phone",
      deviceModel: "Pixel 8",
      androidVersion: "15",
      appVersion: "1.0",
      enrollmentStatus: "ACTIVE",
      deviceOwnerMode: false,
      deviceLocked: false,
      dailyDeviceLimitMinutes: 180,
      weekendDeviceLimitMinutes: 240,
      weeklyDeviceLimitMinutes: 1200,
      resetHour: 0,
      bonusDeviceMinutesToday: 0,
      lastSeenMillis: Date.now() - 1000,
      lastSyncMillis: Date.now() - 1000,
      todayScreenTimeMillis: 1200000,
      batteryLevel: 85,
      policyVersion: 1,
      accessibilityEnabled: true,
      usageAccessEnabled: true,
      parentPinSalt: "salt_12345678",
      parentPinHash: "hash_1234567890abcdef1234567890abcdef",
      createdAt: ts,
      updatedAt: ts,
    });
  });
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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(PARENT_UID).get());
  await assertFails(unauth.collection("child_devices").get());
  await assertFails(unauth.collection("control_policies").get());
  await assertFails(unauth.collection("pairing_sessions").doc(PAIR_CODE).get());
});

test("User & parent profile isolation and future-timestamp rejection", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = pastDate(3000);

  await assertSucceeds(
    parentDb.collection("users").doc(PARENT_UID).set({
      uid: PARENT_UID,
      email: "alice@example.com",
      displayName: "Alice",
      role: "PARENT",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject future timestamp
  await assertFails(
    parentDb.collection("users").doc(PARENT_UID).update({
      displayName: "Future Alice",
      updatedAt: futureDate(60000),
    })
  );

  // Stranger cannot read parent's user profile (PII isolation)
  await assertFails(strangerDb.collection("users").doc(PARENT_UID).get());

  // Shadow field injection rejected
  await assertFails(
    parentDb.collection("users").doc(PARENT_UID).update({
      displayName: "Alice",
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );
});

test("Single-use pairing session and verified child enrollment", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = pastDate(5000);

  await assertSucceeds(
    parentDb.collection("pairing_sessions").doc(PAIR_CODE).set({
      code: PAIR_CODE,
      parentUid: PARENT_UID,
      parentName: "Alice Guardian",
      parentEmail: "alice@example.com",
      childLabel: "Leo",
      pinSalt: "salt_12345678",
      pinHash: "hash_1234567890abcdef1234567890abcdef",
      status: "ACTIVE",
      expiresAtMillis: Date.now() + 600000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Stranger cannot list pairing codes
  await assertFails(strangerDb.collection("pairing_sessions").get());

  // Child claims active pairing session
  await assertSucceeds(
    childDb.collection("pairing_sessions").doc(PAIR_CODE).update({
      status: "CLAIMED",
      claimedByChildUid: CHILD_UID,
      claimedDeviceId: DEVICE_ID,
      updatedAt: pastDate(1000),
    })
  );

  // Single-use: second claim fails
  await assertFails(
    strangerDb.collection("pairing_sessions").doc(PAIR_CODE).update({
      status: "CLAIMED",
      claimedByChildUid: STRANGER_UID,
      claimedDeviceId: "dev_hijack",
      updatedAt: pastDate(500),
    })
  );

  // Child creates enrolled device bound to claimed session
  await assertSucceeds(
    childDb.collection("child_devices").doc(DEVICE_ID).set({
      deviceId: DEVICE_ID,
      childUid: CHILD_UID,
      parentUid: PARENT_UID,
      pairingCode: PAIR_CODE,
      childName: "Leo",
      deviceName: "Leo's Phone",
      deviceModel: "Pixel 8",
      androidVersion: "15",
      appVersion: "1.0",
      enrollmentStatus: "ACTIVE",
      deviceOwnerMode: false,
      deviceLocked: false,
      dailyDeviceLimitMinutes: 180,
      weekendDeviceLimitMinutes: 240,
      weeklyDeviceLimitMinutes: 1200,
      resetHour: 0,
      bonusDeviceMinutesToday: 0,
      lastSeenMillis: Date.now() - 1000,
      lastSyncMillis: Date.now() - 1000,
      todayScreenTimeMillis: 0,
      batteryLevel: 90,
      policyVersion: 1,
      accessibilityEnabled: true,
      usageAccessEnabled: true,
      parentPinSalt: "salt_12345678",
      parentPinHash: "hash_1234567890abcdef1234567890abcdef",
      createdAt: pastDate(1000),
      updatedAt: pastDate(1000),
    })
  );

  // Stranger cannot enroll under Alice's parentUid without claimed session
  await assertFails(
    strangerDb.collection("child_devices").doc("dev_fake").set({
      deviceId: "dev_fake",
      childUid: STRANGER_UID,
      parentUid: PARENT_UID,
      pairingCode: PAIR_CODE,
      childName: "Fake",
      deviceName: "Fake",
      deviceModel: "Fake",
      androidVersion: "15",
      appVersion: "1.0",
      enrollmentStatus: "ACTIVE",
      deviceOwnerMode: false,
      deviceLocked: false,
      dailyDeviceLimitMinutes: 180,
      weekendDeviceLimitMinutes: 240,
      weeklyDeviceLimitMinutes: 1200,
      resetHour: 0,
      bonusDeviceMinutesToday: 0,
      lastSeenMillis: Date.now() - 1000,
      lastSyncMillis: Date.now() - 1000,
      todayScreenTimeMillis: 0,
      batteryLevel: 90,
      policyVersion: 1,
      accessibilityEnabled: false,
      usageAccessEnabled: false,
      parentPinSalt: "salt_12345678",
      parentPinHash: "hash_1234567890abcdef1234567890abcdef",
      createdAt: pastDate(1000),
      updatedAt: pastDate(1000),
    })
  );
});

test("Child cannot unlock own device or mutate control_policies / schedules", async () => {
  await seedPairedDevice();
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();

  // Parent locks device
  await assertSucceeds(
    parentDb.collection("child_devices").doc(DEVICE_ID).update({
      deviceLocked: true,
      deviceLockReason: "Bedtime lock",
      policyVersion: 2,
      updatedAt: pastDate(1000),
    })
  );

  // Child CAN update telemetry heartbeat
  await assertSucceeds(
    childDb.collection("child_devices").doc(DEVICE_ID).update({
      batteryLevel: 72,
      lastSeenMillis: Date.now() - 500,
      updatedAt: pastDate(500),
    })
  );

  // Child CANNOT unlock its own device
  await assertFails(
    childDb.collection("child_devices").doc(DEVICE_ID).update({
      deviceLocked: false,
      updatedAt: pastDate(500),
    })
  );

  // Parent creates a control policy
  const policyId = `${DEVICE_ID}_com_google_android_youtube`;
  await assertSucceeds(
    parentDb.collection("control_policies").doc(policyId).set({
      parentUid: PARENT_UID,
      childUid: CHILD_UID,
      deviceId: DEVICE_ID,
      packageName: "com.google.android.youtube",
      appName: "YouTube",
      restrictionType: "DAILY_LIMIT",
      dailyLimitMillis: 3600000,
      weeklyLimitMillis: 0,
      allowedDays: [1, 2, 3, 4, 5, 6, 7],
      allowedWindowStartMin: 0,
      allowedWindowEndMin: 1439,
      blocked: false,
      alwaysAllowed: false,
      resetTime: "00:00",
      bonusTimeMillis: 0,
      bonusExpiresAtMillis: 0,
      tempUnlockUntilMillis: 0,
      policyVersion: 2,
      updatedAt: pastDate(1000),
    })
  );

  // Child can read its own policy with scoped query
  await assertSucceeds(
    childDb
      .collection("control_policies")
      .where("childUid", "==", CHILD_UID)
      .get()
  );

  // Child CANNOT edit policy
  await assertFails(
    childDb.collection("control_policies").doc(policyId).update({
      blocked: false,
      alwaysAllowed: true,
      updatedAt: pastDate(500),
    })
  );

  // Stranger cannot query policies
  await assertFails(
    strangerDb
      .collection("control_policies")
      .where("parentUid", "==", PARENT_UID)
      .get()
  );
  await assertFails(parentDb.collection("control_policies").get());
});

test("Child time request cannot be self-approved; parent approval is terminal", async () => {
  await seedPairedDevice();
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const reqId = "req_yt_001";

  await assertSucceeds(
    childDb.collection("time_requests").doc(reqId).set({
      deviceId: DEVICE_ID,
      parentUid: PARENT_UID,
      childUid: CHILD_UID,
      packageName: "com.google.android.youtube",
      appName: "YouTube",
      requestedMinutes: 15,
      currentUsageMillis: 3600000,
      reason: "Finishing science video",
      status: "PENDING",
      createdAt: pastDate(2000),
      approvedMinutes: 0,
    })
  );

  // Child CANNOT self-approve
  await assertFails(
    childDb.collection("time_requests").doc(reqId).update({
      status: "APPROVED",
      approvedMinutes: 15,
      approvedAt: pastDate(500),
    })
  );

  // Parent approves
  await assertSucceeds(
    parentDb.collection("time_requests").doc(reqId).update({
      status: "APPROVED",
      approvedMinutes: 15,
      approvedAt: pastDate(500),
      parentNote: "Enjoy 15 extra minutes",
    })
  );

  // Terminal state lock prevents re-editing approved request
  await assertFails(
    parentDb.collection("time_requests").doc(reqId).update({
      status: "REJECTED",
      approvedMinutes: 0,
      approvedAt: pastDate(200),
    })
  );
});

test("Remote commands lifecycle: parent creates PENDING, child applies once", async () => {
  await seedPairedDevice();
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const cmdId = "cmd_lock_yt_01";

  await assertSucceeds(
    parentDb.collection("remote_commands").doc(cmdId).set({
      parentUid: PARENT_UID,
      childUid: CHILD_UID,
      deviceId: DEVICE_ID,
      commandType: "LOCK_APP",
      packageName: "com.google.android.youtube",
      payload: "Manual lock by parent",
      idempotencyKey: "idem_001",
      policyVersion: 3,
      issuedAt: pastDate(2000),
      expiresAtMillis: Date.now() + 300000,
      status: "PENDING",
    })
  );

  // Child acknowledges APPLIED
  await assertSucceeds(
    childDb.collection("remote_commands").doc(cmdId).update({
      status: "APPLIED",
      acknowledgedAt: pastDate(1000),
      appliedAt: pastDate(500),
    })
  );

  // Terminal lock prevents mutating APPLIED command
  await assertFails(
    childDb.collection("remote_commands").doc(cmdId).update({
      status: "FAILED",
      errorMessage: "tampered",
    })
  );
});
