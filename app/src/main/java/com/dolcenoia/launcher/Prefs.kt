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
            sp.edit()
                .putInt(FAILS, fails)
                .putLong(LOCK_UNTIL, SystemClock.elapsedRealtime() + lockoutMillis(fails))
                .putInt(LOCK_BOOT, bootCount())
                .apply()
        }
        return ok
    }

    /**
     * How long until the next PIN try is allowed (0 = now). Uses the uptime clock so changing the
     * time in Settings doesn't skip the wait, and a reboot restarts the wait rather than clearing it.
     */
    fun pinWaitMillis(): Long {
        val wait = lockoutMillis(sp.getInt(FAILS, 0))
        if (wait == 0L) return 0
        val now = SystemClock.elapsedRealtime()
        var until = sp.getLong(LOCK_UNTIL, 0)
        val boot = bootCount()
        if (sp.getInt(LOCK_BOOT, -1) != boot) {
            until = now + wait
            sp.edit().putLong(LOCK_UNTIL, until).putInt(LOCK_BOOT, boot).apply()
        }
        return (until - now).coerceIn(0, wait)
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
        const val FREE_TRIES = 5
        private const val FIRST_LOCKOUT_MS = 30_000L
        private const val MAX_LOCKOUT_MS = 15 * 60_000L

        /** Lockout after [failures] wrong PINs in a row: none for the first few, then 30 s doubling up to 15 min. */
        fun lockoutMillis(failures: Int): Long =
            if (failures < FREE_TRIES) 0
            else minOf(FIRST_LOCKOUT_MS shl (failures - FREE_TRIES).coerceAtMost(10), MAX_LOCKOUT_MS)
    }
}
