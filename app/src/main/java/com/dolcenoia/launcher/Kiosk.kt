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

    /**
     * Restrictions held while locked down. Settings stays reachable from the gear, so without these
     * anyone could erase the phone (removing the lockdown) or turn on USB debugging and end
     * lock-task mode from a computer. [disable] lifts them all.
     */
    private val restrictions = listOfNotNull(
        UserManager.DISALLOW_SAFE_BOOT,                // safe mode would bypass the launcher
        UserManager.DISALLOW_ADD_USER,
        UserManager.DISALLOW_FACTORY_RESET,
        UserManager.DISALLOW_DEBUGGING_FEATURES.takeUnless { BuildConfig.KEEP_ADB_WHILE_LOCKED },
    )

    /** Sets which apps may run. [extra] is used for a temporary PIN-approved app (the Play Store). */
    fun applyAllowlist(prefs: Prefs, extra: List<String> = emptyList()) {
        if (!isDeviceOwner) return
        val allowed = AppCatalog.allowlist(context, prefs, extra)
        dpm.setLockTaskPackages(admin, allowed.toTypedArray())
        dpm.setLockTaskFeatures(
            admin,
            DevicePolicyManager.LOCK_TASK_FEATURE_HOME or          // home button -> this launcher
                DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW or  // switch between allowed apps
                DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS or
                DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or // clock, battery, signal
                DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or // power menu
                DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD       // normal lock screen
        )
        if (prefs.kioskEnabled) suspendOthers(prefs, allowed)
    }

    /**
     * Lock-task mode only checks which app a task belongs to, so an allowed app can still show a
     * screen from another app inside its own task: Claude, Maps or a Keep note opening a link in a
     * Chrome Custom Tab, for example. Suspending every other app (and every browser) closes that gap.
     * Suspended apps stay installed, keep their data and come back when the lockdown is lifted.
     */
    private fun suspendOthers(prefs: Prefs, allowed: List<String>) {
        val target = AppCatalog.packagesToSuspend(context, allowed)
        val release = prefs.suspendedPackages - target
        val failed = try {
            if (release.isNotEmpty()) dpm.setPackagesSuspended(admin, release.toTypedArray(), false)
            // Some system pieces can't be suspended (the default dialer, the installer, ...); the system says which.
            if (target.isNotEmpty()) dpm.setPackagesSuspended(admin, target.toTypedArray(), true).toSet() else emptySet()
        } catch (_: Exception) { target }
        prefs.suspendedPackages = target - failed
    }

    private fun releaseSuspended(prefs: Prefs) {
        val suspended = prefs.suspendedPackages
        if (suspended.isNotEmpty()) {
            try { dpm.setPackagesSuspended(admin, suspended.toTypedArray(), false) } catch (_: Exception) {}
        }
        prefs.suspendedPackages = emptySet()
    }

    /** Re-reads the phone's default Phone, Messages, Camera, Clock and Calculator apps (admin only). */
    fun redetectCoreApps(prefs: Prefs) {
        prefs.coreApps = AppCatalog.detectCoreApps(context)
        applyAllowlist(prefs)
    }

    /** One-time hardening when the user taps "Lock it down". */
    fun enable(activity: Activity, prefs: Prefs) {
        if (!isDeviceOwner) return
        // Force this app to stay the home screen.
        val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        }
        dpm.addPersistentPreferredActivity(admin, homeFilter, ComponentName(context, MainActivity::class.java))
        restrictions.forEach { dpm.addUserRestriction(admin, it) }
        // Fix the core apps now: the defaults can be changed in Settings, and following them
        // would let any app in by being made the default Phone or Messages app.
        prefs.coreApps = AppCatalog.detectCoreApps(context)
        prefs.kioskEnabled = true
        applyAllowlist(prefs)
        activity.startLockTask()
    }

    /** Leaves lockdown but keeps the app installed as device owner. Undoes everything [enable] did. */
    fun disable(activity: Activity, prefs: Prefs) {
        prefs.kioskEnabled = false
        prefs.coreApps = null
        if (isLocked) activity.stopLockTask()
        if (!isDeviceOwner) return
        // MainActivity is lockTaskMode="if_whitelisted": while this app stays on the lock-task list,
        // the next reboot or home relaunch would put the phone straight back into lockdown.
        dpm.setLockTaskPackages(admin, emptyArray())
        releaseSuspended(prefs)
        dpm.clearPackagePersistentPreferredActivities(admin, context.packageName)
        // Clear the debugging one too even when this build keeps adb, in case an earlier build set it.
        (restrictions + UserManager.DISALLOW_DEBUGGING_FEATURES).forEach { dpm.clearUserRestriction(admin, it) }
    }

    /** Fully removes the app's control so it can be uninstalled. Cannot be undone without adb. */
    fun removeDeviceOwner(activity: Activity, prefs: Prefs) {
        disable(activity, prefs)
        if (!isDeviceOwner) return
        @Suppress("DEPRECATION")
        dpm.clearDeviceOwnerApp(context.packageName)
    }
}
