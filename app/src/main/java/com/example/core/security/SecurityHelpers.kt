package com.example.core.security

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telecom.TelecomManager
import java.security.MessageDigest
import java.security.SecureRandom

object PinSecurity {
    private const val PAIRING_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun generateSalt(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashPin(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "$salt:$pin:kidguard_pro_v1".toByteArray(Charsets.UTF_8)
        var current = digest.digest(input)
        // Iterative stretching for PIN resistance
        repeat(1000) {
            digest.reset()
            current = digest.digest(current + salt.toByteArray(Charsets.UTF_8))
        }
        return current.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(pin: String, salt: String, expectedHash: String): Boolean {
        if (pin.isBlank() || salt.isBlank() || expectedHash.isBlank()) return false
        val actual = hashPin(pin, salt)
        return MessageDigest.isEqual(actual.toByteArray(Charsets.UTF_8), expectedHash.toByteArray(Charsets.UTF_8))
    }

    fun generatePairingCode(): String = buildString(6) {
        repeat(6) {
            append(PAIRING_ALPHABET[secureRandom.nextInt(PAIRING_ALPHABET.length)])
        }
    }

    fun encodePairingQrPayload(code: String): String =
        "kidguard://pair?code=${code.uppercase()}"

    fun decodePairingCodeFromQr(rawText: String): String? {
        val trimmed = rawText.trim()
        if (trimmed.matches(Regex("^[A-Za-z0-9]{6}$"))) {
            return trimmed.uppercase()
        }
        return try {
            val uri = Uri.parse(trimmed)
            if (uri.scheme == "kidguard" && uri.host == "pair") {
                val code = uri.getQueryParameter("code")?.trim()?.uppercase()
                if (code != null && code.matches(Regex("^[A-Z0-9]{6}$"))) code else null
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}

object EssentialAllowlist {
    private val CORE_PROTECTED_PACKAGES = setOf(
        "com.android.systemui",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
        "com.android.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.google.android.marvin.talkback",
        "com.android.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.miui.home",
    )

    fun isProtectedPackage(packageName: String, ownPackageName: String = ""): Boolean {
        if (packageName.isBlank()) return true
        if (ownPackageName.isNotBlank() && packageName == ownPackageName) return true
        if (packageName in CORE_PROTECTED_PACKAGES) return true
        if (packageName.contains("emergency", ignoreCase = true)) return true
        if (packageName.contains("telecom", ignoreCase = true)) return true
        if (packageName.contains("dialer", ignoreCase = true)) return true
        if (packageName.contains("accessibility", ignoreCase = true)) return true
        return false
    }

    fun isProtectedPackage(context: Context, packageName: String): Boolean {
        if (isProtectedPackage(packageName, context.packageName)) return true
        val telecom = context.getSystemService(TelecomManager::class.java)
        val defaultDialer = try {
            telecom?.defaultDialerPackage
        } catch (_: Exception) {
            null
        }
        if (defaultDialer != null && packageName == defaultDialer) return true

        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val defaultLauncher = try {
            context.packageManager.resolveActivity(homeIntent, 0)?.activityInfo?.packageName
        } catch (_: Exception) {
            null
        }
        if (defaultLauncher != null && packageName == defaultLauncher) return true

        return false
    }

    fun getProtectionReason(packageName: String, ownPackageName: String = ""): String = when {
        packageName == ownPackageName -> "KidGuard Pro cannot be restricted to preserve parental supervision."
        packageName.contains("dialer", true) || packageName.contains("phone", true) || packageName.contains("emergency", true) ->
            "Emergency calling and phone dialer apps are permanently protected for child safety."
        else -> "Critical system, launcher, or accessibility component cannot be blocked."
    }
}
