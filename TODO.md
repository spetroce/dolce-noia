# TODO

## Easier install

Decision: keep the device-owner lockdown as the only mode. A softer "Easy mode" (accessibility
service and notification listener, no computer) was considered and dropped: it's a speed bump
anyone can turn off in Settings, and that isn't what Dolce Noia is for. Instead, make the one-time
computer step easy.

### Setup web page (`setup-web/`)
A page that runs in Chrome or Edge on any computer and talks to the phone over USB (WebUSB, via
Tango/ya-webadb). Nothing to install on the computer, no factory reset.

- [x] Guided steps: USB debugging (with Samsung, Xiaomi, OnePlus/OPPO notes), connect, check the
      phone, set device owner, finish on the phone.
- [x] Phone check that re-runs every few seconds: Android version, other device owner, app
      installed, extra users/profiles, accounts listed by name.
- [x] Install the app from an `.apk` file through the page.
- [x] Clear messages for each `dpm` failure; one retry for the stale-admin "Not active admin" case.
- [x] Unit tests, plus the full flow tested against an Android 15 emulator through a dev-only adb
      bridge.
- [x] GitHub Pages workflow.
- [ ] Test the WebUSB connection on a real phone, from Windows, Mac and Linux. (The emulator can't
      be reached over WebUSB, so this part is untested.)
- [ ] Turn on GitHub Pages for the repo (Settings → Pages → Source: GitHub Actions) and link the
      page from the README and the Play listing.
- [ ] Set `PLAY_URL` in `setup-web/src/main.ts` once the app is on the Play Store.
- [ ] Find out which app accounts can't be removed from Settings (WhatsApp? Samsung?) and
      whether they block `set-device-owner`. Today the page says to uninstall such apps for a minute.
- [ ] Check the Samsung and Xiaomi menu paths in the guide on real phones.
- [ ] Windows: confirm which phones need a maker's USB driver for WebUSB, and link the drivers.

### Later: setup on the phone itself, no computer
- [ ] On-phone setup over Wireless debugging (Android 11+, needs Wi-Fi), the way Shizuku does it:
      the app guides the user to turn on Developer options and Wireless debugging, the user enters
      the pairing code, and the app runs `dpm set-device-owner` against the phone's own adb.
      Needs an adb client library that supports pairing. Same account and user rules as above.

## Open decisions

- [ ] **Android 14 restriction bug.** On the Android 14 emulator (build UE1A.230829.050), if the phone
      restarts while locked down, the restrictions (no factory reset from Settings, no USB debugging,
      no safe mode, no new users) stay on even after Exit lockdown or Remove completely. Android 15
      clears them correctly. Choose one for Android 14:
      keep all (current code) / skip the debugging and factory-reset blocks on 14 (recommended) /
      skip all four on 14. See `Kiosk.restrictions`.

## Tools page, Meet and Wi-Fi sign-in (added)

Done: Meet replaced the Clock tile (the big clock opens the Clock app); a Tools page one swipe to
the right, edited behind the PIN, with "tools, not feeds" rules (`Tools.kt`, unit-tested); the
"Sign in to Wi-Fi network" screen is allowed. Tested on the Android 15 emulator: added apps open
while locked, removed ones are blocked, Chrome/YouTube/Google app can't be added, Home and Back
return to the main page, and a fake hotel Wi-Fi login opened from the notification while locked.

- [ ] Confirm Google Meet's package (`com.google.android.apps.tachyon`) on a real phone; the
      emulator image doesn't include Meet.
- [ ] Real-phone checks: Microsoft Authenticator push approvals, Outlook/Teams sign-in (they may try
      to open a browser tab, which is blocked), Google Wallet tap-to-pay.
- [ ] Apps that aren't on the Tools page are suspended during lockdown. Check whether that stops
      background features (Tesla phone key, Pixel Buds settings, Google Home routines) for people
      who haven't added them, and if so, say so in the editor.
- [ ] Check the hotspot works while locked (Quick Settings tile and Settings). Some carriers run an
      entitlement check from their own app, which lock-task mode may block.
- [ ] Decide on a link viewer for QR codes and links in texts (idea 3; not started).
- [ ] Work profiles (Intune/Company Portal enrollment) can't coexist with Dolce Noia as device
      owner. Document this for people whose employer requires one.

## Smaller items

- [ ] App setup screen: "Sign into your AI and music apps before locking down." Browsers and
      Gmail are suspended under lockdown, so email-link and browser-based logins fail afterwards.
      (The setup web page already says this on its last step.)
- [ ] Test that a suspended app's notifications (e.g. Instagram) are hidden during lockdown and come
      back on exit. Not yet verified; needs a test app that posts a notification.
- [ ] Test a full Google sign-in from Settings while locked down (2-step verification may try to open
      something that's blocked).
- [ ] Test on real hardware, especially Samsung (own in-call, contacts and calculator apps), and on an
      Android 9 phone where Chrome may be the WebView provider (Chrome is suspended under lockdown).
- [ ] Check the flashlight button switches to "off" when the Camera app takes the flash (couldn't be
      exercised on the emulator).
