package com.dolcenoia.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class PinLockoutTest {
    @Test fun firstTriesAreFree() {
        for (n in 0 until Prefs.FREE_TRIES) assertEquals("after $n fails", 0L, Prefs.lockoutMillis(n))
    }

    @Test fun lockoutStartsAt30sAndDoubles() {
        assertEquals(30_000L, Prefs.lockoutMillis(Prefs.FREE_TRIES))
        assertEquals(60_000L, Prefs.lockoutMillis(Prefs.FREE_TRIES + 1))
        assertEquals(120_000L, Prefs.lockoutMillis(Prefs.FREE_TRIES + 2))
    }

    @Test fun lockoutIsCappedAt15Minutes() {
        assertEquals(15 * 60_000L, Prefs.lockoutMillis(Prefs.FREE_TRIES + 5))
        assertEquals(15 * 60_000L, Prefs.lockoutMillis(1_000))          // no shift overflow
        assertEquals(15 * 60_000L, Prefs.lockoutMillis(Int.MAX_VALUE))
    }
}
