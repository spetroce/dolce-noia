package com.dolcenoia.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTest {

    private fun reason(pkg: String, browser: Boolean = false, game: Boolean = false) =
        Tools.blockReason(pkg, isBrowser = browser, isGame = game)

    @Test fun workAppsAreAllowed() {
        listOf(
            "com.azure.authenticator", "com.microsoft.office.outlook", "com.microsoft.teams",
            "com.google.android.gm", "com.Slack", "us.zoom.videomeetings", "com.chase.sig.android",
        ).forEach { assertNull(it, reason(it)) }
    }

    @Test fun everySuggestionIsAllowed() {
        Tools.SUGGESTED.forEach { assertNull(it.packageName, reason(it.packageName)) }
    }

    @Test fun browsersAreBlockedWhateverTheirName() {
        assertEquals(Tools.Blocked.BROWSER, reason("com.android.chrome", browser = true))
        assertEquals(Tools.Blocked.BROWSER, reason("com.microsoft.emmx", browser = true))
        // A browser check wins even over an allowed-looking package.
        assertEquals(Tools.Blocked.BROWSER, reason("com.microsoft.office.outlook", browser = true))
    }

    @Test fun feedsStoresAndGamesAreBlocked() {
        assertEquals(Tools.Blocked.FEED, reason("com.instagram.android"))
        assertEquals(Tools.Blocked.FEED, reason("com.instagram.barcelona")) // Threads
        assertEquals(Tools.Blocked.FEED, reason("com.google.android.youtube"))
        assertEquals(Tools.Blocked.FEED, reason("com.zhiliaoapp.musically"))
        assertEquals(Tools.Blocked.FEED, reason("com.google.android.googlequicksearchbox"))
        assertEquals(Tools.Blocked.STORE, reason(AppCatalog.PLAY_STORE))
        assertEquals(Tools.Blocked.GAME, reason("com.example.puzzle", game = true))
    }

    @Test fun prefixesDontOverreach() {
        // "com.google.android.youtube" is a feed, but YouTube Music is the music choice, not a feed.
        assertEquals(Tools.Blocked.MUSIC, reason("com.google.android.apps.youtube.music"))
        assertNull(reason("com.facebook.orca")) // Messenger: chat, not the Facebook feed
    }

    @Test fun otherAiAndMusicAppsKeepPickOne() {
        assertEquals(Tools.Blocked.AI, reason("com.openai.chatgpt"))
        assertEquals(Tools.Blocked.AI, reason("com.anthropic.claude"))
        assertEquals(Tools.Blocked.MUSIC, reason("com.spotify.music"))
        assertEquals(Tools.Blocked.MUSIC, reason("com.apple.android.music"))
    }

    @Test fun homeDevicesAndBanksAreSuggested() {
        val pkgs = Tools.SUGGESTED.map { it.packageName }
        listOf(
            "com.google.android.apps.chromecast.app", "com.google.android.apps.wearables.maestro.companion",
            "com.teslamotors.tesla", "com.chase.sig.android", "com.paypal.android.p2pmobile",
        ).forEach { assertTrue(it, it in pkgs) }
    }

    @Test fun banksShowOnlyWhenInstalled() {
        val installed = setOf("com.chase.sig.android", "com.azure.authenticator")
        val shown = Tools.suggestionsToShow(emptyList(), isInstalled = { it in installed }, isHidden = { false })
            .map { it.packageName }
        assertTrue("com.chase.sig.android" in shown)
        assertTrue("com.infonow.bofa" !in shown)            // a bank that isn't installed
        assertTrue("com.teslamotors.tesla" in shown)        // not a bank: offered with Install
        // Installed (ready to add) first.
        assertEquals(setOf("com.chase.sig.android", "com.azure.authenticator"), shown.take(2).toSet())
    }

    @Test fun suggestionsSkipAddedAndHidden() {
        val shown = Tools.suggestionsToShow(
            onPage = listOf("com.teslamotors.tesla"), isInstalled = { true },
            isHidden = { it == "com.google.android.gm" },
        ).map { it.packageName }
        assertTrue("com.teslamotors.tesla" !in shown)
        assertTrue("com.google.android.gm" !in shown)
    }

    @Test fun encodingKeepsOrderAndDropsJunk() {
        val list = listOf("b.app", "a.app", "b.app")
        assertEquals("b.app|a.app", Tools.encode(list))
        assertEquals(listOf("b.app", "a.app"), Tools.decode("b.app|a.app"))
        assertEquals(emptyList<String>(), Tools.decode(null))
        assertEquals(emptyList<String>(), Tools.decode(""))
        assertEquals(listOf("x"), Tools.decode("|x||x|"))
    }
}
