// Everything the setup page asks the phone, as plain shell commands and text parsing.
// No browser or WebUSB code here, so the same functions run against an emulator from Node tests.

export type Shell = (command: string) => Promise<string>;

export const PACKAGE = "com.dolcenoia.launcher";
export const ADMIN = `${PACKAGE}/.AdminReceiver`;
export const MAIN_ACTIVITY = `${PACKAGE}/.MainActivity`;
/** Matches minSdk in app/build.gradle.kts (Android 9). */
export const MIN_SDK = 28;

export interface PhoneInfo {
  manufacturer: string;
  model: string;
  release: string;
  sdk: number;
}

export interface Account {
  user: number;
  name: string;
  type: string;
}

export interface UserEntry {
  id: number;
  name: string;
}

export interface Owner {
  user: number;
  component: string;
  packageName: string;
  kind: "device" | "profile";
}

export interface Report {
  info: PhoneInfo;
  installed: boolean;
  deviceOwner: Owner | null;
  extraUsers: UserEntry[];
  accounts: Account[];
  /** May be higher than accounts.length if a line couldn't be parsed. */
  accountCount: number;
}

export type Problem =
  | { kind: "old-android" }
  | { kind: "not-installed" }
  | { kind: "other-owner"; owner: Owner }
  | { kind: "users"; users: UserEntry[] }
  | { kind: "accounts"; accounts: Account[]; count: number };

// ---------- parsing ----------

/** `dumpsys account`: one "User UserInfo{...}:" section per user, each with "Accounts: N" and N lines. */
export function parseAccounts(dump: string): { accounts: Account[]; count: number } {
  const accounts: Account[] = [];
  const seen = new Set<string>();
  let user = 0;
  let count = 0;
  let inList = false;
  for (const line of dump.split(/\r?\n/)) {
    const u = /^User UserInfo\{(\d+):/.exec(line.trim());
    if (u) {
      user = Number(u[1]);
      inList = false;
      continue;
    }
    const c = /^\s*Accounts:\s*(\d+)\s*$/.exec(line);
    if (c) {
      count += Number(c[1]);
      inList = true;
      continue;
    }
    if (!inList) continue;
    const a = /Account \{name=(.*), type=([^}]*)\}/.exec(line);
    if (!a) {
      inList = false;
      continue;
    }
    const key = `${user}\u0000${a[1]}\u0000${a[2]}`;
    if (!seen.has(key)) {
      seen.add(key);
      accounts.push({ user, name: a[1], type: a[2] });
    }
  }
  return { accounts, count: Math.max(count, accounts.length) };
}

/** `pm list users`: "UserInfo{0:Owner:c13} running". */
export function parseUsers(out: string): UserEntry[] {
  return [...out.matchAll(/UserInfo\{(\d+):([^:}]*):[0-9a-fA-F]+\}/g)].map((m) => ({
    id: Number(m[1]),
    name: m[2],
  }));
}

/**
 * `dpm list-owners` (Android 10+): "User  0: admin=pkg/.Receiver,DeviceOwner,Affiliated" or "no owners".
 * Returns null if the command isn't understood (Android 9), so the caller can fall back.
 */
export function parseListOwners(out: string): Owner[] | null {
  if (/no owners/i.test(out)) return [];
  if (!/\d+ owners?:/i.test(out)) return null;
  const owners: Owner[] = [];
  for (const m of out.matchAll(/User\s+(\d+):\s+admin=([^,\s]+)((?:,\w+)*)/g)) {
    const component = m[2];
    const flags = m[3];
    if (!/DeviceOwner|ProfileOwner/.test(flags)) continue;
    owners.push({
      user: Number(m[1]),
      component,
      packageName: component.split("/")[0],
      kind: flags.includes("DeviceOwner") ? "device" : "profile",
    });
  }
  return owners;
}

/** Fallback for Android 9: the "Device Owner:" block in `dumpsys device_policy`. */
export function parseDevicePolicyDump(dump: string): Owner | null {
  const m = /Device Owner:\s*\r?\n\s*admin=ComponentInfo\{([^}]+)\}/.exec(dump);
  if (!m) return null;
  return { user: 0, component: m[1], packageName: m[1].split("/")[0], kind: "device" };
}

export function parseInfo(props: string): PhoneInfo {
  const [manufacturer = "", model = "", release = "", sdk = "0"] = props
    .split(/\r?\n/)
    .map((s) => s.trim());
  return { manufacturer, model, release, sdk: Number(sdk) || 0 };
}

/** The message of the exception `dpm` printed, without the stack trace. */
export function exceptionMessage(out: string): string {
  const m = /^\s*[\w.$]+(?:Exception|Error):\s*(.+)$/m.exec(out);
  if (m) return m[1].trim();
  return out.trim().split(/\r?\n/)[0] ?? "";
}

// ---------- reading the phone ----------

export async function readInfo(shell: Shell): Promise<PhoneInfo> {
  return parseInfo(
    await shell(
      "getprop ro.product.manufacturer; getprop ro.product.model; " +
        "getprop ro.build.version.release; getprop ro.build.version.sdk",
    ),
  );
}

export async function isInstalled(shell: Shell): Promise<boolean> {
  return /^package:/m.test(await shell(`pm path ${PACKAGE}`));
}

export async function getDeviceOwner(shell: Shell): Promise<Owner | null> {
  const owners = parseListOwners(await shell("dpm list-owners"));
  if (owners) return owners.find((o) => o.kind === "device") ?? null;
  return parseDevicePolicyDump(await shell("dumpsys device_policy"));
}

export async function getAccounts(shell: Shell): Promise<{ accounts: Account[]; count: number }> {
  return parseAccounts(await shell("dumpsys account"));
}

export async function getExtraUsers(shell: Shell): Promise<UserEntry[]> {
  return parseUsers(await shell("pm list users")).filter((u) => u.id !== 0);
}

export async function checkPhone(shell: Shell): Promise<Report> {
  const info = await readInfo(shell);
  const installed = await isInstalled(shell);
  const deviceOwner = await getDeviceOwner(shell);
  const extraUsers = await getExtraUsers(shell);
  const { accounts, count } = await getAccounts(shell);
  return { info, installed, deviceOwner, extraUsers, accounts, accountCount: count };
}

export function isDone(r: Report): boolean {
  return r.deviceOwner?.packageName === PACKAGE;
}

/** What still stands in the way, in the order the user should fix it. Empty means ready. */
export function problems(r: Report): Problem[] {
  const list: Problem[] = [];
  if (r.info.sdk > 0 && r.info.sdk < MIN_SDK) list.push({ kind: "old-android" });
  if (r.deviceOwner && r.deviceOwner.packageName !== PACKAGE) {
    list.push({ kind: "other-owner", owner: r.deviceOwner });
  }
  if (!r.installed) list.push({ kind: "not-installed" });
  if (r.extraUsers.length) list.push({ kind: "users", users: r.extraUsers });
  if (r.accountCount > 0) list.push({ kind: "accounts", accounts: r.accounts, count: r.accountCount });
  return list;
}

// ---------- making Dolce Noia the device owner ----------

export type OwnerResult =
  | { ok: true }
  | {
      ok: false;
      reason: "accounts" | "users" | "already-owned" | "not-installed" | "unknown";
      detail: string;
    };

export function classifyOwnerOutput(out: string): OwnerResult {
  if (/Success: Device owner set/i.test(out)) return { ok: true };
  const detail = exceptionMessage(out);
  if (/accounts/i.test(detail)) return { ok: false, reason: "accounts", detail };
  if (/several users|multiple users|users on the device/i.test(detail)) {
    return { ok: false, reason: "users", detail };
  }
  if (/already (set|has|provisioned)|device owner is already|already a device owner/i.test(detail)) {
    return { ok: false, reason: "already-owned", detail };
  }
  if (/Invalid component|Unknown admin|not installed/i.test(detail)) {
    return { ok: false, reason: "not-installed", detail };
  }
  return { ok: false, reason: "unknown", detail };
}

/**
 * Runs `dpm set-device-owner` and checks the result.
 * Only call this once checkPhone() shows the app is installed: on Android 15, running it for a
 * package that isn't installed leaves a stale admin record, and later attempts then fail with
 * "Not active admin" until the admin is set again (which this handles with one retry).
 */
export async function setDeviceOwner(shell: Shell): Promise<OwnerResult> {
  const cmd = `dpm set-device-owner ${ADMIN}`;
  let out = await shell(cmd);
  if (/Not active admin/i.test(out)) {
    await shell(`dpm set-active-admin ${ADMIN}`);
    out = await shell(cmd);
  }
  const result = classifyOwnerOutput(out);
  if (!result.ok) return result;
  const owner = await getDeviceOwner(shell);
  if (owner?.packageName !== PACKAGE) {
    return { ok: false, reason: "unknown", detail: "The phone said yes, but Dolce Noia isn't listed as the owner." };
  }
  return result;
}

export async function openApp(shell: Shell): Promise<void> {
  await shell(`am start -n ${MAIN_ACTIVITY}`);
}

// ---------- wording ----------

const ACCOUNT_TYPES: [RegExp, string][] = [
  [/^com\.google$/, "Google"],
  [/^com\.google\.android\.gm\./, "Gmail (other email)"],
  [/^com\.osp\.app\.signin$|^com\.samsung\./, "Samsung"],
  [/^com\.xiaomi/, "Xiaomi"],
  [/^com\.whatsapp/, "WhatsApp"],
  [/^org\.telegram/, "Telegram"],
  [/^org\.thoughtcrime\.securesms/, "Signal"],
  [/^com\.facebook/, "Facebook"],
  [/^com\.instagram/, "Instagram"],
  [/^com\.microsoft|^com\.azure/, "Microsoft"],
  [/^com\.skype/, "Skype"],
  [/^com\.dropbox/, "Dropbox"],
  [/^com\.oneplus/, "OnePlus"],
  [/^com\.(heytap|oppo|oplus|coloros)/, "OPPO / realme"],
  [/^com\.(huawei|hihonor)/, "Huawei / Honor"],
  [/^com\.motorola/, "Motorola"],
  [/^com\.amazon/, "Amazon"],
  [/exchange|eas/i, "Work email (Exchange)"],
];

export function accountLabel(type: string): string {
  return ACCOUNT_TYPES.find(([re]) => re.test(type))?.[1] ?? type;
}

/** Hints for the system-created users people don't think of as "users". */
export function userHint(u: UserEntry): string | null {
  const n = u.name.toLowerCase();
  if (u.id === 95 || n.includes("dual")) return "Dual Messenger / Dual apps";
  if (u.id === 150 || n.includes("secure folder") || n.includes("knox")) return "Secure Folder";
  if (u.id === 999 || n.includes("xspace")) return "Dual apps (Xiaomi)";
  if (n.includes("second space")) return "Second space";
  if (n.includes("work")) return "Work profile";
  if (n.includes("guest")) return "Guest";
  if (n.includes("private")) return "Private space";
  return null;
}
