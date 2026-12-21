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

    /** Opens the "Default digital assistant app" screen. False if this TV has none. */
    fun openPicker(context: Context): Boolean {
        val intents = listOf(
            Intent("android.intent.action.MANAGE_DEFAULT_APP")
                .putExtra("android.intent.extra.ROLE_NAME", "android.app.role.ASSISTANT"),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
        )
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: Exception) {
                // Try the next one.
            }
        }
        return false
    }
}
