package com.dolcenoia.launcher

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private enum class Screen { Setup, Home, Admin, ToolsEditor }

private const val TOOLS_PAGE = 0
private const val MAIN_PAGE = 1

private data class Tile(val label: String, val icon: ImageVector, val intent: Intent?)

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var kiosk: Kiosk
    private lateinit var torch: Torch
    private var screen by mutableStateOf(Screen.Setup)
    /** Bumped on every resume so installed/not-installed states refresh. */
    private var refresh by mutableIntStateOf(0)
    /** Bumped when the Home button is pressed while this screen is already showing. */
    private var homePressed by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        kiosk = Kiosk(this)
        torch = Torch(this)
        // Draw behind the (black) system bars and get keyboard insets on every Android version;
        // the screens pad themselves with systemBarsPadding()/imePadding(). Android 15 forces this anyway.
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Color.Black, surface = Color.Black)) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) {
                    // key(refresh) rebuilds the screen on every resume so app install states stay current.
                    key(refresh, screen) {
                        when (screen) {
                            Screen.Setup -> SetupScreen()
                            Screen.Home -> HomeScreen()
                            Screen.Admin -> AdminScreen()
                            Screen.ToolsEditor -> ToolsEditorScreen()
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh++
        if (prefs.kioskEnabled && kiosk.isDeviceOwner) {
            kiosk.applyAllowlist(prefs)          // drops any temporary Play Store / Settings access
            if (!kiosk.isLocked) startLockTask()
            screen = Screen.Home
        } else {
            // Not supposed to be locked (e.g. lockdown was exited on an older version that left
            // this app on the lock-task list, so a reboot re-entered it). Let the user out.
            if (kiosk.isLocked) kiosk.disable(this, prefs)
            screen = Screen.Setup
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already home: go back to the main page from the Tools page.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homePressed++
    }

    /** Opens an app. [tempAllow] briefly adds a package to the allowlist (admin only). */
    private fun open(intent: Intent?, tempAllow: String? = null) {
        if (intent == null) { toast("That app isn't installed"); return }
        if (tempAllow != null && prefs.kioskEnabled) kiosk.applyAllowlist(prefs, listOf(tempAllow))
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("Couldn't open that app")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun installed(pkg: String?) = AppCatalog.isInstalled(this, pkg)

    // ---------------------------------------------------------------- HOME

    /** Who the PIN dialog is for. */
    private enum class PinFor { Admin, Tools }

    @Composable
    private fun HomeScreen() {
        var pinFor by remember { mutableStateOf<PinFor?>(null) }
        val pager = rememberPagerState(initialPage = MAIN_PAGE) { 2 }
        val scope = rememberCoroutineScope()
        BackHandler { if (pager.currentPage != MAIN_PAGE) scope.launch { pager.animateScrollToPage(MAIN_PAGE) } }
        LaunchedEffect(homePressed) { if (pager.currentPage != MAIN_PAGE) pager.animateScrollToPage(MAIN_PAGE) }

        Box(Modifier.fillMaxSize()) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                if (page == TOOLS_PAGE) ToolsPage(onEdit = { pinFor = PinFor.Tools })
                else MainPage(onAdmin = { pinFor = PinFor.Admin })
            }
            PageDots(pager.currentPage, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp))
        }

        pinFor?.let { target ->
            PinDialog(onDismiss = { pinFor = null }, onSuccess = {
                pinFor = null
                screen = if (target == PinFor.Tools) Screen.ToolsEditor else Screen.Admin
            })
        }
    }

    @Composable
    private fun PageDots(current: Int, modifier: Modifier) {
        Row(
            modifier.semantics { contentDescription = if (current == TOOLS_PAGE) "Tools page" else "Main page. Swipe right for Tools" },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(2) { i ->
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (i == current) Color.White else Color(0xFF48484A)))
            }
        }
    }

    @Composable
    private fun MainPage(onAdmin: () -> Unit) {
        val ai = AppCatalog.AI_CHOICES.find { it.id == prefs.aiChoice }
        val music = AppCatalog.MUSIC_CHOICES.find { it.id == prefs.musicChoice }
        val ctx = this@MainActivity
        // The locked-down core apps. Remembered so opening the PIN dialog doesn't redo these system
        // lookups; key(refresh) in onCreate still rebuilds the screen on every resume.
        val core = remember { prefs.coreApps ?: AppCatalog.detectCoreApps(ctx) }
        // 3x4 grid, in reading order: talk / see / go & plan / the rest. The Clock app is the big
        // clock at the top, so it doesn't need a tile.
        val tiles = remember { listOf(
            Tile("Phone", Icons.Rounded.Phone, AppCatalog.launchIntent(ctx, core.dialer)),
            Tile("Messages", Icons.Rounded.Sms, AppCatalog.launchIntent(ctx, core.sms)),
            Tile("Meet", Icons.Rounded.VideoCall, AppCatalog.launchIntent(ctx, AppCatalog.MEET)),
            Tile("Contacts", Icons.Rounded.Contacts, AppCatalog.launchIntent(ctx, AppCatalog.CONTACTS)),
            Tile("Camera", Icons.Rounded.CameraAlt, core.camera?.let { AppCatalog.cameraIntent(it) }),
            Tile("Photos", Icons.Rounded.Photo, AppCatalog.launchIntent(ctx, AppCatalog.PHOTOS)),
            Tile("Maps", Icons.Rounded.Map, AppCatalog.launchIntent(ctx, AppCatalog.MAPS)),
            Tile("Calendar", Icons.Rounded.CalendarMonth, AppCatalog.launchIntent(ctx, AppCatalog.CALENDAR)),
            Tile("Keep", Icons.Rounded.StickyNote2, AppCatalog.launchIntent(ctx, AppCatalog.KEEP)),
            Tile(music?.short ?: "Music", Icons.Rounded.MusicNote, AppCatalog.launchIntent(ctx, music?.packageName)),
            Tile(ai?.short ?: "AI", Icons.Rounded.AutoAwesome, AppCatalog.launchIntent(ctx, ai?.packageName)),
            Tile("Calculator", Icons.Rounded.Calculate, AppCatalog.launchIntent(ctx, core.calculator)),
        ) }

        Column(Modifier.fillMaxSize().systemBarsPadding().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                // Tap the clock to open the Clock app (alarms, timers); long-press for admin.
                Clock(Modifier.weight(1f).pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { open(AppCatalog.launchIntent(ctx, core.clock)) },
                        onLongPress = { onAdmin() },
                    )
                })
                if (torch.available) FlashlightButton()
                // Settings lives here as a gear so the grid stays clean.
                IconButton(onClick = { open(AppCatalog.settingsIntent()) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = Color.Gray, modifier = Modifier.size(28.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            // Square tiles as big as fit in the space left, so the grid never needs scrolling.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val gap = 12.dp
                val rows = tiles.chunked(3)
                val size = minOf((maxWidth - gap * 2) / 3, (maxHeight - gap * (rows.size - 1)) / rows.size)
                Column(Modifier.align(Alignment.TopCenter), verticalArrangement = Arrangement.spacedBy(gap)) {
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            row.forEach { tile -> AppTile(tile, Modifier.size(size)) }
                        }
                    }
                }
            }
        }
    }

    /** The page to the left of the main page: apps the PIN holder added for work and errands. */
    @Composable
    private fun ToolsPage(onEdit: () -> Unit) {
        val ctx = this@MainActivity
        val tools = remember { prefs.tools.map { pkg -> ToolTile(pkg, AppCatalog.appLabel(ctx, pkg), AppCatalog.launchIntent(ctx, pkg)) } }
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Tools", fontSize = 40.sp, fontWeight = FontWeight.Light, color = Color.White, modifier = Modifier.weight(1f))
                TextButton(onClick = onEdit) { Text("Edit", color = Color.Gray, fontSize = 16.sp) }
            }
            Text("For work and getting things done", fontSize = 16.sp, color = Color.Gray)
            Spacer(Modifier.height(24.dp))
            if (tools.isEmpty()) {
                Text(
                    "Nothing here yet. Tap Edit and enter the PIN to add apps you need, like an authenticator, " +
                        "work email, Teams or your bank.",
                    color = Color.Gray, fontSize = 16.sp, lineHeight = 22.sp,
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(tools, key = { it.packageName }) { tool ->
                        AppTile(
                            Tile(tool.label ?: tool.packageName, Icons.Rounded.Apps, tool.intent),
                            Modifier.aspectRatio(1f),
                            image = appIcon(tool.packageName),
                        )
                    }
                }
            }
        }
    }

    private data class ToolTile(val packageName: String, val label: String?, val intent: Intent?)

    /** An app's own icon, in grey to match the calm home screen. */
    @Composable
    private fun appIcon(pkg: String): ImageBitmap? = remember(pkg) {
        runCatching { packageManager.getApplicationIcon(pkg).toBitmap(144, 144).asImageBitmap() }.getOrNull()
    }

    @Composable
    private fun Clock(modifier: Modifier) {
        var now by remember { mutableStateOf(LocalDateTime.now()) }
        // Tick on each minute boundary so the time is never up to a few seconds stale.
        LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(60_000 - System.currentTimeMillis() % 60_000) } }
        // Follow the phone's 12/24-hour setting. Re-read on every resume because key(refresh) rebuilds this.
        val timePattern = if (DateFormat.is24HourFormat(this@MainActivity)) "H:mm" else "h:mm"
        Column(modifier.fillMaxWidth()) {
            Text(now.format(DateTimeFormatter.ofPattern(timePattern)), fontSize = 64.sp, fontWeight = FontWeight.Light, color = Color.White)
            Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), fontSize = 18.sp, color = Color.Gray)
        }
    }

    /** Flashlight on/off. Lit amber while on; follows the real state, e.g. if the camera app takes the flash. */
    @Composable
    private fun FlashlightButton() {
        var on by remember { mutableStateOf(false) }
        DisposableEffect(Unit) {
            val listener = torch.Listener { on = it }
            onDispose { listener.stop() }
        }
        IconButton(
            onClick = { if (!torch.set(!on)) toast("The flashlight is in use by another app") },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                if (on) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                contentDescription = if (on) "Turn flashlight off" else "Turn flashlight on",
                tint = if (on) Color(0xFFFFB020) else Color.Gray,
                modifier = Modifier.size(28.dp),
            )
        }
    }

    @Composable
    private fun AppTile(tile: Tile, modifier: Modifier, image: ImageBitmap? = null) {
        val available = tile.intent != null
        Column(
            modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1C1C1E))
                .alpha(if (available) 1f else 0.35f)
                .clickable { open(tile.intent) }
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (image != null) {
                Image(
                    image, contentDescription = null, modifier = Modifier.size(40.dp),
                    colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
                )
            } else {
                Icon(tile.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                tile.label, fontSize = 13.sp, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!available) Text("Not installed", fontSize = 10.sp, color = Color.Gray)
        }
    }

    @Composable
    private fun PinDialog(onDismiss: () -> Unit, onSuccess: () -> Unit) {
        var pin by remember { mutableStateOf("") }
        var error by remember { mutableStateOf(false) }
        var wait by remember { mutableLongStateOf(prefs.pinWaitMillis()) }
        LaunchedEffect(Unit) { while (true) { wait = prefs.pinWaitMillis(); delay(1_000) } }
        val locked = wait > 0
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Enter PIN") },
            text = {
                Column {
                    PinField(pin, "PIN") { pin = it; error = false }
                    if (locked) Text("Too many wrong tries. Try again in ${(wait + 999) / 1000} s.", color = MaterialTheme.colorScheme.error)
                    else if (error) Text("Wrong PIN", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !locked && pin.isNotEmpty(), onClick = {
                    if (prefs.checkPin(pin)) onSuccess() else { error = true; pin = ""; wait = prefs.pinWaitMillis() }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }

    // ---------------------------------------------------------------- SETUP

    @Composable
    private fun SetupScreen() {
        var ai by remember { mutableStateOf(prefs.aiChoice) }
        var music by remember { mutableStateOf(prefs.musicChoice) }
        var hasPin by remember { mutableStateOf(prefs.hasPin) }
        val owner = kiosk.isDeviceOwner

        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Dolce Noia setup", fontSize = 28.sp, fontWeight = FontWeight.Bold)

            Section("1. Device owner") {
                if (owner) Text("✓ Ready")
                else {
                    Text("Not set yet. Use the Dolce Noia setup page on a computer (it walks you through it), or with the phone signed out of all accounts, run:")
                    SelectionContainer {
                        Text(
                            "adb shell dpm set-device-owner com.dolcenoia.launcher/.AdminReceiver",
                            fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                        )
                    }
                }
            }

            Section("2. Choose ONE AI app") {
                ChoiceGroup(AppCatalog.AI_CHOICES, ai, onPick = { ai = it; prefs.aiChoice = it },
                    onInstall = { open(AppCatalog.playStorePage(it)) })
            }

            Section("3. Choose ONE music app") {
                ChoiceGroup(AppCatalog.MUSIC_CHOICES, music, onPick = { music = it; prefs.musicChoice = it },
                    onInstall = { open(AppCatalog.playStorePage(it)) })
            }

            Section("4. Core apps") {
                CoreRow("Phone", AppCatalog.dialerPackage(this@MainActivity))
                CoreRow("Messages", AppCatalog.smsPackage(this@MainActivity))
                CoreRow("Camera", AppCatalog.cameraPackage(this@MainActivity))
                CoreRow("Clock", AppCatalog.clockPackage(this@MainActivity))
                CoreRow("Calculator", AppCatalog.calculatorPackage(this@MainActivity))
                CoreRow("Google Maps", AppCatalog.MAPS, installable = true)
                CoreRow("Google Photos", AppCatalog.PHOTOS, installable = true)
                CoreRow("Google Contacts", AppCatalog.CONTACTS, installable = true)
                CoreRow("Google Calendar", AppCatalog.CALENDAR, installable = true)
                CoreRow("Google Keep", AppCatalog.KEEP, installable = true)
                CoreRow("Google Meet", AppCatalog.MEET, installable = true)
            }

            Section("Tools page (optional)") {
                val count = prefs.tools.size
                Text(
                    if (count == 0) "A second page for work and errands: an authenticator, work email, Teams, your bank."
                    else "$count app${if (count == 1) "" else "s"} on the Tools page.",
                    color = Color.Gray, fontSize = 13.sp,
                )
                OutlinedButton(onClick = { screen = Screen.ToolsEditor }) { Text("Choose tools") }
            }

            Section("5. Wi-Fi & accounts") {
                OutlinedButton(onClick = { open(AppCatalog.settingsIntent()) }) {
                    Text("Open Settings (Wi-Fi, Google account)")
                }
            }

            Section("6. Admin PIN") {
                if (hasPin) Text("✓ PIN set")
                PinSetter { prefs.setPin(it); hasPin = true; toast("PIN saved") }
            }

            val ready = owner && ai != null && music != null && hasPin
            Button(
                onClick = { kiosk.enable(this@MainActivity, prefs); screen = Screen.Home },
                enabled = ready,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Lock it down", fontSize = 18.sp) }
            if (!ready) Text("Finish steps 1, 2, 3 and 6 to continue.", color = Color.Gray)
        }
    }

    // ---------------------------------------------------------------- ADMIN

    @Composable
    private fun AdminScreen() {
        var ai by remember { mutableStateOf(prefs.aiChoice) }
        var music by remember { mutableStateOf(prefs.musicChoice) }
        var confirmRemove by remember { mutableStateOf(false) }
        BackHandler { screen = Screen.Home }

        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Admin", fontSize = 28.sp, fontWeight = FontWeight.Bold)

            Section("AI app (one)") {
                ChoiceGroup(AppCatalog.AI_CHOICES, ai,
                    onPick = { ai = it; prefs.aiChoice = it; kiosk.applyAllowlist(prefs) },
                    onInstall = { open(AppCatalog.playStorePage(it), tempAllow = AppCatalog.PLAY_STORE) })
            }
            Section("Music app (one)") {
                ChoiceGroup(AppCatalog.MUSIC_CHOICES, music,
                    onPick = { music = it; prefs.musicChoice = it; kiosk.applyAllowlist(prefs) },
                    onInstall = { open(AppCatalog.playStorePage(it), tempAllow = AppCatalog.PLAY_STORE) })
            }
            Section("Tools page") {
                Text("Apps for work and errands, one swipe to the right of the main page.", color = Color.Gray, fontSize = 13.sp)
                OutlinedButton(onClick = { screen = Screen.ToolsEditor }) { Text("Edit Tools page") }
            }
            Section("Temporary access") {
                Text("Access ends as soon as you return to the home screen.", color = Color.Gray, fontSize = 13.sp)
                OutlinedButton(onClick = {
                    open(AppCatalog.launchIntent(this@MainActivity, AppCatalog.PLAY_STORE), tempAllow = AppCatalog.PLAY_STORE)
                }) { Text("Open Play Store (updates)") }
            }
            Section("Phone, Messages & Camera") {
                Text(
                    "These are fixed when you lock down. If you change the default Phone or Messages app in Settings, tap this to use the new one.",
                    color = Color.Gray, fontSize = 13.sp,
                )
                OutlinedButton(onClick = { kiosk.redetectCoreApps(prefs); toast("Core apps updated") }) {
                    Text("Use current default apps")
                }
            }
            Section("Change PIN") {
                PinSetter { prefs.setPin(it); toast("PIN changed") }
            }
            Section("Exit") {
                OutlinedButton(onClick = { kiosk.disable(this@MainActivity, prefs); screen = Screen.Setup }) {
                    Text("Exit lockdown")
                }
                OutlinedButton(onClick = { confirmRemove = true }) {
                    Text("Remove Dolce Noia completely", color = MaterialTheme.colorScheme.error)
                }
            }
            Button(onClick = { screen = Screen.Home }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }

        if (confirmRemove) AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove Dolce Noia?") },
            text = { Text("This turns off all restrictions so the app can be uninstalled. Setting it up again needs a computer.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    kiosk.removeDeviceOwner(this@MainActivity, prefs)
                    screen = Screen.Setup
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }

    // ---------------------------------------------------------------- TOOLS EDITOR

    @Composable
    private fun ToolsEditorScreen() {
        val ctx = this@MainActivity
        val back = if (prefs.kioskEnabled) Screen.Home else Screen.Setup
        BackHandler { screen = back }
        var tools by remember { mutableStateOf(prefs.tools) }
        val candidates = remember { AppCatalog.toolCandidates(ctx, prefs) }
        var showBlocked by remember { mutableStateOf(false) }
        fun save(list: List<String>) {
            tools = list
            prefs.tools = list
            kiosk.applyAllowlist(prefs)
        }
        val suggested = Tools.SUGGESTED.map { it.packageName }.toSet()
        val byPackage = candidates.associateBy { it.packageName }

        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Tools page", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                "Apps for work and errands. Browsers, games, app stores and social or video feeds can't be added: " +
                    "any one of them would undo the lockdown.",
                color = Color.Gray, fontSize = 14.sp,
            )

            Section("On the Tools page") {
                if (tools.isEmpty()) Text("Nothing yet.", color = Color.Gray)
                tools.forEachIndexed { i, pkg ->
                    EditorRow(AppCatalog.appLabel(ctx, pkg) ?: pkg, note = if (installed(pkg)) null else "Not installed yet") {
                        if (i > 0) IconButton(onClick = { save(tools.toMutableList().apply { add(i - 1, removeAt(i)) }) }) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up")
                        }
                        IconButton(onClick = { save(tools - pkg) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove")
                        }
                    }
                }
            }

            Section("Suggested") {
                // Hidden: blocked, or installed but not a candidate (it's already on the main page).
                val rows = Tools.suggestionsToShow(tools, isInstalled = { installed(it) }) { pkg ->
                    byPackage[pkg]?.blocked != null || (installed(pkg) && pkg !in byPackage)
                }
                if (rows.isEmpty()) Text("All added.", color = Color.Gray)
                rows.forEach { s ->
                    val isInstalled = installed(s.packageName)
                    EditorRow(s.label, note = if (isInstalled) null else "Not installed") {
                        if (isInstalled) TextButton(onClick = { save(tools + s.packageName) }) { Text("Add") }
                        else TextButton(onClick = {
                            // Chosen by the PIN holder, so it goes on the page now and appears once installed.
                            save(tools + s.packageName)
                            open(AppCatalog.playStorePage(s.packageName), tempAllow = AppCatalog.PLAY_STORE)
                        }) { Text("Install") }
                    }
                }
            }

            val others = candidates.filter { it.blocked == null && it.packageName !in tools && it.packageName !in suggested }
            Section("Other apps on this phone") {
                if (others.isEmpty()) Text("None.", color = Color.Gray)
                others.forEach { c ->
                    EditorRow(c.label) { TextButton(onClick = { save(tools + c.packageName) }) { Text("Add") } }
                }
            }

            val blocked = candidates.filter { it.blocked != null }
            if (blocked.isNotEmpty()) Section("Can't be added") {
                TextButton(onClick = { showBlocked = !showBlocked }) {
                    Text(if (showBlocked) "Hide" else "Show ${blocked.size} app${if (blocked.size == 1) "" else "s"}")
                }
                if (showBlocked) blocked.forEach { c -> EditorRow(c.label, note = c.blocked?.reason) {} }
            }

            Button(onClick = { screen = back }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }

    @Composable
    private fun EditorRow(label: String, note: String? = null, actions: @Composable RowScope.() -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label)
                if (note != null) Text(note, color = Color.Gray, fontSize = 12.sp)
            }
            actions()
        }
    }

    // ---------------------------------------------------------------- SHARED PIECES

    @Composable
    private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1C1C1E)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            content()
        }
    }

    /** Radio buttons: picking one automatically un-picks the others. */
    @Composable
    private fun ChoiceGroup(choices: List<Choice>, selected: String?, onPick: (String) -> Unit, onInstall: (String) -> Unit) {
        choices.forEach { c ->
            val isInstalled = installed(c.packageName)
            Row(
                Modifier.fillMaxWidth().clickable { onPick(c.id) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected == c.id, onClick = { onPick(c.id) })
                Text(c.label, Modifier.weight(1f))
                if (!isInstalled) TextButton(onClick = { onInstall(c.packageName) }) { Text("Install") }
            }
        }
    }

    @Composable
    private fun CoreRow(label: String, pkg: String?, installable: Boolean = false) {
        val ok = installed(pkg)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ok) "✓" else "✗", color = if (ok) Color(0xFF34C759) else Color(0xFFFF453A), modifier = Modifier.width(24.dp))
            Text(label, Modifier.weight(1f))
            if (!ok && installable && pkg != null) TextButton(onClick = { open(AppCatalog.playStorePage(pkg)) }) { Text("Install") }
        }
    }

    @Composable
    private fun PinField(value: String, label: String, onChange: (String) -> Unit) {
        OutlinedTextField(
            value = value,
            onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(8)) },
            label = { Text(label) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
    }

    @Composable
    private fun PinSetter(onSave: (String) -> Unit) {
        var a by remember { mutableStateOf("") }
        var b by remember { mutableStateOf("") }
        PinField(a, "New PIN (4–8 digits)") { a = it }
        PinField(b, "Repeat PIN") { b = it }
        val valid = a.length >= 4 && a == b
        Button(onClick = { onSave(a); a = ""; b = "" }, enabled = valid) { Text("Save PIN") }
        if (a.length >= 4 && b.isNotEmpty() && a != b) Text("PINs don't match", color = MaterialTheme.colorScheme.error)
    }
}
