// Runs the page's phone logic against a real phone or emulator through the local adb.
// Skipped unless ADB points at an adb binary:  ADB=/path/to/adb npm test
import assert from "node:assert/strict";
import { execFile } from "node:child_process";
import { test } from "node:test";
import { checkPhone, isDone, problems, setDeviceOwner, type Shell } from "../src/phone.ts";

const adb = process.env.ADB;
const shell: Shell = (cmd) =>
  new Promise((resolve) => execFile(adb!, ["shell", cmd], (_e, out, err) => resolve(out + err)));

test("checks the phone and makes Dolce Noia the device owner", { skip: !adb && "set ADB to run" }, async () => {
  const before = await checkPhone(shell);
  console.log("before:", JSON.stringify(before));
  assert.ok(before.info.sdk >= 28, "Android version read");
  if (!isDone(before)) {
    assert.deepEqual(problems(before), [], "phone should be ready (app installed, no accounts, one user)");
    assert.deepEqual(await setDeviceOwner(shell), { ok: true });
  }
  const after = await checkPhone(shell);
  console.log("after:", JSON.stringify(after.deviceOwner));
  assert.ok(isDone(after));
});
