# TODO

## Easier install (no computer)

Today, setup needs a computer (`adb`) and a phone with no accounts on it. Few people will do that.
Android deliberately won't let a store-installed app take full control of a phone by itself, so the
plan is two levels of protection rather than one easier route to the current lockdown.

### Easy mode: install from the Play Store, no computer, no reset
The default store experience. The app walks the user through a few permission screens.

- [ ] Dolce Noia as the home screen (as today).
- [ ] Accessibility service: when a blocked app or a browser tab (e.g. a Chrome Custom Tab inside an
      allowed app) comes to the front, send the user back Home.
- [ ] Notification listener: cancel notifications from blocked apps (Instagram, etc.).
- [ ] First-launch flow: choose Easy or Strict, then step-by-step permission screens with deep links
      into the right Settings pages.
- [ ] Play Store prominent-disclosure screen for the accessibility service.

Trade-off: it's a speed bump, not a lock. Turning off the permission in Settings, uninstalling, or
booting into safe mode gets around it. Fine for adults choosing it for themselves; not enough for a
parent locking down a child's phone.

Risk: Google reviews non-accessibility uses of the accessibility service closely. Some focus and
wellbeing apps are approved, but approval isn't guaranteed.

### Strict mode: today's device-owner lockdown, set up on the phone itself
- [ ] On-phone setup over Wireless debugging (Android 11+, needs Wi-Fi), the way Shizuku does it:
      the app guides the user to turn on Developer options and Wireless debugging, the user enters
      the pairing code, and the app runs `dpm set-device-owner` against the phone's own adb.
      Needs an adb client library that supports pairing.
- [ ] The guide must still have the user remove every account for that one step
      (Settings → Accounts), then sign back in afterwards.
- [ ] Keep the existing paths: a computer with `adb`, and (optionally) a setup QR code scanned on a
      freshly reset phone (tap the welcome screen 6 times).

| | Easy | Strict |
|---|---|---|
| Install | Play Store, a few taps | Play Store, then a guided ~10-minute setup |
| Remove accounts / reset | No | Remove accounts temporarily |
| Can be undone without the PIN | Yes, with effort | No |
| Good for | Adults choosing it for themselves | Parents, or "I really mean it" |

Suggested order: Easy mode first, Strict on-phone setup later.

## Open decisions

- [ ] **Android 14 restriction bug.** On the Android 14 emulator (build UE1A.230829.050), if the phone
      restarts while locked down, the restrictions (no factory reset from Settings, no USB debugging,
      no safe mode, no new users) stay on even after Exit lockdown or Remove completely. Android 15
      clears them correctly. Choose one for Android 14:
      keep all (current code) / skip the debugging and factory-reset blocks on 14 (recommended) /
      skip all four on 14. See `Kiosk.restrictions`.

## Smaller items

- [ ] Setup screen and README: "Sign into your AI and music apps before locking down." Browsers and
      Gmail are suspended under lockdown, so email-link and browser-based logins fail afterwards.
- [ ] README: document removing all accounts as an alternative to a full factory reset.
- [ ] Test that a suspended app's notifications (e.g. Instagram) are hidden during lockdown and come
      back on exit. Not yet verified; needs a test app that posts a notification.
- [ ] Test a full Google sign-in from Settings while locked down (2-step verification may try to open
      something that's blocked).
- [ ] Test on real hardware, especially Samsung (own in-call, contacts and calculator apps), and on an
      Android 9 phone where Chrome may be the WebView provider (Chrome is suspended under lockdown).
- [ ] Check the flashlight button switches to "off" when the Camera app takes the flash (couldn't be
      exercised on the emulator).
- [ ] Update the launcher icon: it still shows a 3×3 grid; the home screen is now 3×4.
