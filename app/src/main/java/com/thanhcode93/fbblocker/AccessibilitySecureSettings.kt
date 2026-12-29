package com.thanhcode93.fbblocker

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Directly reads/writes the OS-level Accessibility settings (Settings.Secure) so our own
 * FbAccessibilityService can be turned fully ON/OFF at the system level — not just left
 * "idle" inside its own packageNames filter — automatically as the user enters or leaves
 * Facebook/TikTok.
 *
 * Writing these secure settings requires android.permission.WRITE_SECURE_SETTINGS, which a
 * normal (non-system, non-device-owner) app can only obtain by being granted it over ADB
 * from a computer with the device connected and USB debugging on:
 *
 *   adb shell pm grant com.thanhcode93.fbblocker android.permission.WRITE_SECURE_SETTINGS
 *
 * This grant is one-time per install and survives reboots (it's lost again only if the app
 * is uninstalled, or the user revokes it).
 *
 * We only ever touch OUR OWN component inside the colon-separated enabled-services list, so
 * any other accessibility service the user has running (TalkBack, etc.) is preserved as-is.
 */
object AccessibilitySecureSettings {

    private const val SEP = ':'

    private fun ourComponent(ctx: Context): String =
        "${ctx.packageName}/${FbAccessibilityService::class.java.name}"

    private fun currentList(ctx: Context): List<String> {
        val raw = Settings.Secure.getString(
            ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return emptyList()
        return raw.split(SEP).map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun hasWriteSecureSettings(ctx: Context): Boolean {
        return ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isOursEnabledAtOsLevel(ctx: Context): Boolean =
        ourComponent(ctx) in currentList(ctx)

    /**
     * Adds our own component to the enabled list (no-op if already present) and makes sure
     * the master Accessibility switch is on. Returns false if the write permission is
     * missing (caller should then fall back to asking the user to grant it).
     */
    fun enableOurs(ctx: Context): Boolean {
        if (!hasWriteSecureSettings(ctx)) return false
        val component = ourComponent(ctx)
        val list = currentList(ctx)
        if (component !in list) {
            val newList = list + component
            Settings.Secure.putString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                newList.joinToString(SEP.toString())
            )
        }
        Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        return true
    }

    /**
     * Removes only our own component from the enabled list, preserving any other
     * accessibility services the user has running. Turns the master switch off only if
     * nothing else is left enabled. Returns false if the write permission is missing.
     */
    fun disableOurs(ctx: Context): Boolean {
        if (!hasWriteSecureSettings(ctx)) return false
        val component = ourComponent(ctx)
        val list = currentList(ctx)
        if (component in list) {
            val newList = list - component
            Settings.Secure.putString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                newList.joinToString(SEP.toString())
            )
            Settings.Secure.putInt(
                ctx.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                if (newList.isEmpty()) 0 else 1
            )
        }
        return true
    }
}
