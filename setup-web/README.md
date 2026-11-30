# Dolce Noia setup page

A web page that makes Dolce Noia the device owner of an Android phone over USB, from Chrome or
Edge on Windows, Mac, Linux or ChromeOS. Nothing is installed on the computer: the page speaks adb
directly through WebUSB, using [Tango (ya-webadb)](https://github.com/yume-chan/ya-webadb).
Nothing leaves the computer; the page has no server side.

## What it does

1. Shows how to turn on USB debugging, with notes for Samsung, Xiaomi and OnePlus/OPPO.
2. Connects to the phone (Chrome's device picker, then "Allow USB debugging?" on the phone).
3. Checks the phone and re-checks every 4 seconds while the user fixes things:
   - Android 9 or newer
   - not already managed by another app (work or school phones)
   - Dolce Noia installed (from the Play Store, or from an `.apk` file through the page)
   - one user only (lists extra users, work profiles, Secure Folder, Dual apps, Private space)
   - no accounts (lists each one by name)
4. Runs `dpm set-device-owner com.dolcenoia.launcher/.AdminReceiver` and confirms it took.
5. Tells the user to sign back in and finish in the app, with a button that opens it on the phone.

All phone logic is in [`src/phone.ts`](src/phone.ts): plain shell commands and output parsing,
with no browser code, so it's tested in Node against fixtures and against a real emulator.

## Develop

```
npm install
npm run dev        # http://localhost:5173
npm test           # typecheck + unit tests
npm run build      # static site in dist/
```

WebUSB needs a secure context (https, or `localhost`) and Chrome or Edge.

**Test against an emulator without WebUSB.** The emulator isn't a USB device, so the dev server has
an opt-in bridge that runs the page's commands through your local `adb`:

```
ADB_BRIDGE=1 ADB=/path/to/adb npm run dev
# open http://localhost:5173/?bridge  ("Connect phone" then uses the bridge)
```

The bridge exists only in the dev server (`apply: "serve"`), only with `ADB_BRIDGE=1`, and only
answers same-origin requests. It isn't in the production build.

**Emulator test of the phone logic:** `ADB=/path/to/adb npm test` also runs
`test/emulator.test.ts`, which checks the connected phone and makes Dolce Noia its device owner.
Use a fresh emulator with the app installed.

## Deploy

`.github/workflows/setup-web.yml` tests, builds and publishes `dist/` to GitHub Pages on every push
to `master` that touches `setup-web/`. Turn it on once in the repository:
**Settings → Pages → Source: GitHub Actions**. (Pages on a private repository needs a paid plan.)
Any static host with https works too.

When Dolce Noia is on the Play Store, set `PLAY_URL` in `src/main.ts` so the install step links to it.

## Not yet verified

The flow was tested end to end against an Android 15 emulator through the dev bridge. The WebUSB
connection itself (`src/connection.ts`) needs a real phone on a real USB port, and hasn't been
tested yet.
