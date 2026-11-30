import assert from "node:assert/strict";
import { test } from "node:test";
import {
  accountLabel,
  classifyOwnerOutput,
  isDone,
  parseAccounts,
  parseDevicePolicyDump,
  parseListOwners,
  parseUsers,
  problems,
  setDeviceOwner,
  userHint,
  type Report,
  type Shell,
} from "../src/phone.ts";

// Real output from an Android 15 emulator, plus account lines in AOSP's format.
const ACCOUNTS_NONE = `User UserInfo{0:Owner:4c13}:
  Accounts: 0

  AccountId, Action_Type, timestamp, UID, TableName, Key
  Accounts History

  Active Sessions: 0

  RegisteredServicesCache: 4 services
    ServiceInfo: AuthenticatorDescription {type=com.google}, ComponentInfo{com.google.android.gms/x}, uid 10143

  Account visibility:
`;

const ACCOUNTS_SOME = `User UserInfo{0:Owner:c13}:
  Accounts: 2
    Account {name=someone@gmail.com, type=com.google}
    Account {name=Someone, type=com.whatsapp}

  Active Sessions: 0

  Account visibility:
    Account {name=someone@gmail.com, type=com.google}
      com.android.vending, 1
User UserInfo{10:Work profile:1030}:
  Accounts: 1
    Account {name=me@work.example, type=com.google}
`;

test("parseAccounts: none", () => {
  assert.deepEqual(parseAccounts(ACCOUNTS_NONE), { accounts: [], count: 0 });
});

test("parseAccounts: several users, ignores the visibility section", () => {
  const r = parseAccounts(ACCOUNTS_SOME);
  assert.equal(r.count, 3);
  assert.deepEqual(r.accounts, [
    { user: 0, name: "someone@gmail.com", type: "com.google" },
    { user: 0, name: "Someone", type: "com.whatsapp" },
    { user: 10, name: "me@work.example", type: "com.google" },
  ]);
});

test("parseAccounts: count without parseable lines still counts", () => {
  assert.equal(parseAccounts("User UserInfo{0:Owner:c13}:\n  Accounts: 1\n  weird line\n").count, 1);
});

test("parseUsers", () => {
  const out = "Users:\n\tUserInfo{0:Owner:4c13} running\n\tUserInfo{10:tester:400}\n\tUserInfo{95:DUAL_APP:2000030}\n";
  const users = parseUsers(out);
  assert.deepEqual(users.map((u) => u.id), [0, 10, 95]);
  assert.equal(userHint(users[2]), "Dual Messenger / Dual apps");
  assert.equal(userHint(users[1]), null);
});

test("parseListOwners", () => {
  assert.deepEqual(parseListOwners("no owners\n"), []);
  const o = parseListOwners("1 owner:\nUser  0: admin=com.dolcenoia.launcher/.AdminReceiver,DeviceOwner,Affiliated\n");
  assert.deepEqual(o, [
    { user: 0, component: "com.dolcenoia.launcher/.AdminReceiver", packageName: "com.dolcenoia.launcher", kind: "device" },
  ]);
  const p = parseListOwners("1 owner:\nUser 10: admin=com.corp.mdm/.Admin,ProfileOwner\n");
  assert.equal(p?.[0].kind, "profile");
  assert.equal(parseListOwners("Unknown command: list-owners"), null);
});

test("parseDevicePolicyDump (Android 9)", () => {
  const dump = "Current Device Policy Manager state:\n  Device Owner: \n    admin=ComponentInfo{com.corp.mdm/com.corp.mdm.Admin}\n    name=\n    package=com.corp.mdm\n";
  assert.equal(parseDevicePolicyDump(dump)?.packageName, "com.corp.mdm");
  assert.equal(parseDevicePolicyDump("Current Device Policy Manager state:\n  Enabled Device Admins"), null);
});

test("classifyOwnerOutput: real Android 15 messages", () => {
  assert.deepEqual(
    classifyOwnerOutput(
      "com.dolcenoia.launcher/.AdminReceiver was already an admin for user 0. No need to set it again.\nSuccess: Device owner set to package com.dolcenoia.launcher/.AdminReceiver\n",
    ),
    { ok: true },
  );
  const users = classifyOwnerOutput(
    "\nException occurred while executing 'set-device-owner':\njava.lang.IllegalStateException: Not allowed to set the device owner because there are already several users on the device.\n\tat x.y(Z.java:1)\n",
  );
  assert.equal(users.ok || users.reason, "users");
  const accounts = classifyOwnerOutput(
    "java.lang.IllegalStateException: Not allowed to set the device owner because there are already some accounts on the device.\n",
  );
  assert.equal(accounts.ok || accounts.reason, "accounts");
  const missing = classifyOwnerOutput(
    "java.lang.IllegalArgumentException: Invalid component ComponentInfo{com.dolcenoia.launcher/com.dolcenoia.launcher.AdminReceiver} for device owner\n",
  );
  assert.equal(missing.ok || missing.reason, "not-installed");
  const owned = classifyOwnerOutput(
    "java.lang.IllegalStateException: Trying to set the device owner (ComponentInfo{a/b}), but device owner (ComponentInfo{c/d}) is already set.\n",
  );
  assert.equal(owned.ok || owned.reason, "already-owned");
});

test("setDeviceOwner retries once after 'Not active admin'", async () => {
  const calls: string[] = [];
  let attempts = 0;
  const shell: Shell = async (cmd) => {
    calls.push(cmd);
    if (cmd.startsWith("dpm set-device-owner")) {
      attempts++;
      return attempts === 1
        ? "java.lang.IllegalArgumentException: Not active admin: ComponentInfo{com.dolcenoia.launcher/com.dolcenoia.launcher.AdminReceiver}\n"
        : "Success: Device owner set to package com.dolcenoia.launcher/.AdminReceiver\n";
    }
    if (cmd === "dpm list-owners") return "1 owner:\nUser  0: admin=com.dolcenoia.launcher/.AdminReceiver,DeviceOwner\n";
    return "Success\n";
  };
  assert.deepEqual(await setDeviceOwner(shell), { ok: true });
  assert.deepEqual(calls, [
    "dpm set-device-owner com.dolcenoia.launcher/.AdminReceiver",
    "dpm set-active-admin com.dolcenoia.launcher/.AdminReceiver",
    "dpm set-device-owner com.dolcenoia.launcher/.AdminReceiver",
    "dpm list-owners",
  ]);
});

test("problems: order and blocking cases", () => {
  const base: Report = {
    info: { manufacturer: "Google", model: "Pixel", release: "15", sdk: 35 },
    installed: true,
    deviceOwner: null,
    extraUsers: [],
    accounts: [],
    accountCount: 0,
  };
  assert.deepEqual(problems(base), []);
  assert.equal(isDone(base), false);
  const messy: Report = {
    ...base,
    info: { ...base.info, sdk: 27 },
    installed: false,
    deviceOwner: { user: 0, component: "c/.d", packageName: "c", kind: "device" },
    extraUsers: [{ id: 10, name: "Guest" }],
    accountCount: 1,
  };
  assert.deepEqual(problems(messy).map((p) => p.kind), ["old-android", "other-owner", "not-installed", "users", "accounts"]);
  assert.equal(
    isDone({ ...base, deviceOwner: { user: 0, component: "com.dolcenoia.launcher/.AdminReceiver", packageName: "com.dolcenoia.launcher", kind: "device" } }),
    true,
  );
});

test("accountLabel", () => {
  assert.equal(accountLabel("com.google"), "Google");
  assert.equal(accountLabel("com.osp.app.signin"), "Samsung");
  assert.equal(accountLabel("com.whatsapp"), "WhatsApp");
  assert.equal(accountLabel("org.example.thing"), "org.example.thing");
});
