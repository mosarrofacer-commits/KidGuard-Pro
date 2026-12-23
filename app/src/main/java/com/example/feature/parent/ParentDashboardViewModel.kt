package com.example.feature.parent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.UiState
import com.example.core.domain.AppInventoryItem
import com.example.core.domain.AppUsageDaily
import com.example.core.domain.ChildDevice
import com.example.core.domain.ControlPolicy
import com.example.core.domain.DeviceActivity
import com.example.core.domain.PairingSession
import com.example.core.domain.ParentProfile
import com.example.core.domain.RemoteCommand
import com.example.core.domain.RestrictionType
import com.example.core.domain.ScheduleRule
import com.example.core.domain.ScheduleType
import com.example.core.domain.TimeRequest
import com.example.data.remote.KidGuardFirestoreRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ParentDashboardData(
    val profile: ParentProfile? = null,
    val devices: List<ChildDevice> = emptyList(),
    val selectedDevice: ChildDevice? = null,
    val appInventory: List<AppInventoryItem> = emptyList(),
    val policies: List<ControlPolicy> = emptyList(),
    val schedules: List<ScheduleRule> = emptyList(),
    val dailyUsage: List<AppUsageDaily> = emptyList(),
    val remoteCommands: List<RemoteCommand> = emptyList(),
    val timeRequests: List<TimeRequest> = emptyList(),
    val activityLogs: List<DeviceActivity> = emptyList(),
)

data class ParentActionBanner(
    val message: String,
    val isError: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ParentDashboardViewModel(
    private val repository: KidGuardFirestoreRepository,
    private val parentUid: String,
) : ViewModel() {

    private val _selectedDeviceId = MutableStateFlow<String?>(null)
    val selectedDeviceId: StateFlow<String?> = _selectedDeviceId.asStateFlow()

    private val _activePairingSession = MutableStateFlow<PairingSession?>(null)
    val activePairingSession: StateFlow<PairingSession?> = _activePairingSession.asStateFlow()

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _actionBanner = MutableStateFlow<ParentActionBanner?>(null)
    val actionBanner: StateFlow<ParentActionBanner?> = _actionBanner.asStateFlow()

    private fun <T> Flow<T>.wrapUiState(): Flow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { e ->
                val firestoreError = generateSequence(e) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && e is CancellationException) throw e
                emit(
                    UiState.Error(
                        firestoreError?.localizedMessage
                            ?: e.localizedMessage
                            ?: "Unable to synchronize family dashboard data."
                    )
                )
            }

    private val parentOverviewFlow: Flow<Triple<ParentProfile?, List<ChildDevice>, List<TimeRequest>>> =
        combine(
            repository.observeParentProfile(parentUid),
            repository.observeParentChildDevices(parentUid),
            repository.observeTimeRequests("parentUid", parentUid, null),
        ) { profile, devices, requests ->
            Triple(profile, devices, requests)
        }

    val uiState: StateFlow<UiState<ParentDashboardData>> =
        combine(
            parentOverviewFlow,
            repository.observeRemoteCommands("parentUid", parentUid, null),
            repository.observeActivityLogs("parentUid", parentUid, null),
            _selectedDeviceId,
        ) { overview, commands, logs, requestedDeviceId ->
            val (profile, devices, requests) = overview
            val activeDevices = devices.filter { it.enrollmentStatus != "REVOKED" }
            val chosen = activeDevices.firstOrNull { it.deviceId == requestedDeviceId }
                ?: activeDevices.firstOrNull()
            Quad(profile, activeDevices, chosen, Triple(commands, requests, logs))
        }.flatMapLatest { (profile, devices, selected, extras) ->
            val (allCommands, allRequests, allLogs) = extras
            if (selected == null) {
                flowOf(
                    ParentDashboardData(
                        profile = profile,
                        devices = devices,
                        selectedDevice = null,
                        remoteCommands = allCommands,
                        timeRequests = allRequests,
                        activityLogs = allLogs,
                    )
                )
            } else {
                combine(
                    repository.observeAppInventory("parentUid", parentUid, selected.deviceId),
                    repository.observePolicies("parentUid", parentUid, selected.deviceId),
                    repository.observeSchedules("parentUid", parentUid, selected.deviceId),
                    repository.observeDailyUsage("parentUid", parentUid, selected.deviceId),
                ) { inventory, policies, schedules, usage ->
                    ParentDashboardData(
                        profile = profile,
                        devices = devices,
                        selectedDevice = selected,
                        appInventory = inventory,
                        policies = policies,
                        schedules = schedules,
                        dailyUsage = usage,
                        remoteCommands = allCommands,
                        timeRequests = allRequests,
                        activityLogs = allLogs,
                    )
                }
            }
        }
            .wrapUiState()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = UiState.Loading,
            )

    fun selectDevice(deviceId: String) {
        _selectedDeviceId.value = deviceId
    }

    fun clearBanner() {
        _actionBanner.value = null
    }

    fun clearPairingSession() {
        _activePairingSession.value = null
    }

    fun createPairingSession(childLabel: String, parentPin: String) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.createPairingSession(childLabel, parentPin)
            _isMutating.value = false
            result.fold(
                onSuccess = { session ->
                    _activePairingSession.value = session
                    _actionBanner.value = ParentActionBanner("Pairing code ${session.code} ready for 10 minutes.")
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Failed to create pairing session.",
                        isError = true
                    )
                }
            )
        }
    }

    fun saveAppPolicy(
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
    ) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.saveAppPolicyAndNotify(
                device = device,
                packageName = packageName,
                appName = appName,
                blocked = blocked,
                alwaysAllowed = alwaysAllowed,
                restrictionType = restrictionType,
                dailyLimitMinutes = dailyLimitMinutes,
                weeklyLimitMinutes = weeklyLimitMinutes,
                allowedDays = allowedDays,
                allowedWindowStartMin = allowedWindowStartMin,
                allowedWindowEndMin = allowedWindowEndMin,
                tempUnlockMinutes = tempUnlockMinutes,
            )
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    val label = when {
                        tempUnlockMinutes > 0 -> "Temporarily unlocked $appName for ${tempUnlockMinutes}m."
                        blocked -> "Locked $appName remotely."
                        alwaysAllowed -> "Marked $appName as Always Allowed."
                        else -> "Updated controls for $appName."
                    }
                    _actionBanner.value = ParentActionBanner(label)
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Could not save app policy.",
                        isError = true
                    )
                }
            )
        }
    }

    fun toggleFullDeviceLock(
        device: ChildDevice,
        lock: Boolean,
        reason: String = "Locked by parent",
        unlockAfterMinutes: Int = 0,
    ) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.toggleFullDeviceLock(device, lock, reason, unlockAfterMinutes)
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _actionBanner.value = ParentActionBanner(
                        if (lock) "Lock command sent to ${device.childName}'s device."
                        else "Unlock command sent to ${device.childName}'s device."
                    )
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Failed to update device lock state.",
                        isError = true
                    )
                }
            )
        }
    }

    fun updateDeviceScreenTimeLimits(
        device: ChildDevice,
        dailyMinutes: Long,
        weekendMinutes: Long,
        weeklyMinutes: Long,
        resetHour: Int,
    ) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.updateDeviceScreenTimeLimits(
                device = device,
                dailyMinutes = dailyMinutes,
                weekendMinutes = weekendMinutes,
                weeklyMinutes = weeklyMinutes,
                resetHour = resetHour,
            )
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _actionBanner.value = ParentActionBanner("Updated screen-time limits for ${device.childName}.")
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Failed to update screen-time limits.",
                        isError = true
                    )
                }
            )
        }
    }

    fun saveSchedule(
        device: ChildDevice,
        scheduleId: String?,
        scheduleName: String,
        selectedDays: List<Int>,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        targetPackages: List<String>,
        restrictionType: ScheduleType,
        enabled: Boolean,
        specificDate: String?,
    ) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.saveSchedule(
                device = device,
                scheduleId = scheduleId,
                scheduleName = scheduleName,
                selectedDays = selectedDays,
                startTimeMinutes = startTimeMinutes,
                endTimeMinutes = endTimeMinutes,
                targetPackages = targetPackages,
                restrictionType = restrictionType,
                enabled = enabled,
                specificDate = specificDate,
            )
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _actionBanner.value = ParentActionBanner("Saved schedule \"$scheduleName\".")
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Could not save schedule.",
                        isError = true
                    )
                }
            )
        }
    }

    fun deleteSchedule(device: ChildDevice, scheduleId: String) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.deleteSchedule(device, scheduleId)
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _actionBanner.value = ParentActionBanner("Schedule deleted.")
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Failed to delete schedule.",
                        isError = true
                    )
                }
            )
        }
    }

    fun respondToTimeRequest(
        device: ChildDevice,
        request: TimeRequest,
        approved: Boolean,
        approvedMinutes: Int,
        parentNote: String = "",
    ) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.respondToTimeRequest(device, request, approved, approvedMinutes, parentNote)
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _actionBanner.value = ParentActionBanner(
                        if (approved) "Approved +${approvedMinutes}m for ${request.appName}."
                        else "Declined time request for ${request.appName}."
                    )
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Failed to process time request.",
                        isError = true
                    )
                }
            )
        }
    }

    fun revokeChildDevice(device: ChildDevice) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.revokeChildDevice(device)
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    if (_selectedDeviceId.value == device.deviceId) {
                        _selectedDeviceId.value = null
                    }
                    _actionBanner.value = ParentActionBanner("Revoked ${device.childName}'s device enrollment.")
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Failed to revoke device.",
                        isError = true
                    )
                }
            )
        }
    }

    fun updateParentSettings(
        dailyDeviceLimitMinutes: Int,
        defaultResetHour: Int,
        bonusTimeEnabled: Boolean,
        notificationsEnabled: Boolean,
        dataRetentionDays: Int,
    ) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.updateParentSettings(
                dailyDeviceLimitMinutes = dailyDeviceLimitMinutes,
                defaultResetHour = defaultResetHour,
                bonusTimeEnabled = bonusTimeEnabled,
                notificationsEnabled = notificationsEnabled,
                dataRetentionDays = dataRetentionDays,
            )
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _actionBanner.value = ParentActionBanner("Parent preferences saved.")
                },
                onFailure = { err ->
                    _actionBanner.value = ParentActionBanner(
                        err.localizedMessage ?: "Failed to save preferences.",
                        isError = true
                    )
                }
            )
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
