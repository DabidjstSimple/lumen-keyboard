package com.lumen.keyboard

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

object BuildInfo {
    const val VERSION_NAME = "1.6.0"
}

/**
 * Switches the launcher icon between the default gem and a minimal keyboard mark by
 * enabling one launcher alias and disabling the other. Exactly one launcher entry always
 * stays active.
 */
object AppIconSwitcher {
    fun apply(context: Context, alternate: Boolean): Boolean = runCatching {
        val pm = context.packageManager
        val pkg = context.packageName
        val main = ComponentName(pkg, "$pkg.MainLauncher")
        val alt = ComponentName(pkg, "$pkg.AltLauncher")
        val enable = if (alternate) alt else main
        val disable = if (alternate) main else alt
        // Enable the new entry first so there is never a moment with no launcher icon.
        pm.setComponentEnabledSetting(enable, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(disable, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        true
    }.getOrDefault(false)
}
