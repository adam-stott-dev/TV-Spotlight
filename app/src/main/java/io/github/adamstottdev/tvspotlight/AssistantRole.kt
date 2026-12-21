package io.github.adamstottdev.tvspotlight

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * Whether TV Spotlight is the TV's default assistant, which is what the remote's mic button opens.
 * Android TV hides the setting, so [openPicker] opens the screen directly.
 */
object AssistantRole {

    fun isDefault(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)?.let { roles ->
                if (roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                    return roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                }
            }
        }
        val assistant = Settings.Secure.getString(context.contentResolver, "assistant").orEmpty()
        return assistant.startsWith(context.packageName + "/")
    }

    /**
     * Opens the "Default digital assistant app" screen. Android only lets system apps open it,
     * and the general "Default apps" list crashes on TVs without voice input settings, so on most
     * TVs this returns false and the user needs [adbCommand].
     */
    fun openPicker(context: Context): Boolean = try {
        context.startActivity(
            Intent("android.intent.action.MANAGE_DEFAULT_APP")
                .putExtra("android.intent.extra.ROLE_NAME", "android.app.role.ASSISTANT")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (e: Exception) {
        false
    }

    /** Opens the picker from a computer, where adb is allowed to. */
    const val ADB_COMMAND =
        "adb shell am start -a android.intent.action.MANAGE_DEFAULT_APP " +
            "--es android.intent.extra.ROLE_NAME android.app.role.ASSISTANT"
}
