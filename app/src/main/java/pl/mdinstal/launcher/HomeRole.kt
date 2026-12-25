package pl.mdinstal.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** Rola ekranu głównego. Alias pozwala ją oddać po serii awarii. */
object HomeRole {
    private fun alias(context: Context) =
        ComponentName(context.packageName, "pl.mdinstal.launcher.HomeAlias")

    fun isDefault(context: Context): Boolean =
        context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            alias(context),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    fun ask(activity: Activity) {
        setEnabled(activity, true)
        val roles = activity.getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
        } else {
            openSettings(activity)
        }
    }

    fun openSettings(activity: Activity) {
        runCatching { activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}
