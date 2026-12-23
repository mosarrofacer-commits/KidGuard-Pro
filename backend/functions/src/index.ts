import { initializeApp } from "firebase-admin/app";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import { getMessaging } from "firebase-admin/messaging";
import { onDocumentCreated, onDocumentUpdated } from "firebase-functions/v2/firestore";
import { onSchedule } from "firebase-functions/v2/scheduler";

initializeApp();

const DATABASE_ID =
  process.env.KIDGUARD_FIRESTORE_DATABASE_ID ||
  "ai-studio-android-kidguard-0b403804-df4e-4f2d-8f8d-64af5ed0dcda";

const db = getFirestore(DATABASE_ID);

/**
 * 1. Sends high-priority FCM data wakeup push to a child device whenever a parent
 *    issues a remote command (LOCK_APP, UNLOCK_APP, LOCK_DEVICE, GRANT_BONUS_TIME, etc.).
 */
export const onRemoteCommandCreated = onDocumentCreated(
  {
    document: "remote_commands/{commandId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const cmd = snap.data();
    const deviceId = String(cmd.deviceId || "");
    if (!deviceId) return;

    const deviceSnap = await db.collection("child_devices").doc(deviceId).get();
    if (!deviceSnap.exists) return;

    const fcmToken = deviceSnap.get("fcmToken");
    if (typeof fcmToken !== "string" || fcmToken.trim().length === 0) {
      return;
    }

    await getMessaging().send({
      token: fcmToken,
      android: {
        priority: "high",
        ttl: 300_000,
      },
      data: {
        type: "KIDGUARD_REMOTE_COMMAND",
        commandId: event.params.commandId,
        commandType: String(cmd.commandType || "SYNC_POLICY"),
        packageName: String(cmd.packageName || ""),
        policyVersion: String(cmd.policyVersion || "1"),
      },
    });

    await snap.ref.update({
      status: "DELIVERED",
      acknowledgedAt: FieldValue.serverTimestamp(),
    });
  }
);

/**
 * 2. Notifies parent devices when a child submits a new Bonus Time request.
 */
export const onTimeRequestCreated = onDocumentCreated(
  {
    document: "time_requests/{requestId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const req = snap.data();
    const parentUid = String(req.parentUid || "");
    const deviceId = String(req.deviceId || "");
    if (!parentUid || !deviceId) return;

    await db.collection("device_activity").add({
      deviceId,
      parentUid,
      childUid: String(req.childUid || ""),
      activityType: "BONUS_TIME_REQUESTED",
      packageName: String(req.packageName || ""),
      title: `Bonus time requested for ${String(req.appName || "Screen Time")}`,
      metadata: `Requested +${Number(req.requestedMinutes || 0)}m — ${String(req.reason || "No note")}`,
      timestamp: FieldValue.serverTimestamp(),
    });
  }
);

/**
 * 3. Audits policy updates into immutable device_activity when control_policies change.
 */
export const onControlPolicyUpdated = onDocumentUpdated(
  {
    document: "control_policies/{policyId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const after = event.data?.after?.data();
    if (!after) return;

    await db.collection("device_activity").add({
      deviceId: String(after.deviceId || ""),
      parentUid: String(after.parentUid || ""),
      childUid: String(after.childUid || ""),
      activityType: "POLICY_SYNC_VERIFIED",
      packageName: String(after.packageName || ""),
      title: `Policy v${Number(after.policyVersion || 1)} recorded for ${String(after.appName || after.packageName || "")}`,
      metadata: after.blocked ? "Blocked" : `Daily limit ${Math.round(Number(after.dailyLimitMillis || 0) / 60000)}m`,
      timestamp: FieldValue.serverTimestamp(),
    });
  }
);

/**
 * 4. Scheduled hourly cleanup: expires stale single-use pairing codes and
 *    marks expired unapplied remote commands as EXPIRED.
 */
export const expireStaleSessionsAndCommands = onSchedule("every 60 minutes", async () => {
  const now = Date.now();

  const staleSessions = await db
    .collection("pairing_sessions")
    .where("status", "==", "ACTIVE")
    .where("expiresAtMillis", "<", now)
    .limit(200)
    .get();

  const batch = db.batch();
  staleSessions.docs.forEach((doc) => {
    batch.update(doc.ref, {
      status: "EXPIRED",
      updatedAt: FieldValue.serverTimestamp(),
    });
  });

  const staleCommands = await db
    .collection("remote_commands")
    .where("status", "==", "PENDING")
    .where("expiresAtMillis", "<", now)
    .limit(200)
    .get();

  staleCommands.docs.forEach((doc) => {
    batch.update(doc.ref, {
      status: "EXPIRED",
      errorMessage: "Expired before device connectivity resumed.",
      acknowledgedAt: FieldValue.serverTimestamp(),
    });
  });

  if (!staleSessions.empty || !staleCommands.empty) {
    await batch.commit();
  }
});
