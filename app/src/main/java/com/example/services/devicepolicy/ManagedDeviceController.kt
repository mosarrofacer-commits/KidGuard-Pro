package com.example.services.devicepolicy

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.example.core.domain.EnforcementMode
import com.example.core.security.EssentialAllowlist

class KidGuardDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
    }
}

data class ManagedActionResult(
    val succeeded: Boolean,
    val modeUsed: EnforcementMode,
    val detail: String,
)

class ManagedDeviceController(private val context: Context) {
    private val dpm: DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    val adminComponent: ComponentName
        get() = ComponentName(context, KidGuardDeviceAdminReceiver::class.java)

    fun isDeviceOwner(): Boolean = try {
        dpm?.isDeviceOwnerApp(context.packageName) == true
    } catch (_: Exception) {
        false
    }

    fun isDeviceAdmin(): Boolean = try {
        dpm?.isAdminActive(adminComponent) == true
    } catch (_: Exception) {
        false
    }

    fun currentEnforcementMode(): EnforcementMode =
        if (isDeviceOwner()) EnforcementMode.MANAGED_DEVICE_OWNER else EnforcementMode.STANDARD_CONSUMER

    /**
     * Mode B native package suspension. Strictly verifies Device Owner privileges and protects
     * critical system/emergency packages before invoking setPackagesSuspended().
     */
    fun setPackageSuspended(packageName: String, suspend: Boolean): ManagedActionResult {
        if (EssentialAllowlist.isProtectedPackage(context, packageName)) {
            return ManagedActionResult(
                succeeded = false,
                modeUsed = currentEnforcementMode(),
                detail = EssentialAllowlist.getProtectionReason(packageName, context.packageName),
            )
        }
        if (!isDeviceOwner()) {
            return ManagedActionResult(
                succeeded = false,
                modeUsed = EnforcementMode.STANDARD_CONSUMER,
                detail = "Device Owner privileges are not provisioned; enforced via Standard Consumer Mode.",
            )
        }
        return try {
            val failed = dpm?.setPackagesSuspended(adminComponent, arrayOf(packageName), suspend)
            if (failed.isNullOrEmpty()) {
                ManagedActionResult(
                    succeeded = true,
                    modeUsed = EnforcementMode.MANAGED_DEVICE_OWNER,
                    detail = if (suspend) "Package suspended natively via DevicePolicyManager." else "Package unsuspended natively.",
                )
            } else {
                ManagedActionResult(
                    succeeded = false,
                    modeUsed = EnforcementMode.MANAGED_DEVICE_OWNER,
                    detail = "Android OS declined suspension for protected package $packageName.",
                )
            }
        } catch (e: SecurityException) {
            ManagedActionResult(
                succeeded = false,
                modeUsed = currentEnforcementMode(),
                detail = "SecurityException: ${e.localizedMessage ?: "Insufficient device management permission."}",
            )
        } catch (e: Exception) {
            ManagedActionResult(
                succeeded = false,
                modeUsed = currentEnforcementMode(),
                detail = "Native suspension failed: ${e.localizedMessage ?: "Unsupported package."}",
            )
        }
    }

    /**
     * Mode B native screen lock via DevicePolicyManager.lockNow() when authorized.
     */
    fun lockDeviceScreenNow(): ManagedActionResult {
        if (!isDeviceOwner() && !isDeviceAdmin()) {
            return ManagedActionResult(
                succeeded = false,
                modeUsed = EnforcementMode.STANDARD_CONSUMER,
                detail = "Standard Mode active: displaying KidGuard Pro full-screen restriction experience (native OS lock requires Device Owner/Admin).",
            )
        }
        return try {
            dpm?.lockNow()
            ManagedActionResult(
                succeeded = true,
                modeUsed = currentEnforcementMode(),
                detail = "Device locked natively via DevicePolicyManager.lockNow().",
            )
        } catch (e: Exception) {
            ManagedActionResult(
                succeeded = false,
                modeUsed = currentEnforcementMode(),
                detail = "Native lockNow unavailable: ${e.localizedMessage}",
            )
        }
    }
}
