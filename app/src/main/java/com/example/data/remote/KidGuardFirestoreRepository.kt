package com.example.data.remote

import android.content.Context
import android.os.Build
import com.example.R
import com.example.core.common.OperationType
import com.example.core.common.TimeFormatting
import com.example.core.common.handleFirestoreError
import com.example.core.domain.AppInventoryItem
import com.example.core.domain.AppUsageDaily
import com.example.core.domain.ChildDevice
import com.example.core.domain.CommandStatus
import com.example.core.domain.CommandType
import com.example.core.domain.ControlPolicy
import com.example.core.domain.DeviceActivity
import com.example.core.domain.DeviceRole
import com.example.core.domain.PairingSession
import com.example.core.domain.ParentProfile
import com.example.core.domain.RemoteCommand
import com.example.core.domain.RestrictionType
import com.example.core.domain.ScheduleRule
import com.example.core.domain.ScheduleType
import com.example.core.domain.TimeRequest
import com.example.core.domain.TimeRequestStatus
import com.example.core.domain.UserAccount
import com.example.core.security.PinSecurity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.TimeZone
import java.util.UUID

class KidGuardFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun <T> observeSafeFlow(
        path: String,
        uid: String,
        source: Flow<T>,
    ): Flow<T> = source.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(ex, OperationType.LIST, path)
        }
        throw error
    }

    // ---------------------------------------------------------
    // 1. User Account & Parent Profile
    // ---------------------------------------------------------
    suspend fun ensureUserAndProfile(role: DeviceRole): Result<UserAccount> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val user = auth.currentUser!!
            val displayName = (user.displayName ?: "Guardian").take(120).ifBlank { "Guardian" }
            val email = (user.email ?: "").take(200)
            val userRef = db.collection("users").document(uid)
            val existing = userRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "uid" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "role" to role.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                userRef.set(payload).await()
            } else if (role != DeviceRole.UNSET) {
                userRef.update(
                    mapOf(
                        "role" to role.name,
                        "displayName" to displayName,
                        "email" to email,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }

            if (role == DeviceRole.PARENT) {
                val profileRef = db.collection("parent_profiles").document(uid)
                if (!profileRef.get().await().exists()) {
                    val profileData = mapOf(
                        "parentUid" to uid,
                        "name" to displayName,
                        "email" to email,
                        "profileImage" to user.photoUrl?.toString()?.take(500),
                        "dailyDeviceLimitMinutes" to 180,
                        "defaultResetHour" to 0,
                        "bonusTimeEnabled" to true,
                        "notificationsEnabled" to true,
                        "timezoneId" to TimeZone.getDefault().id.take(80),
                        "dataRetentionDays" to 90,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ).filterValues { it != null }
                    profileRef.set(profileData).await()
                }
            }

            val updated = userRef.get().await()
                .toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: UserAccount(uid = uid, email = email, displayName = displayName, role = role.name)
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeParentProfile(parentUid: String): Flow<ParentProfile?> = flow {
        val uid = requireUserId()
        if (uid != parentUid) {
            emit(null)
            return@flow
        }
        val path = "parent_profiles/$parentUid"
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = db.collection("parent_profiles").document(parentUid)
                    .snapshots()
                    .map { snap ->
                        if (snap.exists()) snap.toObject(ParentProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        else null
                    }
            )
        )
    }

    suspend fun updateParentSettings(
        dailyDeviceLimitMinutes: Int,
        defaultResetHour: Int,
        bonusTimeEnabled: Boolean,
        notificationsEnabled: Boolean,
        dataRetentionDays: Int,
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "parent_profiles/$uid"
        return try {
            db.collection("parent_profiles").document(uid).update(
                mapOf(
                    "dailyDeviceLimitMinutes" to dailyDeviceLimitMinutes.coerceIn(0, 1440),
                    "defaultResetHour" to defaultResetHour.coerceIn(0, 23),
                    "bonusTimeEnabled" to bonusTimeEnabled,
                    "notificationsEnabled" to notificationsEnabled,
                    "timezoneId" to TimeZone.getDefault().id.take(80),
                    "dataRetentionDays" to dataRetentionDays.coerceIn(7, 365),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // 2. Expiring Single-Use Pairing Sessions & Enrollment
    // ---------------------------------------------------------
    suspend fun createPairingSession(
        childLabel: String,
        parentPin: String,
        ttlMinutes: Int = 10,
    ): Result<PairingSession> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val trimmedLabel = childLabel.trim().take(80)
        if (trimmedLabel.isEmpty()) return Result.failure(IllegalArgumentException("Child profile name is required."))
        if (parentPin.length !in 4..6 || !parentPin.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException("Parent PIN must be 4 to 6 digits."))
        }
        val code = PinSecurity.generatePairingCode()
        val path = "pairing_sessions/$code"
        return try {
            val user = auth.currentUser!!
            val salt = PinSecurity.generateSalt()
            val hash = PinSecurity.hashPin(parentPin, salt)
            val expiresAt = System.currentTimeMillis() + ttlMinutes * 60_000L
            val parentName = (user.displayName ?: "Parent Guardian").take(120).ifBlank { "Parent Guardian" }
            val parentEmail = (user.email ?: "").take(200)

            val payload = mapOf(
                "code" to code,
                "parentUid" to uid,
                "parentName" to parentName,
                "parentEmail" to parentEmail,
                "childLabel" to trimmedLabel,
                "pinSalt" to salt,
                "pinHash" to hash,
                "status" to "ACTIVE",
                "expiresAtMillis" to expiresAt,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection("pairing_sessions").document(code).set(payload).await()
            Result.success(
                PairingSession(
                    id = code,
                    code = code,
                    parentUid = uid,
                    parentName = parentName,
                    parentEmail = parentEmail,
                    childLabel = trimmedLabel,
                    pinSalt = salt,
                    pinHash = hash,
                    status = "ACTIVE",
                    expiresAtMillis = expiresAt,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun lookupPairingSession(rawCode: String): Result<PairingSession> {
        val code = rawCode.trim().uppercase()
        if (!code.matches(Regex("^[A-Z0-9]{6}$"))) {
            return Result.failure(IllegalArgumentException("Enter a valid 6-character pairing code."))
        }
        val path = "pairing_sessions/$code"
        return try {
            requireUserId()
            val snap = db.collection("pairing_sessions").document(code).get().await()
            if (!snap.exists()) {
                return Result.failure(IllegalArgumentException("Pairing code not found. Verify the code on the Parent app."))
            }
            val session = snap.toObject(PairingSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Malformed pairing session."))
            if (session.status != "ACTIVE") {
                return Result.failure(IllegalStateException("This pairing code has already been used or revoked."))
            }
            if (System.currentTimeMillis() > session.expiresAtMillis) {
                return Result.failure(IllegalStateException("This pairing code has expired. Generate a fresh code on the Parent app."))
            }
            Result.success(session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun completeChildEnrollment(
        session: PairingSession,
        deviceId: String,
        deviceName: String,
        deviceOwnerMode: Boolean,
        accessibilityEnabled: Boolean,
        usageAccessEnabled: Boolean,
        batteryLevel: Int,
    ): Result<ChildDevice> {
        val childUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val sessionPath = "pairing_sessions/${session.code}"
        val devicePath = "child_devices/$deviceId"
        return try {
            // Step 1: Claim single-use pairing session atomically
            db.collection("pairing_sessions").document(session.code).update(
                mapOf(
                    "status" to "CLAIMED",
                    "claimedByChildUid" to childUid,
                    "claimedDeviceId" to deviceId,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            // Step 2: Register child_devices document bound to claimed session
            val now = System.currentTimeMillis()
            val devicePayload = mapOf(
                "deviceId" to deviceId,
                "childUid" to childUid,
                "parentUid" to session.parentUid,
                "pairingCode" to session.code,
                "childName" to session.childLabel.take(80),
                "deviceName" to deviceName.trim().ifBlank { Build.MODEL ?: "Android Device" }.take(120),
                "deviceModel" to "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(120),
                "androidVersion" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})".take(40),
                "appVersion" to "1.0",
                "enrollmentStatus" to "ACTIVE",
                "deviceOwnerMode" to deviceOwnerMode,
                "deviceLocked" to false,
                "dailyDeviceLimitMinutes" to 180L,
                "weekendDeviceLimitMinutes" to 240L,
                "weeklyDeviceLimitMinutes" to 1200L,
                "resetHour" to 0,
                "bonusDeviceMinutesToday" to 0L,
                "lastSeenMillis" to now,
                "lastSyncMillis" to now,
                "todayScreenTimeMillis" to 0L,
                "batteryLevel" to batteryLevel.coerceIn(-1, 100),
                "policyVersion" to 1L,
                "accessibilityEnabled" to accessibilityEnabled,
                "usageAccessEnabled" to usageAccessEnabled,
                "parentPinSalt" to session.pinSalt,
                "parentPinHash" to session.pinHash,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection("child_devices").document(deviceId).set(devicePayload).await()

            // Step 3: Record immutable enrollment audit log
            logActivity(
                deviceId = deviceId,
                parentUid = session.parentUid,
                childUid = childUid,
                activityType = "DEVICE_ENROLLED",
                packageName = "",
                title = "${session.childLabel}'s device enrolled",
                metadata = "Paired via code ${session.code} (${if (deviceOwnerMode) "Managed Device Owner" else "Standard Mode"})",
            )

            val created = db.collection("child_devices").document(deviceId).get().await()
                .toObject(ChildDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: ChildDevice(
                    id = deviceId,
                    deviceId = deviceId,
                    childUid = childUid,
                    parentUid = session.parentUid,
                    pairingCode = session.code,
                    childName = session.childLabel,
                    deviceName = deviceName,
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "$sessionPath -> $devicePath")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // 3. Real-Time Scoped Streams (Parent & Child)
    // ---------------------------------------------------------
    fun observeParentChildDevices(parentUid: String): Flow<List<ChildDevice>> = flow {
        val uid = requireUserId()
        val path = "child_devices"
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = db.collection(path)
                    .whereEqualTo("parentUid", parentUid)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(ChildDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.lastSeenMillis }
                    }
            )
        )
    }

    fun observeChildDeviceById(deviceId: String): Flow<ChildDevice?> = flow {
        val uid = requireUserId()
        val path = "child_devices/$deviceId"
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = db.collection("child_devices").document(deviceId)
                    .snapshots()
                    .map { snap ->
                        if (snap.exists()) snap.toObject(ChildDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        else null
                    }
            )
        )
    }

    fun observeAppInventory(ownerField: String, ownerUid: String, deviceId: String): Flow<List<AppInventoryItem>> = flow {
        val uid = requireUserId()
        val path = "app_inventory"
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = db.collection(path)
                    .whereEqualTo(ownerField, ownerUid)
                    .whereEqualTo("deviceId", deviceId)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(AppInventoryItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.todayUsageMillis }
                    }
            )
        )
    }

    fun observePolicies(ownerField: String, ownerUid: String, deviceId: String): Flow<List<ControlPolicy>> = flow {
        val uid = requireUserId()
        val path = "control_policies"
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = db.collection(path)
                    .whereEqualTo(ownerField, ownerUid)
                    .whereEqualTo("deviceId", deviceId)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(ControlPolicy::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
            )
        )
    }

    fun observeSchedules(ownerField: String, ownerUid: String, deviceId: String): Flow<List<ScheduleRule>> = flow {
        val uid = requireUserId()
        val path = "schedules"
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = db.collection(path)
                    .whereEqualTo(ownerField, ownerUid)
                    .whereEqualTo("deviceId", deviceId)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(ScheduleRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedBy { it.startTimeMinutes }
                    }
            )
        )
    }

    fun observeDailyUsage(ownerField: String, ownerUid: String, deviceId: String): Flow<List<AppUsageDaily>> = flow {
        val uid = requireUserId()
        val path = "app_usage_daily"
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = db.collection(path)
                    .whereEqualTo(ownerField, ownerUid)
                    .whereEqualTo("deviceId", deviceId)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(AppUsageDaily::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.date }
                    }
            )
        )
    }

    fun observeRemoteCommands(ownerField: String, ownerUid: String, deviceId: String? = null): Flow<List<RemoteCommand>> = flow {
        val uid = requireUserId()
        val path = "remote_commands"
        val query = if (deviceId != null) {
            db.collection(path).whereEqualTo(ownerField, ownerUid).whereEqualTo("deviceId", deviceId)
        } else {
            db.collection(path).whereEqualTo(ownerField, ownerUid)
        }
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = query.snapshots().map { snap ->
                    snap.toObjects(RemoteCommand::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.issuedAt?.seconds ?: 0L }
                }
            )
        )
    }

    fun observeTimeRequests(ownerField: String, ownerUid: String, deviceId: String? = null): Flow<List<TimeRequest>> = flow {
        val uid = requireUserId()
        val path = "time_requests"
        val query = if (deviceId != null) {
            db.collection(path).whereEqualTo(ownerField, ownerUid).whereEqualTo("deviceId", deviceId)
        } else {
            db.collection(path).whereEqualTo(ownerField, ownerUid)
        }
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = query.snapshots().map { snap ->
                    snap.toObjects(TimeRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
            )
        )
    }

    fun observeActivityLogs(ownerField: String, ownerUid: String, deviceId: String? = null): Flow<List<DeviceActivity>> = flow {
        val uid = requireUserId()
        val path = "device_activity"
        val query = if (deviceId != null) {
            db.collection(path).whereEqualTo(ownerField, ownerUid).whereEqualTo("deviceId", deviceId)
        } else {
            db.collection(path).whereEqualTo(ownerField, ownerUid)
        }
        emitAll(
            observeSafeFlow(
                path = path,
                uid = uid,
                source = query.snapshots().map { snap ->
                    snap.toObjects(DeviceActivity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.timestamp?.seconds ?: 0L }
                        .take(80)
                }
            )
        )
    }

    // ---------------------------------------------------------
    // 4. Parent Policy, Remote Command & Schedule Mutations
    // ---------------------------------------------------------
    suspend fun saveAppPolicyAndNotify(
        device: ChildDevice,
        packageName: String,
        appName: String,
        blocked: Boolean,
        alwaysAllowed: Boolean,
        restrictionType: RestrictionType,
        dailyLimitMinutes: Int,
        weeklyLimitMinutes: Int,
        allowedDays: List<Int>,
        allowedWindowStartMin: Int,
        allowedWindowEndMin: Int,
        tempUnlockMinutes: Int = 0,
    ): Result<String> {
        val parentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val policyId = "${device.deviceId}_${TimeFormatting.sanitizeForDocId(packageName)}".take(120)
        val path = "control_policies/$policyId"
        return try {
            val nextVersion = device.policyVersion + 1L
            val tempUnlockUntil = if (tempUnlockMinutes > 0) {
                System.currentTimeMillis() + tempUnlockMinutes * 60_000L
            } else 0L

            val policyData = mapOf(
                "parentUid" to parentUid,
                "childUid" to device.childUid,
                "deviceId" to device.deviceId,
                "packageName" to packageName.take(180),
                "appName" to appName.take(120),
                "restrictionType" to restrictionType.name,
                "dailyLimitMillis" to (dailyLimitMinutes.coerceIn(0, 1440) * 60_000L),
                "weeklyLimitMillis" to (weeklyLimitMinutes.coerceIn(0, 10080) * 60_000L),
                "allowedDays" to allowedDays.distinct().filter { it in 1..7 },
                "allowedWindowStartMin" to allowedWindowStartMin.coerceIn(0, 1439),
                "allowedWindowEndMin" to allowedWindowEndMin.coerceIn(0, 1439),
                "blocked" to blocked,
                "alwaysAllowed" to alwaysAllowed,
                "resetTime" to "%02d:00".format(device.resetHour.coerceIn(0, 23)),
                "bonusTimeMillis" to 0L,
                "bonusExpiresAtMillis" to 0L,
                "tempUnlockUntilMillis" to tempUnlockUntil,
                "policyVersion" to nextVersion,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection("control_policies").document(policyId).set(policyData).await()
            db.collection("child_devices").document(device.deviceId).update(
                mapOf(
                    "policyVersion" to nextVersion,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            val cmdType = when {
                tempUnlockMinutes > 0 -> CommandType.TEMP_UNLOCK_APP
                blocked -> CommandType.LOCK_APP
                else -> CommandType.UNLOCK_APP
            }
            val cmdId = issueRemoteCommand(
                device = device,
                commandType = cmdType,
                packageName = packageName,
                payload = "Policy v$nextVersion: ${if (blocked) "Blocked" else if (tempUnlockMinutes > 0) "Unlocked ${tempUnlockMinutes}m" else "Limit ${dailyLimitMinutes}m/day"}",
                policyVersion = nextVersion,
            ).getOrThrow()

            logActivity(
                deviceId = device.deviceId,
                parentUid = parentUid,
                childUid = device.childUid,
                activityType = "POLICY_UPDATED",
                packageName = packageName,
                title = "Updated policy for $appName",
                metadata = if (blocked) "Locked remotely" else "Daily limit: ${dailyLimitMinutes}m, Always allowed: $alwaysAllowed",
            )
            Result.success(cmdId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleFullDeviceLock(
        device: ChildDevice,
        lock: Boolean,
        reason: String = "Locked by parent",
        unlockAfterMinutes: Int = 0,
    ): Result<String> {
        val parentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "child_devices/${device.deviceId}"
        return try {
            val nextVersion = device.policyVersion + 1L
            val unlockAt = if (lock && unlockAfterMinutes > 0) {
                System.currentTimeMillis() + unlockAfterMinutes * 60_000L
            } else 0L

            db.collection("child_devices").document(device.deviceId).update(
                mapOf(
                    "deviceLocked" to lock,
                    "deviceLockReason" to reason.take(200),
                    "deviceUnlockAtMillis" to unlockAt,
                    "policyVersion" to nextVersion,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            val cmdId = issueRemoteCommand(
                device = device,
                commandType = if (lock) CommandType.LOCK_DEVICE else CommandType.UNLOCK_DEVICE,
                packageName = "",
                payload = if (lock) reason.take(200) else "Remote device unlock",
                policyVersion = nextVersion,
            ).getOrThrow()

            logActivity(
                deviceId = device.deviceId,
                parentUid = parentUid,
                childUid = device.childUid,
                activityType = if (lock) "DEVICE_LOCKED" else "DEVICE_UNLOCKED",
                packageName = "",
                title = if (lock) "Locked ${device.childName}'s device" else "Unlocked ${device.childName}'s device",
                metadata = reason.take(200),
            )
            Result.success(cmdId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateDeviceScreenTimeLimits(
        device: ChildDevice,
        dailyMinutes: Long,
        weekendMinutes: Long,
        weeklyMinutes: Long,
        resetHour: Int,
    ): Result<Unit> {
        val parentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "child_devices/${device.deviceId}"
        return try {
            val nextVersion = device.policyVersion + 1L
            db.collection("child_devices").document(device.deviceId).update(
                mapOf(
                    "dailyDeviceLimitMinutes" to dailyMinutes.coerceIn(0L, 1440L),
                    "weekendDeviceLimitMinutes" to weekendMinutes.coerceIn(0L, 1440L),
                    "weeklyDeviceLimitMinutes" to weeklyMinutes.coerceIn(0L, 10080L),
                    "resetHour" to resetHour.coerceIn(0, 23),
                    "policyVersion" to nextVersion,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            issueRemoteCommand(
                device = device,
                commandType = CommandType.SYNC_POLICY,
                packageName = "",
                payload = "Device limits updated: ${dailyMinutes}m daily, ${weekendMinutes}m weekend",
                policyVersion = nextVersion,
            )
            logActivity(
                deviceId = device.deviceId,
                parentUid = parentUid,
                childUid = device.childUid,
                activityType = "DEVICE_LIMIT_UPDATED",
                packageName = "",
                title = "Updated screen-time limits for ${device.childName}",
                metadata = "Weekday ${dailyMinutes}m • Weekend ${weekendMinutes}m • Weekly ${weeklyMinutes}m",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveSchedule(
        device: ChildDevice,
        scheduleId: String?,
        scheduleName: String,
        selectedDays: List<Int>,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        targetPackages: List<String>,
        restrictionType: ScheduleType,
        enabled: Boolean,
        specificDate: String? = null,
    ): Result<Unit> {
        val parentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val id = scheduleId?.takeIf { it.isNotBlank() } ?: "sch_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "schedules/$id"
        return try {
            val trimmedName = scheduleName.trim().take(80).ifBlank { restrictionType.label }
            val cleanDays = selectedDays.distinct().filter { it in 1..7 }
            val cleanPkgs = targetPackages.distinct().take(100)
            val tz = TimeZone.getDefault().id.take(80)
            val docRef = db.collection("schedules").document(id)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "parentUid" to parentUid,
                    "childUid" to device.childUid,
                    "deviceId" to device.deviceId,
                    "scheduleName" to trimmedName,
                    "selectedDays" to cleanDays,
                    "startTimeMinutes" to startTimeMinutes.coerceIn(0, 1439),
                    "endTimeMinutes" to endTimeMinutes.coerceIn(0, 1439),
                    "targetPackages" to cleanPkgs,
                    "restrictionType" to restrictionType.name,
                    "enabled" to enabled,
                    "timeZone" to tz,
                    "specificDate" to specificDate?.takeIf { it.isNotBlank() }?.take(16),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else {
                val updateMap = mutableMapOf<String, Any?>(
                    "scheduleName" to trimmedName,
                    "selectedDays" to cleanDays,
                    "startTimeMinutes" to startTimeMinutes.coerceIn(0, 1439),
                    "endTimeMinutes" to endTimeMinutes.coerceIn(0, 1439),
                    "targetPackages" to cleanPkgs,
                    "restrictionType" to restrictionType.name,
                    "enabled" to enabled,
                    "timeZone" to tz,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (!specificDate.isNullOrBlank()) {
                    updateMap["specificDate"] = specificDate.take(16)
                }
                docRef.update(updateMap.filterValues { it != null }).await()
            }
            val nextVersion = device.policyVersion + 1L
            db.collection("child_devices").document(device.deviceId).update(
                mapOf("policyVersion" to nextVersion, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            issueRemoteCommand(
                device = device,
                commandType = CommandType.SYNC_POLICY,
                packageName = "",
                payload = "Schedule updated: $trimmedName",
                policyVersion = nextVersion,
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSchedule(device: ChildDevice, scheduleId: String): Result<Unit> {
        val path = "schedules/$scheduleId"
        return try {
            requireUserId()
            db.collection("schedules").document(scheduleId).delete().await()
            val nextVersion = device.policyVersion + 1L
            db.collection("child_devices").document(device.deviceId).update(
                mapOf("policyVersion" to nextVersion, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun issueRemoteCommand(
        device: ChildDevice,
        commandType: CommandType,
        packageName: String,
        payload: String,
        policyVersion: Long,
        ttlMinutes: Int = 30,
    ): Result<String> {
        val parentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val commandId = "cmd_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "remote_commands/$commandId"
        return try {
            val data = mapOf(
                "parentUid" to parentUid,
                "childUid" to device.childUid,
                "deviceId" to device.deviceId,
                "commandType" to commandType.name,
                "packageName" to packageName.take(180),
                "payload" to payload.take(2000),
                "idempotencyKey" to "idem_$commandId",
                "policyVersion" to policyVersion.coerceAtLeast(1L),
                "issuedAt" to FieldValue.serverTimestamp(),
                "expiresAtMillis" to (System.currentTimeMillis() + ttlMinutes * 60_000L),
                "status" to CommandStatus.PENDING.name,
            )
            db.collection("remote_commands").document(commandId).set(data).await()
            Result.success(commandId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun revokeChildDevice(device: ChildDevice): Result<Unit> {
        val parentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "child_devices/${device.deviceId}"
        return try {
            val nextVersion = device.policyVersion + 1L
            issueRemoteCommand(
                device = device,
                commandType = CommandType.REVOKE_DEVICE,
                packageName = "",
                payload = "Parent revoked supervision enrollment",
                policyVersion = nextVersion,
            )
            db.collection("child_devices").document(device.deviceId).update(
                mapOf(
                    "enrollmentStatus" to "REVOKED",
                    "deviceLocked" to false,
                    "policyVersion" to nextVersion,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            logActivity(
                deviceId = device.deviceId,
                parentUid = parentUid,
                childUid = device.childUid,
                activityType = "DEVICE_REVOKED",
                packageName = "",
                title = "Revoked ${device.childName}'s device",
                metadata = "Supervision enrollment revoked by parent",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // 5. Bonus Time Request Workflow (Child Request -> Parent Approve/Reject)
    // ---------------------------------------------------------
    suspend fun submitTimeRequest(
        deviceId: String,
        parentUid: String,
        packageName: String,
        appName: String,
        requestedMinutes: Int,
        currentUsageMillis: Long,
        reason: String,
    ): Result<String> {
        val childUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val requestId = "req_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "time_requests/$requestId"
        return try {
            val data = mapOf(
                "deviceId" to deviceId,
                "parentUid" to parentUid,
                "childUid" to childUid,
                "packageName" to packageName.take(180),
                "appName" to appName.take(120).ifBlank { "Device Screen Time" },
                "requestedMinutes" to requestedMinutes.coerceIn(1, 480),
                "currentUsageMillis" to currentUsageMillis.coerceAtLeast(0L),
                "reason" to reason.trim().take(300),
                "status" to TimeRequestStatus.PENDING.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "approvedMinutes" to 0,
            )
            db.collection("time_requests").document(requestId).set(data).await()
            Result.success(requestId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun respondToTimeRequest(
        device: ChildDevice,
        request: TimeRequest,
        approved: Boolean,
        approvedMinutes: Int,
        parentNote: String = "",
    ): Result<Unit> {
        val parentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "time_requests/${request.id}"
        return try {
            val status = if (approved) TimeRequestStatus.APPROVED else TimeRequestStatus.REJECTED
            val granted = if (approved) approvedMinutes.coerceIn(1, 480) else 0
            val updateData = mapOf(
                "status" to status.name,
                "approvedAt" to FieldValue.serverTimestamp(),
                "approvedMinutes" to granted,
                "parentNote" to parentNote.trim().take(300).ifBlank { null },
            ).filterValues { it != null }
            db.collection("time_requests").document(request.id).update(updateData).await()

            if (approved && granted > 0) {
                val nextVersion = device.policyVersion + 1L
                val bonusMillis = granted * 60_000L
                val expiresAt = System.currentTimeMillis() + bonusMillis + 2 * 60 * 60_000L
                if (request.packageName.isNotBlank()) {
                    val policyId = "${device.deviceId}_${TimeFormatting.sanitizeForDocId(request.packageName)}".take(120)
                    val policyRef = db.collection("control_policies").document(policyId)
                    val existingSnap = policyRef.get().await()
                    if (existingSnap.exists()) {
                        val existingBonus = existingSnap.getLong("bonusTimeMillis") ?: 0L
                        policyRef.update(
                            mapOf(
                                "bonusTimeMillis" to (existingBonus + bonusMillis),
                                "bonusExpiresAtMillis" to expiresAt,
                                "tempUnlockUntilMillis" to (System.currentTimeMillis() + bonusMillis),
                                "blocked" to false,
                                "policyVersion" to nextVersion,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            )
                        ).await()
                    } else {
                        policyRef.set(
                            mapOf(
                                "parentUid" to parentUid,
                                "childUid" to device.childUid,
                                "deviceId" to device.deviceId,
                                "packageName" to request.packageName.take(180),
                                "appName" to request.appName.take(120),
                                "restrictionType" to RestrictionType.NONE.name,
                                "dailyLimitMillis" to 0L,
                                "weeklyLimitMillis" to 0L,
                                "allowedDays" to listOf(1, 2, 3, 4, 5, 6, 7),
                                "allowedWindowStartMin" to 0,
                                "allowedWindowEndMin" to 1439,
                                "blocked" to false,
                                "alwaysAllowed" to false,
                                "resetTime" to "%02d:00".format(device.resetHour.coerceIn(0, 23)),
                                "bonusTimeMillis" to bonusMillis,
                                "bonusExpiresAtMillis" to expiresAt,
                                "tempUnlockUntilMillis" to (System.currentTimeMillis() + bonusMillis),
                                "policyVersion" to nextVersion,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            )
                        ).await()
                    }
                } else {
                    db.collection("child_devices").document(device.deviceId).update(
                        mapOf(
                            "bonusDeviceMinutesToday" to (device.bonusDeviceMinutesToday + granted).coerceAtMost(720L),
                            "deviceLocked" to false,
                            "policyVersion" to nextVersion,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                }
                issueRemoteCommand(
                    device = device,
                    commandType = CommandType.GRANT_BONUS_TIME,
                    packageName = request.packageName,
                    payload = "Approved +$granted min for ${request.appName}",
                    policyVersion = nextVersion,
                )
            }

            logActivity(
                deviceId = device.deviceId,
                parentUid = parentUid,
                childUid = device.childUid,
                activityType = if (approved) "BONUS_TIME_APPROVED" else "BONUS_TIME_REJECTED",
                packageName = request.packageName,
                title = if (approved) "Approved +${granted}m for ${request.appName}" else "Declined time request for ${request.appName}",
                metadata = parentNote.ifBlank { request.reason }.take(300),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // 6. Child Device Telemetry, Inventory, Usage & Command Ack
    // ---------------------------------------------------------
    suspend fun pushChildHeartbeat(
        deviceId: String,
        deviceOwnerMode: Boolean,
        batteryLevel: Int,
        todayScreenTimeMillis: Long,
        accessibilityEnabled: Boolean,
        usageAccessEnabled: Boolean,
    ): Result<Unit> {
        val path = "child_devices/$deviceId"
        return try {
            requireUserId()
            val now = System.currentTimeMillis()
            db.collection("child_devices").document(deviceId).update(
                mapOf(
                    "deviceName" to (Build.MODEL ?: "Android Device").take(120),
                    "deviceModel" to "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(120),
                    "androidVersion" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})".take(40),
                    "deviceOwnerMode" to deviceOwnerMode,
                    "lastSeenMillis" to now,
                    "lastSyncMillis" to now,
                    "todayScreenTimeMillis" to todayScreenTimeMillis.coerceAtLeast(0L),
                    "batteryLevel" to batteryLevel.coerceIn(-1, 100),
                    "accessibilityEnabled" to accessibilityEnabled,
                    "usageAccessEnabled" to usageAccessEnabled,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun uploadAppInventoryBatch(
        deviceId: String,
        parentUid: String,
        items: List<AppInventoryItem>,
    ): Result<Unit> {
        val childUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "app_inventory"
        return try {
            // Chunk in batches of 400 to respect Firestore batch limits
            items.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { app ->
                    val docId = "${deviceId}_${TimeFormatting.sanitizeForDocId(app.packageName)}".take(120)
                    val ref = db.collection("app_inventory").document(docId)
                    batch.set(
                        ref,
                        mapOf(
                            "deviceId" to deviceId,
                            "parentUid" to parentUid,
                            "childUid" to childUid,
                            "packageName" to app.packageName.take(180),
                            "appName" to app.appName.take(120).ifBlank { app.packageName.take(120) },
                            "category" to app.category,
                            "installed" to app.installed,
                            "systemApp" to app.systemApp,
                            "protectedApp" to app.protectedApp,
                            "todayUsageMillis" to app.todayUsageMillis.coerceAtLeast(0L),
                            "weekUsageMillis" to app.weekUsageMillis.coerceAtLeast(0L),
                            "launchCountToday" to app.launchCountToday.coerceAtLeast(0L),
                            "lastUpdated" to FieldValue.serverTimestamp(),
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun uploadDailyUsageBatch(
        deviceId: String,
        parentUid: String,
        records: List<AppUsageDaily>,
    ): Result<Unit> {
        val childUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "app_usage_daily"
        return try {
            records.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { rec ->
                    val docId = "${deviceId}_${rec.date}_${TimeFormatting.sanitizeForDocId(rec.packageName)}".take(120)
                    val ref = db.collection("app_usage_daily").document(docId)
                    batch.set(
                        ref,
                        mapOf(
                            "deviceId" to deviceId,
                            "parentUid" to parentUid,
                            "childUid" to childUid,
                            "packageName" to rec.packageName.take(180),
                            "appName" to rec.appName.take(120).ifBlank { rec.packageName.take(120) },
                            "category" to rec.category,
                            "date" to rec.date,
                            "usageMillis" to rec.usageMillis.coerceIn(0L, 86_400_000L),
                            "launchCount" to rec.launchCount.coerceAtLeast(0L),
                            "restrictionHits" to rec.restrictionHits.coerceAtLeast(0L),
                            "lastUpdated" to FieldValue.serverTimestamp(),
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun acknowledgeCommand(
        commandId: String,
        status: CommandStatus,
        errorMessage: String? = null,
    ): Result<Unit> {
        val path = "remote_commands/$commandId"
        return try {
            requireUserId()
            val update = mutableMapOf<String, Any>(
                "status" to status.name,
                "acknowledgedAt" to FieldValue.serverTimestamp(),
            )
            if (status == CommandStatus.APPLIED) {
                update["appliedAt"] = FieldValue.serverTimestamp()
            }
            if (!errorMessage.isNullOrBlank()) {
                update["errorMessage"] = errorMessage.take(400)
            }
            db.collection("remote_commands").document(commandId).update(update).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun logActivity(
        deviceId: String,
        parentUid: String,
        childUid: String,
        activityType: String,
        packageName: String,
        title: String,
        metadata: String,
    ): Result<Unit> {
        val activityId = "act_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "device_activity/$activityId"
        return try {
            requireUserId()
            db.collection("device_activity").document(activityId).set(
                mapOf(
                    "deviceId" to deviceId,
                    "parentUid" to parentUid,
                    "childUid" to childUid,
                    "activityType" to activityType.take(64),
                    "packageName" to packageName.take(180),
                    "title" to title.take(140),
                    "metadata" to metadata.take(500),
                    "timestamp" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
