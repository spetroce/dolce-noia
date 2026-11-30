package com.dolcenoia.launcher

/**
 * Rules for the Tools page: extra apps the PIN holder adds for work and everyday errands.
 *
 * The line is "tools, not feeds". Anything that opens onto the web, an endless feed, a store or a
 * game can't be added, because one such app would undo the whole lockdown. Pure Kotlin, so the
 * rules are unit-tested.
 */
object Tools {

    /** [onlyIfInstalled]: offer it only if it's already on the phone (banks: nobody needs a list of every bank). */
    data class Suggestion(val packageName: String, val label: String, val onlyIfInstalled: Boolean = false)

    /** Offered at the top of the editor: installed ones can be added, the rest installed first. */
    val SUGGESTED: List<Suggestion> get() = WORK_AND_ERRANDS + HOME_AND_DEVICES + MONEY

    private val WORK_AND_ERRANDS = listOf(
        Suggestion("com.azure.authenticator", "Microsoft Authenticator"),
        Suggestion("com.google.android.apps.authenticator2", "Google Authenticator"),
        Suggestion("com.duosecurity.duomobile", "Duo Mobile"),
        Suggestion("com.okta.android.auth", "Okta Verify"),
        Suggestion("com.microsoft.office.outlook", "Outlook"),
        Suggestion("com.microsoft.teams", "Microsoft Teams"),
        Suggestion("com.google.android.gm", "Gmail"),
        Suggestion("com.Slack", "Slack"),
        Suggestion("us.zoom.videomeetings", "Zoom"),
        Suggestion("com.google.android.apps.walletnfcrel", "Google Wallet"),
        Suggestion("com.google.android.apps.docs", "Google Drive"),
        Suggestion("com.google.android.apps.translate", "Google Translate"),
        Suggestion("com.ubercab", "Uber"),
        Suggestion("me.lyft.android", "Lyft"),
    )

    /** Apps that run things you own: these may need to stay unsuspended to keep working in the background. */
    private val HOME_AND_DEVICES = listOf(
        Suggestion("com.google.android.apps.chromecast.app", "Google Home"),
        Suggestion("com.google.android.apps.wearables.maestro.companion", "Pixel Buds"),
        Suggestion("com.teslamotors.tesla", "Tesla"),
    )

    /** Major US banks and payment apps. Any other bank can be added from "Other apps on this phone". */
    private val MONEY = listOf(
        "com.chase.sig.android" to "Chase",
        "com.infonow.bofa" to "Bank of America",
        "com.wf.wellsfargomobile" to "Wells Fargo",
        "com.konylabs.capitalone" to "Capital One",
        "com.citi.citimobile" to "Citi",
        "com.usbank.mobilebanking" to "U.S. Bank",
        "com.pnc.ecommerce.mobile" to "PNC",
        "com.americanexpress.android.acctsvcs.us" to "American Express",
        "com.discoverfinancial.mobile" to "Discover",
        "com.ally.MobileBanking" to "Ally",
        "com.navyfederal.android" to "Navy Federal",
        "com.usaa.mobile.android.usaa" to "USAA",
        "com.schwab.mobile" to "Schwab",
        "com.fidelity.android" to "Fidelity",
        "com.paypal.android.p2pmobile" to "PayPal",
        "com.venmo" to "Venmo",
        "com.squareup.cash" to "Cash App",
        "com.zellepay.zelle" to "Zelle",
    ).map { (pkg, label) -> Suggestion(pkg, label, onlyIfInstalled = true) }

    /**
     * The suggestions to show in the editor: not already on the page, not blocked, banks only if
     * installed, and installed ones (ready to add) first.
     */
    fun suggestionsToShow(
        onPage: Collection<String>,
        isInstalled: (String) -> Boolean,
        isHidden: (String) -> Boolean,
    ): List<Suggestion> =
        SUGGESTED
            .filter { it.packageName !in onPage && !isHidden(it.packageName) }
            .filter { !it.onlyIfInstalled || isInstalled(it.packageName) }
            .sortedBy { !isInstalled(it.packageName) }

    enum class Blocked(val reason: String) {
        BROWSER("Opens the web"),
        GAME("Game"),
        FEED("Endless feed"),
        STORE("App store"),
        AI("Pick one AI app in its own setting"),
        MUSIC("Pick one music app in its own setting"),
    }

    /** Social, video and news feeds. Matched by package name prefix where apps have variants. */
    private val FEEDS = listOf(
        "com.instagram.", "com.facebook.katana", "com.facebook.lite", "com.zhiliaoapp.musically",
        "com.ss.android.ugc.", "com.google.android.youtube", "com.google.android.apps.youtube.kids",
        "com.snapchat.", "com.twitter.", "com.reddit.", "com.pinterest", "com.tumblr",
        "com.linkedin.", "xyz.blueskyweb.", "tv.twitch.", "com.netflix.", "com.amazon.avod.",
        "com.disney.", "com.hulu.", "com.wbd.", "com.google.android.googlequicksearchbox",
        "com.google.android.apps.magazines", "flipboard.", "com.discord", "com.vanced.",
        "app.revanced.", "com.lemon.lvoverseas", "com.kwai.", "com.bereal.",
    )

    private val STORES = listOf(
        AppCatalog.PLAY_STORE, "com.sec.android.app.samsungapps", "com.amazon.venezia",
        "com.xiaomi.market", "com.huawei.appmarket", "org.fdroid.fdroid", "com.aurora.store",
        "com.heytap.market", "com.oppo.market",
    )

    /** AI and music apps beyond the built-in choices: allowing them would break "pick one". */
    private val OTHER_AI = listOf(
        "com.openai.chatgpt", "ai.perplexity.app.android", "com.microsoft.copilot",
        "com.deepseek.chat", "ai.character.app", "com.meta.ai",
    )
    private val OTHER_MUSIC = listOf(
        "com.apple.android.music", "com.pandora.android", "com.amazon.mp3", "com.soundcloud.android",
        "com.aspiro.tidal", "deezer.android.app", "com.audiomack",
    )

    private fun matches(pkg: String, list: List<String>) =
        list.any { if (it.endsWith(".")) pkg.startsWith(it) else pkg == it }

    /** Why [pkg] can't go on the Tools page, or null if it can. */
    fun blockReason(pkg: String, isBrowser: Boolean, isGame: Boolean): Blocked? = when {
        isBrowser -> Blocked.BROWSER
        matches(pkg, STORES) -> Blocked.STORE
        matches(pkg, FEEDS) -> Blocked.FEED
        isGame -> Blocked.GAME
        pkg in AppCatalog.AI_CHOICES.map { it.packageName } || pkg in OTHER_AI -> Blocked.AI
        pkg in AppCatalog.MUSIC_CHOICES.map { it.packageName } || pkg in OTHER_MUSIC -> Blocked.MUSIC
        else -> null
    }

    /** Saved as one string so the order the user chose is kept (a StringSet would lose it). */
    fun encode(packages: List<String>): String = packages.distinct().joinToString("|")

    fun decode(saved: String?): List<String> =
        saved?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
}
