package com.dolcenoia.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/** An app the user can pick from a "choose one" group. */
/** [short] is the name shown under the home-screen icon. */
data class Choice(val id: String, val label: String, val packageName: String, val short: String = label)

/** The phone's own apps behind the core tiles. Saved at lock time so later changes in Settings can't swap them. */
data class CoreApps(
    val dialer: String?, val sms: String?, val camera: String?,
    val clock: String?, val calculator: String?, val settings: String,
) {
    val packages: List<String> get() = listOfNotNull(dialer, sms, camera, clock, calculator, settings)
}

object AppCatalog {

    val AI_CHOICES = listOf(
        Choice("claude", "Claude", "com.anthropic.claude"),
        Choice("gemini", "Gemini", "com.google.android.apps.bard"),
        Choice("grok", "Grok", "ai.x.grok"),
    )

    val MUSIC_CHOICES = listOf(
        Choice("spotify", "Spotify", "com.spotify.music"),
        Choice("ytmusic", "YouTube Music", "com.google.android.apps.youtube.music", short = "YT Music"),
    )

    const val MAPS = "com.google.android.apps.maps"
    const val PHOTOS = "com.google.android.apps.photos"
    const val CONTACTS = "com.google.android.contacts"
    const val CALENDAR = "com.google.android.calendar"
    const val KEEP = "com.google.android.keep"
    /** Google Meet on phones (the app that was Google Duo): video calls with numbers and meeting links. */
    const val MEET = "com.google.android.apps.tachyon"
    const val PLAY_STORE = "com.android.vending"
    private const val DEFAULT_SETTINGS = "com.android.settings"

    /**
     * System pieces that must stay allowed or calls, sign-ins and permission prompts break.
     * Packages that aren't on this phone are harmless on the lock-task list.
     */
    val SYSTEM_SUPPORT = listOf(
        "com.android.server.telecom",          // call handling
        "com.android.incallui",                // in-call screen (AOSP)
        "com.samsung.android.incallui",        // in-call screen (Samsung)
        "com.android.phone",
        "com.android.stk",                     // SIM toolkit: carrier SIM menus and alerts
        "com.google.android.gms",              // Google sign-in / location dialogs for Maps & Photos
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.google.android.contacts",
        "com.samsung.android.app.contacts",
        "com.android.contacts",
        // "Sign in to Wi-Fi" screen for hotel, airport and cafe networks. It only opens when the
        // network asks for a login, has no address bar, and closes once the network is online.
        "com.google.android.captiveportallogin",
        "com.android.captiveportallogin",
    )

    fun isInstalled(context: Context, pkg: String?): Boolean {
        if (pkg.isNullOrEmpty()) return false
        return try {
            context.packageManager.getApplicationInfo(pkg, 0); true
        } catch (_: PackageManager.NameNotFoundException) { false }
    }

    /**
     * The app that handles [intent]: the user's default if one is set, otherwise the one that came
     * with the phone. resolveActivity() returns the system chooser (package "android", or the
     * IntentResolver app on newer versions) when several apps match and none is the default, so its
     * answer is only trusted when it is one of the real handlers.
     */
    private fun handlerPackage(context: Context, intent: Intent, flags: Int = PackageManager.MATCH_DEFAULT_ONLY): String? {
        val pm = context.packageManager
        val handlers = pm.queryIntentActivities(intent, flags).map { it.activityInfo }
        val default = pm.resolveActivity(intent, flags)?.activityInfo?.packageName
        if (handlers.any { it.packageName == default }) return default
        return (handlers.firstOrNull { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            ?: handlers.firstOrNull())?.packageName
    }

    /** This phone's default dialer (Google Phone, Samsung Phone, etc.). */
    fun dialerPackage(context: Context): String? =
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    /** This phone's default texting app. */
    fun smsPackage(context: Context): String? = Telephony.Sms.getDefaultSmsPackage(context)

    /** This phone's camera app. */
    fun cameraPackage(context: Context): String? =
        handlerPackage(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))

    /** Known clock apps, used if the system doesn't report one: Google, AOSP, Samsung, OnePlus. */
    private val KNOWN_CLOCKS = listOf(
        "com.google.android.deskclock", "com.android.deskclock",
        "com.sec.android.app.clockpackage", "com.oneplus.deskclock",
    )

    /** Known calculator apps: Google, AOSP, Samsung, Xiaomi, OnePlus. */
    private val KNOWN_CALCULATORS = listOf(
        "com.google.android.calculator", "com.android.calculator2",
        "com.sec.android.app.popupcalculator", "com.miui.calculator", "com.oneplus.calculator",
    )

    /** This phone's clock app (alarms, timers, stopwatch). */
    fun clockPackage(context: Context): String? =
        handlerPackage(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
            ?: KNOWN_CLOCKS.firstOrNull { isInstalled(context, it) }

    /** This phone's calculator app. */
    fun calculatorPackage(context: Context): String? =
        // Calculators list APP_CALCULATOR on their launcher entry, which has no DEFAULT category.
        handlerPackage(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR), flags = 0)
            ?: KNOWN_CALCULATORS.firstOrNull { isInstalled(context, it) }

    /** This phone's Settings app (some brands don't use com.android.settings). */
    fun settingsPackage(context: Context): String =
        handlerPackage(context, Intent(Settings.ACTION_SETTINGS)) ?: DEFAULT_SETTINGS

    fun launchIntent(context: Context, pkg: String?): Intent? =
        pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens [pkg]'s camera directly so a chooser (which lock-task mode blocks) never appears. */
    fun cameraIntent(pkg: String): Intent =
        Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun settingsIntent(): Intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun playStorePage(pkg: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
            .setPackage(PLAY_STORE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun detectCoreApps(context: Context) = CoreApps(
        dialer = dialerPackage(context),
        sms = smsPackage(context),
        camera = cameraPackage(context),
        clock = clockPackage(context),
        calculator = calculatorPackage(context),
        settings = settingsPackage(context),
    )

    /** Every app with a web-browser activity or a Custom Tabs service: a way onto the open web. */
    fun browserPackages(context: Context): Set<String> {
        val pm = context.packageManager
        val pages = listOf("http", "https").flatMap { scheme ->
            pm.queryIntentActivities(
                Intent(Intent.ACTION_VIEW, Uri.parse("$scheme://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
                PackageManager.MATCH_ALL,
            ).map { it.activityInfo.packageName }
        }
        val tabs = pm.queryIntentServices(Intent(CUSTOM_TABS_SERVICE), 0).map { it.serviceInfo.packageName }
        return (pages + tabs).toSet()
    }

    private const val CUSTOM_TABS_SERVICE = "android.support.customtabs.action.CustomTabsService"

    /**
     * Apps to suspend during lockdown: everything with a home-screen icon, plus every browser,
     * except what's allowed. The keyboard, accessibility services and file pickers are spared:
     * allowed apps open those inside their own screens, and none of them leads to the web.
     */
    fun packagesToSuspend(context: Context, allowed: Collection<String>): Set<String> {
        val pm = context.packageManager
        val launchable = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL,
        ).map { it.activityInfo.packageName }
        val browsers = browserPackages(context)
        val keyboards = context.getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList?.map { it.packageName }.orEmpty()
        val accessibility = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.mapNotNull { ComponentName.unflattenFromString(it)?.packageName }.orEmpty()
        val pickers = listOf(Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT).flatMap { action ->
            pm.queryIntentActivities(
                Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PackageManager.MATCH_ALL,
            ).map { it.activityInfo.packageName }
        }
        val spared = allowed.toSet() + context.packageName + keyboards + accessibility + (pickers.toSet() - browsers)
        return (launchable + browsers).toSet() - spared
    }

    private fun isGame(context: Context, pkg: String): Boolean = try {
        val info = context.packageManager.getApplicationInfo(pkg, 0)
        @Suppress("DEPRECATION")
        info.category == ApplicationInfo.CATEGORY_GAME || info.flags and ApplicationInfo.FLAG_IS_GAME != 0
    } catch (_: PackageManager.NameNotFoundException) { false }

    /** Why [pkg] can't be on the Tools page, or null if it can. */
    fun toolBlockReason(context: Context, pkg: String, browsers: Set<String> = browserPackages(context)): Tools.Blocked? =
        Tools.blockReason(pkg, isBrowser = pkg in browsers, isGame = isGame(context, pkg))

    /** An app on this phone that could go on the Tools page. */
    data class ToolCandidate(val packageName: String, val label: String, val blocked: Tools.Blocked?)

    /**
     * Every app with a home-screen icon except the ones already allowed anyway,
     * with the reason it can't be added, if any. Sorted by name.
     */
    fun toolCandidates(context: Context, prefs: Prefs): List<ToolCandidate> {
        val pm = context.packageManager
        // Already allowed: the main page, this app, and system helpers like SIM Toolkit.
        val onHome = mainPagePackages(context, prefs).toSet() + context.packageName + SYSTEM_SUPPORT
        val browsers = browserPackages(context)
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName !in onHome }
            .map { ToolCandidate(it.packageName, it.loadLabel(pm).toString(), toolBlockReason(context, it.packageName, browsers)) }
            .sortedBy { it.label.lowercase() }
    }

    fun appLabel(context: Context, pkg: String): String? = try {
        context.packageManager.getApplicationInfo(pkg, 0).loadLabel(context.packageManager).toString()
    } catch (_: PackageManager.NameNotFoundException) { null }

    /** The apps behind the main page's tiles, the clock and the gear. */
    private fun mainPagePackages(context: Context, prefs: Prefs): List<String> {
        // Phone, Messages, Camera, Clock (also lets alarms ring full-screen), Calculator, Settings (the gear).
        val coreApps = (prefs.coreApps ?: detectCoreApps(context)).packages
        return listOfNotNull(
            MAPS,
            PHOTOS,
            CONTACTS,
            CALENDAR,                    // also lets event reminders open
            KEEP,
            MEET,
            AI_CHOICES.find { it.id == prefs.aiChoice }?.packageName,
            MUSIC_CHOICES.find { it.id == prefs.musicChoice }?.packageName,
        ) + coreApps
    }

    /**
     * Every package allowed to run while the phone is locked down.
     *
     * Not filtered by [isInstalled]: on Android 11+ package visibility hides most of the
     * [SYSTEM_SUPPORT] packages from this app, so a filter would silently drop the in-call screen,
     * telecom and Google sign-in. Listing an app that isn't installed does nothing, and an app
     * installed later (e.g. Maps from the Play Store) is already allowed.
     */
    fun allowlist(context: Context, prefs: Prefs, extra: List<String> = emptyList()): List<String> {
        // Tools are checked again here, so an app that later turns into a browser (or was saved by
        // an older version) can't slip through.
        val browsers = browserPackages(context)
        val tools = prefs.tools.filter { toolBlockReason(context, it, browsers) == null }
        return (listOf(context.packageName) + mainPagePackages(context, prefs) + tools + SYSTEM_SUPPORT + extra).distinct()
    }
}
