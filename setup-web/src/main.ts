import "./style.css";
import { ConnectError, connectUsb, webUsbSupported, type Connection } from "./connection";
import {
  accountLabel,
  checkPhone,
  isDone,
  MIN_SDK,
  openApp,
  problems,
  setDeviceOwner,
  userHint,
  type OwnerResult,
  type Problem,
  type Report,
} from "./phone";

/** Set once the Play Store listing exists. */
const PLAY_URL: string | null = null;
const RECHECK_MS = 4000;

type Step = "debugging" | "connect" | "check" | "owner" | "done";
const STEPS: { id: Step; title: string }[] = [
  { id: "debugging", title: "Turn on USB debugging" },
  { id: "connect", title: "Connect the phone" },
  { id: "check", title: "Get the phone ready" },
  { id: "owner", title: "Hand over to Dolce Noia" },
  { id: "done", title: "Finish on the phone" },
];

const state = {
  step: "debugging" as Step,
  conn: null as Connection | null,
  connecting: "idle" as "idle" | "picking" | "approve",
  connectError: null as { kind: ConnectError["kind"]; message: string } | null,
  disconnectedNotice: false,
  report: null as Report | null,
  checkError: null as string | null,
  installing: false,
  installError: null as string | null,
  owning: false,
  ownerResult: null as OwnerResult | null,
  opened: false,
};

let recheckTimer: number | undefined;
let lastReportJson = "";
let focusStep = false;

// ---------- tiny DOM helper ----------

type Child = Node | string | null | undefined | false | Child[];
function h(tag: string, props: Record<string, unknown> = {}, ...children: Child[]): HTMLElement {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (v === undefined || v === null || v === false) continue;
    if (k.startsWith("on") && typeof v === "function") el.addEventListener(k.slice(2), v as EventListener);
    else if (k === "class") el.className = String(v);
    else el.setAttribute(k, v === true ? "" : String(v));
  }
  const add = (c: Child) => {
    if (c === null || c === undefined || c === false) return;
    if (Array.isArray(c)) c.forEach(add);
    else el.append(c);
  };
  children.forEach(add);
  return el;
}
const code = (s: string) => h("code", {}, s);
const path = (...parts: string[]) =>
  h("span", { class: "path" }, parts.flatMap((p, i) => (i ? [h("span", { class: "arrow", "aria-hidden": "true" }, " → "), p] : [p])));

// ---------- state changes ----------

function go(step: Step) {
  state.step = step;
  focusStep = true;
  scheduleRecheck();
  render();
}

function attach(conn: Connection) {
  state.conn = conn;
  conn.disconnected.then(() => {
    if (state.conn !== conn) return;
    state.conn = null;
    state.report = null;
    lastReportJson = "";
    if (state.step !== "done") {
      state.disconnectedNotice = true;
      state.connecting = "idle";
      go("connect");
    } else render();
  });
}

async function connect() {
  if (bridge) {
    attach(bridge);
    go("check");
    await runCheck();
    return;
  }
  state.connectError = null;
  state.disconnectedNotice = false;
  state.connecting = "picking";
  render();
  try {
    const conn = await connectUsb(() => {
      state.connecting = "approve";
      render();
    });
    attach(conn);
    state.connecting = "idle";
    go("check");
    await runCheck();
  } catch (e) {
    state.connecting = "idle";
    state.connectError =
      e instanceof ConnectError
        ? { kind: e.kind, message: e.message }
        : { kind: "failed", message: String((e as Error)?.message ?? e) };
    render();
  }
}

async function runCheck() {
  const conn = state.conn;
  if (!conn) return;
  try {
    const report = await checkPhone(conn.shell);
    if (conn !== state.conn) return;
    state.checkError = null;
    state.report = report;
    if (state.step === "check" && isDone(report)) {
      state.step = "done";
      focusStep = true;
    }
  } catch (e) {
    state.checkError = String((e as Error)?.message ?? e);
  }
  const json = JSON.stringify([state.report, state.checkError, state.step]);
  if (json !== lastReportJson || focusStep) {
    lastReportJson = json;
    render();
  }
  scheduleRecheck();
}

function scheduleRecheck() {
  window.clearTimeout(recheckTimer);
  const r = state.report;
  const waitingOnUser = state.step === "check" && state.conn && !state.installing && (!r || problems(r).length > 0);
  if (waitingOnUser) recheckTimer = window.setTimeout(runCheck, RECHECK_MS);
}

async function installApk(file: File) {
  const conn = state.conn;
  if (!conn) return;
  state.installing = true;
  state.installError = null;
  render();
  try {
    await conn.installApk(file);
  } catch (e) {
    const msg = String((e as Error)?.message ?? e);
    state.installError = /USER_RESTRICTED/.test(msg)
      ? "The phone refused the install. Check the phone for a prompt to allow it. On Xiaomi, Redmi and POCO phones, turn on Install via USB in Developer options."
      : /NOT_APK|INVALID_APK|PARSE_FAILED/.test(msg)
        ? "That file isn't a valid Android app (.apk)."
        : /UPDATE_INCOMPATIBLE|SIGNATURES/.test(msg)
          ? "A different build of Dolce Noia is already on the phone. Uninstall it there first, then try again."
          : msg;
  }
  state.installing = false;
  lastReportJson = "";
  await runCheck();
  render();
}

async function takeOwnership() {
  const conn = state.conn;
  if (!conn) return;
  state.owning = true;
  state.ownerResult = null;
  render();
  let result: OwnerResult;
  try {
    result = await setDeviceOwner(conn.shell);
  } catch (e) {
    result = { ok: false, reason: "unknown", detail: String((e as Error)?.message ?? e) };
  }
  state.owning = false;
  state.ownerResult = result;
  if (result.ok) go("done");
  else render();
}

async function open() {
  if (!state.conn) return;
  try {
    await openApp(state.conn.shell);
    state.opened = true;
  } catch {
    /* the button is a convenience; the text says how to open it by hand */
  }
  render();
}

// ---------- views ----------

function stepDebugging(): Child {
  const brand = (name: string, ...body: Child[]) =>
    h("details", { class: "brand" }, h("summary", {}, name), h("div", { class: "brand-body" }, body));
  return [
    h(
      "p",
      {},
      "USB debugging lets this page talk to the phone. It takes a minute, and Dolce Noia blocks it again once the phone is locked down.",
    ),
    h(
      "ol",
      { class: "steps-list" },
      h("li", {}, "On the phone, open ", path("Settings", "About phone"), " and tap ", h("b", {}, "Build number"), " 7 times. Enter your screen lock if asked. You'll see “You are now a developer”."),
      h("li", {}, "Open ", h("b", {}, "Developer options"), " (usually in ", path("Settings", "System"), ") and turn on ", h("b", {}, "USB debugging"), "."),
    ),
    h("p", { class: "muted" }, "Menu names differ a little between phone makers:"),
    brand(
      "Samsung",
      h("p", {}, path("Settings", "About phone", "Software information"), ", then tap ", h("b", {}, "Build number"), " 7 times. ", h("b", {}, "Developer options"), " then appears at the bottom of Settings."),
    ),
    brand(
      "Xiaomi, Redmi, POCO",
      h("p", {}, path("Settings", "About phone"), ", then tap ", h("b", {}, "OS version"), " (or ", h("b", {}, "MIUI version"), ") 7 times. Developer options is in ", path("Settings", "Additional settings"), "."),
      h("p", {}, "To install the Dolce Noia app file from this page, also turn on ", h("b", {}, "Install via USB"), " there."),
    ),
    brand(
      "OnePlus, OPPO, realme",
      h("p", {}, path("Settings", "About device", "Version"), ", then tap ", h("b", {}, "Build number"), " 7 times. Developer options is in ", path("Settings", "System settings"), " or ", path("Settings", "Additional settings"), "."),
    ),
    brand(
      "Pixel, Motorola, Nokia and most others",
      h("p", {}, "The steps above, as written. Developer options is in ", path("Settings", "System"), "."),
    ),
    h("div", { class: "actions" }, h("button", { class: "primary", onclick: () => go("connect") }, "USB debugging is on")),
  ];
}

function stepConnect(): Child {
  const err = state.connectError;
  const linux = /Linux/.test(navigator.userAgent) && !/Android|CrOS/.test(navigator.userAgent);
  return [
    state.disconnectedNotice && h("p", { class: "notice warn", role: "status" }, "The phone was disconnected. Plug it back in and connect again."),
    h(
      "ol",
      { class: "steps-list" },
      h("li", {}, "Plug the phone into this computer with a USB cable and unlock it."),
      h("li", {}, "Press ", h("b", {}, "Connect phone"), ". Chrome lists your phone: choose it and press ", h("b", {}, "Connect"), "."),
      h("li", {}, "On the phone, tap ", h("b", {}, "Allow"), " on “Allow USB debugging?”. Tick ", h("b", {}, "Always allow from this computer"), " first."),
    ),
    state.connecting === "approve" &&
      h(
        "p",
        { class: "notice", role: "status" },
        h("span", { class: "spinner", "aria-hidden": "true" }),
        "Waiting for you to tap Allow on the phone… If nothing appears, unplug the phone, plug it back in and press Connect phone again.",
      ),
    err && err.kind === "busy"
      ? h(
          "div",
          { class: "notice error", role: "alert" },
          h("p", {}, h("b", {}, "Another program on this computer is using the phone."), " It's usually adb or Android Studio. Close it, or run ", code("adb kill-server"), ", then press Connect phone again."),
        )
      : err &&
        h(
          "div",
          { class: "notice error", role: "alert" },
          h("p", {}, h("b", {}, err.kind === "cancelled" ? "No phone was chosen." : "Couldn't connect to the phone."), err.kind === "failed" ? ` (${err.message})` : ""),
          h("p", {}, "If your phone wasn't in Chrome's list:"),
          h(
            "ul",
            {},
            h("li", {}, "Check that USB debugging is still on, and the phone is unlocked."),
            h("li", {}, "Try another cable. Some cables only charge."),
            h("li", {}, "Pull down the notification shade, tap the USB notification and choose ", h("b", {}, "File transfer"), "."),
            h("li", {}, "On Windows, you may need your phone maker's USB driver (search for “", h("i", {}, "your phone maker"), " USB driver”)."),
            linux && h("li", {}, "On Linux, Chrome needs permission to use the phone: install your distribution's ", code("android-udev-rules"), " package, then unplug and replug the phone."),
          ),
        ),
    h("div", { class: "actions" }, h("button", { class: "primary", onclick: connect, disabled: state.connecting === "picking" }, state.connecting === "picking" ? "Connecting…" : "Connect phone")),
  ];
}

type RowStatus = "ok" | "todo" | "stop";
function row(status: RowStatus, title: string, ...body: Child[]): HTMLElement {
  const icon = { ok: "✓", todo: "!", stop: "✕" }[status];
  const label = { ok: "Done", todo: "To do", stop: "Can't continue" }[status];
  return h(
    "li",
    { class: `check ${status}` },
    h("span", { class: "check-icon", "aria-hidden": "true" }, icon),
    h("div", { class: "check-body" }, h("p", { class: "check-title" }, h("span", { class: "sr-only" }, `${label}: `), title), body),
  );
}

function stepCheck(): Child {
  const r = state.report;
  if (!r) {
    return [
      state.checkError
        ? h("p", { class: "notice error", role: "alert" }, "Couldn't read the phone: ", state.checkError)
        : h("p", { class: "notice", role: "status" }, h("span", { class: "spinner", "aria-hidden": "true" }), "Checking the phone…"),
    ];
  }
  const found = (kind: Problem["kind"]) => problems(r).find((p) => p.kind === kind);
  const list = problems(r);
  const blocked = list.some((p) => p.kind === "old-android" || p.kind === "other-owner");
  const phoneName = [r.info.manufacturer, r.info.model].filter(Boolean).join(" ");

  const old = found("old-android");
  const other = found("other-owner");
  const users = found("users");
  const accounts = found("accounts");

  const rows: HTMLElement[] = [
    old
      ? row("stop", `Android ${r.info.release} is too old`, h("p", {}, `Dolce Noia needs Android 9 or newer (this phone reports API level ${r.info.sdk}; ${MIN_SDK} is the minimum).`))
      : row("ok", `Android ${r.info.release}${phoneName ? ` on ${phoneName}` : ""}`),
    other && other.kind === "other-owner"
      ? row(
          "stop",
          "This phone is already managed by another app",
          h("p", {}, "It's controlled by ", code(other.owner.packageName), ", which usually means a work or school phone. Only one app can manage a phone, so Dolce Noia can't be set up on it."),
        )
      : row("ok", "Not managed by a company or school"),
    !r.installed
      ? row(
          "todo",
          "Install Dolce Noia",
          h(
            "p",
            {},
            PLAY_URL ? ["Install it on the phone from the ", h("a", { href: PLAY_URL, target: "_blank", rel: "noopener" }, "Play Store"), "."] : "Install it on the phone from the Play Store.",
            " This page notices when it's there.",
          ),
          h(
            "p",
            { class: "muted" },
            "Have the app file (.apk) instead? ",
            h(
              "label",
              { class: "file" },
              state.installing ? "Installing…" : "Install from a file",
              h("input", {
                type: "file",
                accept: ".apk,application/vnd.android.package-archive",
                disabled: state.installing,
                onchange: (e: Event) => {
                  const f = (e.target as HTMLInputElement).files?.[0];
                  if (f) installApk(f);
                },
              }),
            ),
          ),
          state.installError && h("p", { class: "notice error", role: "alert" }, state.installError),
        )
      : row("ok", "Dolce Noia is installed"),
    users && users.kind === "users"
      ? row(
          "todo",
          users.users.length === 1 ? "Remove the other user on this phone" : `Remove the ${users.users.length} other users on this phone`,
          h("ul", { class: "found" }, users.users.map((u) => h("li", {}, u.name || `User ${u.id}`, userHint(u) && h("span", { class: "muted" }, ` (${userHint(u)})`)))),
          h("p", {}, "Android only lets an app manage a phone that has one user. Remove these on the phone:"),
          h(
            "ul",
            {},
            h("li", {}, "Users and guests: ", path("Settings", "System", "Users"), " (Samsung: ", path("Settings", "Accounts and backup", "Users"), ")."),
            h("li", {}, "A work profile: ", path("Settings", "Accounts"), ", then ", h("b", {}, "Remove work profile"), "."),
            h("li", {}, "Samsung Secure Folder or Dual Messenger, Xiaomi Second space or Dual apps, and Android's Private space count too. Back up anything inside them first."),
          ),
        )
      : row("ok", "Only one user"),
    accounts && accounts.kind === "accounts"
      ? row(
          "todo",
          accounts.count === 1 ? "Sign out of 1 account for a minute" : `Sign out of ${accounts.count} accounts for a minute`,
          accounts.accounts.length > 0 &&
            h("ul", { class: "found" }, accounts.accounts.map((a) => h("li", {}, h("b", {}, accountLabel(a.type)), " ", a.name))),
          h(
            "p",
            {},
            "Android only lets an app take charge of a phone with no accounts on it. Open ",
            path("Settings", "Passwords & accounts"),
            " (Samsung: ",
            path("Settings", "Accounts and backup", "Manage accounts"),
            ") and remove each one.",
          ),
          h("p", {}, "Nothing is deleted: your email, photos and contacts stay in the cloud, and you'll sign back in right after the next step."),
          h("p", { class: "muted" }, "If an app won't let you remove its account, uninstall that app for now and reinstall it afterwards. Back up its data first."),
        )
      : row("ok", "No accounts signed in"),
  ];

  return [
    h("ul", { class: "checks" }, rows),
    state.checkError && h("p", { class: "notice error", role: "alert" }, "Couldn't read the phone: ", state.checkError),
    list.length > 0 && !blocked && h("p", { class: "muted live", role: "status" }, h("span", { class: "spinner small", "aria-hidden": "true" }), "This list updates by itself as you make changes on the phone."),
    h("div", { class: "actions" }, h("button", { class: "primary", disabled: list.length > 0, onclick: () => go("owner") }, "Continue")),
  ];
}

function ownerError(res: Extract<OwnerResult, { ok: false }>): Child {
  const text: Record<typeof res.reason, string> = {
    accounts: "The phone still has an account on it. Some apps add one in the background right after you remove it.",
    users: "The phone still has another user or profile on it.",
    "already-owned": "Another app already manages this phone.",
    "not-installed": "Dolce Noia isn't installed on the phone.",
    unknown: "The phone said no.",
  };
  return h(
    "div",
    { class: "notice error", role: "alert" },
    h("p", {}, h("b", {}, text[res.reason])),
    res.detail && h("p", { class: "muted" }, "The phone's message: ", code(res.detail)),
    h(
      "div",
      { class: "actions" },
      h("button", {
        class: "secondary",
        onclick: () => {
          state.ownerResult = null;
          lastReportJson = "";
          go("check");
          runCheck();
        },
      }, "Check the phone again"),
    ),
  );
}

function stepOwner(): Child {
  const res = state.ownerResult;
  return [
    h("p", {}, "This makes Dolce Noia the phone's ", h("i", {}, "device owner"), ". That's what lets it switch apps off for real, and block safe mode and factory resets while the phone is locked down."),
    h("p", {}, "It doesn't lock anything yet. You choose your apps and a PIN on the phone next, and you can undo all of it later from Dolce Noia's settings with that PIN."),
    res && !res.ok && ownerError(res),
    h("div", { class: "actions" }, h("button", { class: "primary", onclick: takeOwnership, disabled: state.owning }, state.owning ? "Setting up…" : "Set up Dolce Noia")),
  ];
}

function stepDone(): Child {
  return [
    h("p", { class: "notice ok", role: "status" }, h("b", {}, "Dolce Noia is in charge of the phone."), " Three things left, all on the phone:"),
    h(
      "ol",
      { class: "steps-list" },
      h(
        "li",
        {},
        h("b", {}, "Sign back in. "),
        "Add your accounts again in ",
        path("Settings", "Passwords & accounts"),
        ". Sign into your AI and music apps now too: browsers and Gmail are switched off once the phone is locked down, so logins that need them won't work later.",
      ),
      h(
        "li",
        {},
        h("b", {}, "Open Dolce Noia. "),
        "Pick your apps, set a PIN, then tap ",
        h("b", {}, "Lock it down"),
        ". ",
        state.conn && h("button", { class: "link", onclick: open }, state.opened ? "Opened on the phone ✓" : "Open it on the phone now"),
      ),
      h("li", {}, h("b", {}, "Unplug the phone. "), "You can close this page."),
    ),
  ];
}

const VIEWS: Record<Step, () => Child> = {
  debugging: stepDebugging,
  connect: stepConnect,
  check: stepCheck,
  owner: stepOwner,
  done: stepDone,
};

function summary(step: Step): string {
  switch (step) {
    case "debugging":
      return "On";
    case "connect":
      return state.conn ? `Connected${state.report?.info.model ? ` to ${state.report.info.model}` : ""}` : "Done";
    case "check":
      return "Ready";
    case "owner":
      return "Done";
    default:
      return "";
  }
}

function unsupported(): HTMLElement {
  const mobile = /Android|iPhone|iPad/i.test(navigator.userAgent);
  return h(
    "div",
    { class: "notice error", role: "alert" },
    h("p", {}, h("b", {}, mobile ? "Open this page on a computer." : "This browser can't connect to phones.")),
    h(
      "p",
      {},
      mobile
        ? "Setup runs on a Windows, Mac, Linux or Chromebook computer, with the phone plugged in by USB."
        : "Open this page in Google Chrome or Microsoft Edge. Safari and Firefox don't support USB connections to phones.",
    ),
  );
}

function render() {
  const root = document.getElementById("app")!;
  const current = STEPS.findIndex((s) => s.id === state.step);
  const supported = webUsbSupported() || bridge !== null;
  // Re-rendering replaces every element, so carry keyboard focus across it.
  const active = document.activeElement;
  const hadFocus = active !== null && root.contains(active);
  const focusedId = hadFocus ? active.id : "";

  root.replaceChildren(
    h(
      "header",
      { class: "top" },
      h("div", { class: "brandmark", "aria-hidden": "true" }),
      h("div", {}, h("h1", {}, "Set up Dolce Noia"), h("p", { class: "tagline" }, "A calm phone, with only the apps you need.")),
    ),
    h(
      "main",
      {},
      h(
        "section",
        { class: "intro" },
        h("p", {}, "This page makes Dolce Noia the manager of an Android phone, so its lockdown can't be switched off without your PIN. It takes about 10 minutes and nothing is erased."),
        h(
          "p",
          { class: "need" },
          h("b", {}, "You need: "),
          "this computer with Chrome or Edge, the phone, and a USB cable. Everything happens between this page and the phone; nothing is sent anywhere else.",
        ),
      ),
      !supported && unsupported(),
      h(
        "ol",
        { class: "wizard" },
        STEPS.map((s, i) => {
          const status = i < current ? "past" : i === current ? "current" : "future";
          const body = status === "current" && supported ? h("div", { class: "step-body" }, VIEWS[s.id]()) : null;
          return h(
            "li",
            { class: `step ${status}`, "aria-current": status === "current" ? "step" : undefined },
            h(
              "div",
              { class: "step-head" },
              h("span", { class: "num", "aria-hidden": "true" }, status === "past" ? "✓" : String(i + 1)),
              h("h2", { tabindex: "-1", id: `step-${s.id}` }, h("span", { class: "sr-only" }, `Step ${i + 1}: `), s.title),
              status === "past" && h("span", { class: "step-summary" }, summary(s.id)),
            ),
            body,
          );
        }),
      ),
    ),
    h(
      "footer",
      {},
      h("p", {}, "Prefer the command line? With ", code("adb"), " installed, run ", code("adb shell dpm set-device-owner com.dolcenoia.launcher/.AdminReceiver"), " once the app is installed and the phone has no accounts."),
    ),
  );
  root.querySelector(".brandmark")!.innerHTML = ICON_SVG;

  const heading = document.getElementById(`step-${state.step}`);
  if (focusStep) {
    focusStep = false;
    heading?.focus();
  } else if (hadFocus) {
    ((focusedId && document.getElementById(focusedId)) || heading)?.focus();
  }
}

const ICON_SVG = `<svg viewBox="18 18 72 72" width="56" height="56" role="img" aria-label="">
<rect x="0" y="0" width="108" height="108" fill="#FBE4D2"/>
<path d="M58,35 Q62,30.5 66,34 Q70,30.5 75,31" fill="none" stroke="#24486E" stroke-width="2.8" stroke-linecap="round" stroke-linejoin="round"/>
<path d="M39,56 A15,15 0 0 1 69,56 Z" fill="#E8742A"/>
<rect x="28" y="59" width="52" height="4" rx="2" fill="#24486E"/>
<rect x="38" y="67" width="32" height="4" rx="2" fill="#24486E"/>
<rect x="48" y="75" width="12" height="4" rx="2" fill="#24486E"/>
</svg>`;

// ---------- dev bridge: drive the real UI against an emulator, without WebUSB ----------
// `ADB_BRIDGE=1 npm run dev`, then open /?bridge. Not part of the production build.

const bridge: Connection | null =
  import.meta.env.DEV && new URLSearchParams(location.search).has("bridge")
    ? {
        name: "adb bridge",
        shell: async (command) => {
          const res = await fetch("/__adb/shell", { method: "POST", body: command });
          if (!res.ok) throw new Error(await res.text());
          return res.text();
        },
        installApk: async (file) => {
          const res = await fetch("/__adb/install", { method: "POST", body: file });
          const text = await res.text();
          if (!res.ok || !/Success/.test(text)) throw new Error(text);
        },
        disconnected: new Promise(() => {}),
        close: async () => {},
      }
    : null;

render();
