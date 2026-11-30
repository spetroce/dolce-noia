package com.dolcenoia.launcher

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.security.MessageDigest
import java.security.SecureRandom

/** Small wrapper around SharedPreferences for the user's choices and PIN. */
class Prefs(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val sp = context.getSharedPreferences("dolcenoia", Context.MODE_PRIVATE)

    /** Exactly one AI app: "claude", "gemini" or "grok". */
    var aiChoice: String?
        get() = sp.getString("ai", null)
        set(v) = sp.edit().putString("ai", v).apply()

    /** Exactly one music app: "spotify" or "ytmusic". */
    var musicChoice: String?
        get() = sp.getString("music", null)
        set(v) = sp.edit().putString("music", v).apply()

    var kioskEnabled: Boolean
        get() = sp.getBoolean("kiosk", false)
        set(v) = sp.edit().putBoolean("kiosk", v).apply()

    /** The core apps saved at lock time (see [Kiosk.enable]); null when not locked down. */
    var coreApps: CoreApps?
        get() = sp.getString("coreApps", null)?.split('|')?.takeIf { it.size == 6 }?.let { p ->
            fun at(i: Int) = p[i].ifEmpty { null }
            CoreApps(at(0), at(1), at(2), at(3), at(4), p[5])
        }
        set(v) = sp.edit().putString("coreApps", v?.run {
            listOf(dialer, sms, camera, clock, calculator, settings).joinToString("|") { it.orEmpty() }
        }).apply()

    /** The Tools page, in the order shown. Only changed from screens behind the PIN. */
    var tools: List<String>
        get() = Tools.decode(sp.getString("tools", null))
        set(v) = sp.edit().putString("tools", Tools.encode(v)).apply()

    /** Apps this app suspended for the lockdown, so they can all be restored. */
    var suspendedPackages: Set<String>
        get() = sp.getStringSet("suspended", null)?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("suspended", v).apply()

    val hasPin: Boolean get() = sp.contains("pinHash")

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit()
            .putString("pinSalt", salt.toHex())
            .putString("pinHash", hash(pin, salt))
            .putInt(FAILS, 0)
            .apply()
    }

    /** Checks [pin]. Always false while locked out (see [pinWaitMillis]); wrong tries extend the lockout. */
    fun checkPin(pin: String): Boolean {
        if (pinWaitMillis() > 0) return false
        val salt = sp.getString("pinSalt", null)?.fromHex() ?: return false
        val ok = hash(pin, salt) == sp.getString("pinHash", null)
        if (ok) {
            sp.edit().putInt(FAILS, 0).apply()
        } else {
            val fails = sp.getInt(FAILS, 0) + 1
            val wait = lockoutMillis(fails)
            sp.edit()
                .putInt(FAILS, fails)
                .putLong(LOCK_UNTIL, SystemClock.elapsedRealtime() + wait)
                .putLong(LOCK_LEFT, wait)
                .putInt(LOCK_BOOT, bootCount())
                .apply()
        }
        return ok
    }

    /**
     * How long until the next PIN try is allowed (0 = now). Uses the uptime clock so changing the
     * time in Settings doesn't skip the wait. Uptime restarts at boot, so each check also saves the
     * time left, and after a reboot the wait carries on from there instead of being skipped.
     */
    fun pinWaitMillis(): Long {
        val wait = lockoutMillis(sp.getInt(FAILS, 0))
        if (wait == 0L) return 0
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount()
        val left = if (sp.getInt(LOCK_BOOT, -1) == boot) sp.getLong(LOCK_UNTIL, 0) - now
                   else sp.getLong(LOCK_LEFT, wait)   // rebooted: resume from the last time left seen
        val clamped = left.coerceIn(0, wait)
        if (clamped != sp.getLong(LOCK_LEFT, -1) || sp.getInt(LOCK_BOOT, -1) != boot) {
            sp.edit().putLong(LOCK_UNTIL, now + clamped).putLong(LOCK_LEFT, clamped).putInt(LOCK_BOOT, boot).apply()
        }
        return clamped
    }

    private fun bootCount(): Int = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0)

    private fun hash(pin: String, salt: ByteArray): String =
        MessageDigest.getInstance("SHA-256").run {
            update(salt); update(pin.toByteArray()); digest().toHex()
        }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    companion object {
        private const val FAILS = "pinFails"
        private const val LOCK_UNTIL = "pinLockUntil"
        private const val LOCK_BOOT = "pinLockBoot"
        private const val LOCK_LEFT = "pinLockLeft"
        const val FREE_TRIES = 5
        private const val FIRST_LOCKOUT_MS = 30_000L
        private const val MAX_LOCKOUT_MS = 15 * 60_000L

        /** Lockout after [failures] wrong PINs in a row: none for the first few, then 30 s doubling up to 15 min. */
        fun lockoutMillis(failures: Int): Long =
            if (failures < FREE_TRIES) 0
            else minOf(FIRST_LOCKOUT_MS shl (failures - FREE_TRIES).coerceAtMost(10), MAX_LOCKOUT_MS)
    }
}
