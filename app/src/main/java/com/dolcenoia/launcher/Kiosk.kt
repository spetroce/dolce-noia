package com.dolcenoia.launcher

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.UserManager

/** All the device-owner lockdown logic lives here. */
class Kiosk(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = AdminReceiver.component(context)

    val isDeviceOwner: Boolean get() = dpm.isDeviceOwnerApp(context.packageName)

    val isLocked: Boolean
        get() = context.getSystemService(ActivityManager::class.java)
            .lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE

    /** Sets which apps may run. [extra] is used for a temporary PIN-approved app (Play Store, Settings). */
    fun applyAllowlist(prefs: Prefs, extra: List<String> = emptyList()) {
        if (!isDeviceOwner) return
        dpm.setLockTaskPackages(admin, AppCatalog.allowlist(context, prefs, extra).toTypedArray())
        dpm.setLockTaskFeatures(
            admin,
            DevicePolicyManager.LOCK_TASK_FEATURE_HOME or          // home button -> this launcher
                DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW or  // switch between allowed apps
                DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS or
                DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or // clock, battery, signal
                DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or // power menu
                DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD       // normal lock screen
        )
    }

    /** One-time hardening when the user taps "Lock it down". */
    fun enable(activity: Activity, prefs: Prefs) {
        if (!isDeviceOwner) return
        // Force this app to stay the home screen.
        val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        }
        dpm.addPersistentPreferredActivity(admin, homeFilter, ComponentName(context, MainActivity::class.java))
        dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT) // safe mode would bypass the launcher
        dpm.addUserRestriction(admin, UserManager.DISALLOW_ADD_USER)
        prefs.kioskEnabled = true
        applyAllowlist(prefs)
        activity.startLockTask()
    }

    /** Leaves lockdown but keeps the app installed as device owner. Undoes everything [enable] did. */
    fun disable(activity: Activity, prefs: Prefs) {
        prefs.kioskEnabled = false
        if (isLocked) activity.stopLockTask()
        if (!isDeviceOwner) return
        // MainActivity is lockTaskMode="if_whitelisted": while this app stays on the lock-task list,
        // the next reboot or home relaunch would put the phone straight back into lockdown.
        dpm.setLockTaskPackages(admin, emptyArray())
        dpm.clearPackagePersistentPreferredActivities(admin, context.packageName)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_ADD_USER)
    }

    /** Fully removes the app's control so it can be uninstalled. Cannot be undone without adb. */
    fun removeDeviceOwner(activity: Activity, prefs: Prefs) {
        disable(activity, prefs)
        if (!isDeviceOwner) return
        @Suppress("DEPRECATION")
        dpm.clearDeviceOwnerApp(context.packageName)
    }
}
