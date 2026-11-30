import { execFile } from "node:child_process";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import type { IncomingMessage } from "node:http";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { defineConfig, type Plugin } from "vite";

/**
 * Dev-only: lets /?bridge drive the real page against a phone or emulator through the local `adb`,
 * so the flow can be tested without WebUSB. Enabled only with ADB_BRIDGE=1, and only for
 * same-origin requests. Never part of `vite build`.
 */
function adbBridge(): Plugin {
  const adb = process.env.ADB ?? "adb";
  const run = (args: string[]) =>
    new Promise<string>((resolve) =>
      execFile(adb, args, { maxBuffer: 64 << 20 }, (_err, stdout, stderr) => resolve(stdout + stderr)),
    );
  const body = async (req: IncomingMessage) => {
    const chunks: Buffer[] = [];
    for await (const c of req) chunks.push(c as Buffer);
    return Buffer.concat(chunks);
  };
  return {
    name: "adb-bridge",
    apply: "serve",
    configureServer(server) {
      if (process.env.ADB_BRIDGE !== "1") return;
      server.middlewares.use(async (req, res, next) => {
        if (!req.url?.startsWith("/__adb/")) return next();
        const origin = req.headers.origin;
        if (req.method !== "POST" || (origin && new URL(origin).host !== req.headers.host)) {
          res.statusCode = 403;
          return res.end("forbidden");
        }
        if (req.url === "/__adb/shell") {
          return res.end(await run(["shell", (await body(req)).toString("utf8")]));
        }
        if (req.url === "/__adb/install") {
          const dir = await mkdtemp(join(tmpdir(), "dn-apk-"));
          const file = join(dir, "app.apk");
          await writeFile(file, await body(req));
          const out = await run(["install", "-r", file]);
          await rm(dir, { recursive: true, force: true });
          return res.end(out);
        }
        next();
      });
    },
  };
}

export default defineConfig({
  base: "./",
  plugins: [adbBridge()],
  build: { target: "es2022" },
});
