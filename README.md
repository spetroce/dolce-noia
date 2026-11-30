# Dolce Noia

*Less smartphone. More you.*

## Why Dolce Noia
Most smartphones are built to keep you scrolling. Feeds, browsers and endless apps compete for your attention, and the useful parts of the phone get buried under the distracting ones.

Dolce Noia keeps the useful parts and removes the rest. You can still call and text, keep your contacts and calendar, jot a note, find your way, take and look back at photos, listen to music, set an alarm, turn on the flashlight, do quick math, and ask an AI assistant when you need information. There's nothing to scroll and nothing new to download on impulse.

*Dolce noia* is Italian for "sweet boredom." Once the feeds are gone, the phone gets a little boring, and that's the point. There's no reason to keep it in your hand, so it goes back in your pocket and you get your time, and the people around you, back.

It's for anyone who wants a phone that works as a tool rather than a time sink: people cutting back on screen time, parents setting up a first phone, or anyone who has tried a "dumbphone" and missed maps and a good camera. You keep your existing Android phone. Dolce Noia just changes what it can do.

## What it does
Dolce Noia turns any Android 9+ phone into a minimal phone. Only these apps can run:

| Always allowed | Pick one |
|---|---|
| Phone, Messages, Google Meet, Contacts, Camera, Clock, Calculator, Google Maps, Google Photos, Google Calendar, Google Keep, Settings, plus a flashlight | **AI:** Claude, Gemini or Grok |
| | **Music:** Spotify or YouTube Music |
| | **Tools page:** any apps the PIN holder adds for work and errands, like an authenticator, Outlook, Teams or a banking app |

There is no browser, no Play Store and nothing with an endless feed. A PIN-protected admin screen lets you change your picks, edit the Tools page, install updates, or turn the lockdown off.

## How it works
- **Launcher.** Dolce Noia replaces the home screen with a 3×4 grid of icons, a large clock, and a flashlight button and Settings gear in the top corner. Tap the clock to open the Clock app.
- **Tools page.** Swipe right from the main page for a second page of apps the PIN holder chose (**Edit** asks for the PIN). The rule is "tools, not feeds": browsers, app stores, games, social and video feeds, and extra AI or music apps can't be added, since any one of them would undo the lockdown. Suggestions cover the usual work and errand apps (Microsoft and Google Authenticator, Duo, Okta, Outlook, Teams, Gmail, Slack, Zoom, Wallet, Drive, Translate, Uber, Lyft), apps for things you own (Google Home, Pixel Buds, Tesla), and major US banks and payment apps, which are only suggested if they're already installed. Any other bank can be added from the list of apps on the phone. Choosing one that isn't installed opens its Play Store page and puts it on the page once installed. See `Tools.kt`.
- **Wi-Fi sign-in works.** The "Sign in to Wi-Fi network" screen for hotel, airport and cafe Wi-Fi is allowed. It only appears when a network asks for a login, and has no address bar.
- **Device owner + lock-task mode.** Android's built-in kiosk system blocks every app that isn't on the allowlist. Links that try to open a browser or the Play Store just don't open.
- **Other apps are suspended.** While locked down, every app that isn't allowed, and every web browser, is paused (suspended). That stops an allowed app from showing a browser tab inside itself. Suspended apps keep their data and come back when you exit lockdown.
- **No back doors.** While locked down, factory reset from Settings, USB debugging, safe mode and new users are all blocked. Exiting lockdown lifts these.
- **Admin mode.** Long-press the clock, then enter your PIN.

## 1. Build it
1. Install [Android Studio](https://developer.android.com/studio).
2. Choose **File → Open** and select this project folder. Let Gradle sync; Studio downloads everything it needs.
3. Choose **Build → Build APK(s)**. The APK ends up in `app/build/outputs/apk/debug/`.

Or from a terminal (needs JDK 17–21 and the Android SDK, with `ANDROID_HOME` or `local.properties` pointing at it):
```
./gradlew assembleDebug testDebugUnitTest
```

For development only, `-PkeepAdbWhileLocked=true` builds a version that leaves USB debugging working during lockdown, so you can test with adb. Don't put that build on a real phone: adb can end the lockdown.

## 2. Install on a phone (one time, needs a computer)
Android lets an app become device owner only while the phone has **one user and no accounts**.
There's no need to factory-reset: sign out of every account for a minute, then sign back in.

**Easiest: the setup page.** [`setup-web/`](setup-web/) is a web page that does this over USB
from Chrome or Edge, with nothing to install on the computer. It walks through USB debugging,
lists the accounts and extra users to remove (and notices when they're gone), installs the app
from an `.apk` if needed, and makes Dolce Noia the device owner. See
[setup-web/README.md](setup-web/README.md) to run or deploy it.

**By hand, with `adb`:**
1. Turn on Developer options (tap **Settings → About → Build number** 7 times), then turn on **USB debugging**.
2. Remove every account (**Settings → Passwords & accounts**), plus any extra users, work profile,
   Secure Folder, Dual apps or Private space.
3. Connect the phone to your computer and run:
   ```
   adb install app-debug.apk
   adb shell dpm set-device-owner com.dolcenoia.launcher/.AdminReceiver
   ```
   Install first: running `set-device-owner` before the app is installed can leave a stale admin
   record, and later attempts then fail with "Not active admin". Fix that with
   `adb shell dpm set-active-admin com.dolcenoia.launcher/.AdminReceiver` and run it again.
4. Sign back into your accounts, then open Dolce Noia and set it as the home app.
5. On the setup screen:
   - Use **Open Settings** to sign into your Google account and Wi-Fi.
   - Pick your AI app and your music app, and install them if needed.
   - Install Maps, Photos, Contacts, Calendar, Keep and Meet if they're missing.
   - Optionally, **Choose tools** for the Tools page, and sign into those apps now: sign-ins that
     need a web browser won't work once the phone is locked down.
   - Set a PIN.
6. Tap **Lock it down**.

## Admin mode (long-press the clock)
After 5 wrong PINs in a row, PIN entry pauses for 30 seconds, doubling with each further miss up to 15 minutes. Restarting the phone doesn't skip the wait.

- Switch your AI or music app. Only one of each can be picked.
- Edit the Tools page (also reachable from **Edit** on the Tools page itself).
- Open the Play Store temporarily for installs and updates. Access ends when you go back home.
- Change your PIN.
- **Use current default apps.** The Phone, Messages, Camera, Clock and Calculator apps are fixed when you lock down, so changing a default in Settings can't sneak another app in. If you really do switch, say, your texting app, change the default in Settings and then tap this.
- **Exit lockdown**, or **Remove Dolce Noia completely** so it can be uninstalled.

**Forgot the PIN?** Factory reset from Settings is blocked while locked down, so the only way out is to erase the phone from its recovery menu (hold the power and volume buttons while it starts; the exact buttons vary by brand). That wipes the phone.

**Updating Dolce Noia** needs USB debugging, which is off during lockdown. Exit lockdown first, install the update with `adb install -r app-debug.apk`, then lock it down again.

## Notes and known gaps
- **Untested on real hardware.** Expect small fixes for specific phone brands. Samsung in particular uses its own in-call and contacts apps; see `AppCatalog.SYSTEM_SUPPORT`.
- Background app updates still run normally.
- Settings is always available (gear icon). Apps opened from inside Settings are still blocked.
- **Android 14 (at least the August 2023 build used for testing):** if the phone restarts while locked down, Android keeps the restrictions above (no factory reset from Settings, no USB debugging, no safe mode, no new users) even after you exit lockdown or remove Dolce Noia. This is an Android bug; Android 15 clears them correctly. See `Kiosk.restrictions`.
- The AI app's web search is the one way left to get information from the web. That's by design.
- Package names live in `AppCatalog.kt`. Edit them there if an app's ID changes.
