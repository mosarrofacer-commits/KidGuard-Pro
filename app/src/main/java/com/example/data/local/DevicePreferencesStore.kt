package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.domain.DeviceRole
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.kidGuardDataStore: DataStore<Preferences> by preferencesDataStore(name = "kidguard_prefs")

data class LocalDevicePreferences(
    val role: DeviceRole = DeviceRole.UNSET,
    val localDeviceId: String = "",
    val enrolledParentUid: String = "",
    val enrolledParentName: String = "",
    val enrolledChildName: String = "",
    val parentPinSalt: String = "",
    val parentPinHash: String = "",
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val accessibilityDisclosedAndConsented: Boolean = false,
)

class DevicePreferencesStore(private val context: Context) {

    private object Keys {
        val ROLE = stringPreferencesKey("device_role")
        val LOCAL_DEVICE_ID = stringPreferencesKey("local_device_id")
        val ENROLLED_PARENT_UID = stringPreferencesKey("enrolled_parent_uid")
        val ENROLLED_PARENT_NAME = stringPreferencesKey("enrolled_parent_name")
        val ENROLLED_CHILD_NAME = stringPreferencesKey("enrolled_child_name")
        val PARENT_PIN_SALT = stringPreferencesKey("parent_pin_salt")
        val PARENT_PIN_HASH = stringPreferencesKey("parent_pin_hash")
        val THEME_PREF = stringPreferencesKey("theme_preference")
        val ACCESSIBILITY_CONSENT = booleanPreferencesKey("accessibility_consent")
    }

    val preferencesFlow: Flow<LocalDevicePreferences> = context.kidGuardDataStore.data.map { prefs ->
        LocalDevicePreferences(
            role = DeviceRole.fromRaw(prefs[Keys.ROLE]),
            localDeviceId = prefs[Keys.LOCAL_DEVICE_ID].orEmpty(),
            enrolledParentUid = prefs[Keys.ENROLLED_PARENT_UID].orEmpty(),
            enrolledParentName = prefs[Keys.ENROLLED_PARENT_NAME].orEmpty(),
            enrolledChildName = prefs[Keys.ENROLLED_CHILD_NAME].orEmpty(),
            parentPinSalt = prefs[Keys.PARENT_PIN_SALT].orEmpty(),
            parentPinHash = prefs[Keys.PARENT_PIN_HASH].orEmpty(),
            themePreference = ThemePreference.entries.firstOrNull { it.name == prefs[Keys.THEME_PREF] }
                ?: ThemePreference.SYSTEM,
            accessibilityDisclosedAndConsented = prefs[Keys.ACCESSIBILITY_CONSENT] ?: false,
        )
    }

    suspend fun getOrCreateLocalDeviceId(): String {
        val current = context.kidGuardDataStore.data.first()[Keys.LOCAL_DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val newId = "kgd_" + UUID.randomUUID().toString().replace("-", "").take(16)
        context.kidGuardDataStore.edit { it[Keys.LOCAL_DEVICE_ID] = newId }
        return newId
    }

    suspend fun setRole(role: DeviceRole) {
        context.kidGuardDataStore.edit { it[Keys.ROLE] = role.name }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.kidGuardDataStore.edit { it[Keys.THEME_PREF] = theme.name }
    }

    suspend fun setAccessibilityConsent(accepted: Boolean) {
        context.kidGuardDataStore.edit { it[Keys.ACCESSIBILITY_CONSENT] = accepted }
    }

    suspend fun saveChildEnrollment(
        deviceId: String,
        parentUid: String,
        parentName: String,
        childName: String,
        pinSalt: String,
        pinHash: String,
    ) {
        context.kidGuardDataStore.edit { prefs ->
            prefs[Keys.ROLE] = DeviceRole.CHILD.name
            prefs[Keys.LOCAL_DEVICE_ID] = deviceId
            prefs[Keys.ENROLLED_PARENT_UID] = parentUid
            prefs[Keys.ENROLLED_PARENT_NAME] = parentName
            prefs[Keys.ENROLLED_CHILD_NAME] = childName
            prefs[Keys.PARENT_PIN_SALT] = pinSalt
            prefs[Keys.PARENT_PIN_HASH] = pinHash
        }
    }

    suspend fun clearChildEnrollment() {
        context.kidGuardDataStore.edit { prefs ->
            prefs[Keys.ROLE] = DeviceRole.UNSET.name
            prefs.remove(Keys.ENROLLED_PARENT_UID)
            prefs.remove(Keys.ENROLLED_PARENT_NAME)
            prefs.remove(Keys.ENROLLED_CHILD_NAME)
            prefs.remove(Keys.PARENT_PIN_SALT)
            prefs.remove(Keys.PARENT_PIN_HASH)
        }
    }
}
