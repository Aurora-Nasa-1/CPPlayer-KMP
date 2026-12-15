#!/usr/bin/env node
/**
 * 更新仓库根目录的 app-integrity.json（云端客户端 SHA-256 清单）。
 *
 * 用法：
 *   node scripts/record-client-integrity.mjs \
 *     --version 2.2.0 --platform windows --channel stable \
 *     --sha256 <64位hex> [--size <bytes>]
 *
 * 也可用 --file 直接计算安装产物 / 客户端可执行文件的 SHA-256：
 *   node scripts/record-client-integrity.mjs --version 2.2.0 --platform android --file CPPlayer-2.2.0-android.apk
 *
 * 桌面端 SHA-256 的权威来源是构建产物自身：
 *   CPPlayer.exe --print-client-sha256
 *   CPPlayer/bin/CPPlayer --print-client-sha256
 * 该值与运行时校验使用同一套算法（见 app/src/.../integrity/ClientFingerprint*.kt）。
 */
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

const args = process.argv.slice(2);
function arg(name) {
  const index = args.indexOf(`--${name}`);
  return index >= 0 ? args[index + 1] : undefined;
}

const version = (arg("version") ?? "").trim();
const platform = (arg("platform") ?? "").trim().toLowerCase();
const channel = (arg("channel") ?? "stable").trim().toLowerCase();
const sizeArg = arg("size");
const shaArg = arg("sha256");
const fileArg = arg("file");

const allowedPlatforms = new Set(["windows", "linux", "macos", "android", "wasm"]);
const allowedChannels = new Set(["stable", "debug"]);

if (!version || !allowedPlatforms.has(platform) || !allowedChannels.has(channel)) {
  console.error("Usage: record-client-integrity.mjs --version <ver> --platform <windows|linux|macos|android|wasm> [--channel stable|debug] (--sha256 <hex> | --file <path>)");
  process.exit(1);
}

let sha256 = (shaArg ?? "").trim().toLowerCase();
let size = sizeArg != null ? Number(sizeArg) : undefined;
if (!sha256 && fileArg) {
  const filePath = path.resolve(fileArg);
  const hash = crypto.createHash("sha256");
  const stream = fs.createReadStream(filePath);
  for await (const chunk of stream) hash.update(chunk);
  sha256 = hash.digest("hex");
  size = fs.statSync(filePath).size;
}
if (!/^[0-9a-f]{64}$/.test(sha256)) {
  console.error("Invalid or missing sha256 (must be 64 hex chars).");
  process.exit(1);
}

const manifestPath = path.resolve(process.cwd(), "app-integrity.json");
let manifest = { schemaVersion: 1, entries: [] };
if (fs.existsSync(manifestPath)) {
  manifest = JSON.parse(fs.readFileSync(manifestPath, "utf8"));
  if (manifest.schemaVersion !== 1 || !Array.isArray(manifest.entries)) {
    console.error("Unsupported app-integrity.json format.");
    process.exit(1);
  }
}

const entry = { version, platform, channel, sha256 };
if (Number.isFinite(size) && size >= 0) entry.size = size;

const keyOf = (e) => `${String(e.version).toLowerCase()}|${String(e.platform).toLowerCase()}|${(e.channel ?? "*").toLowerCase()}`;
const next = manifest.entries.filter((e) => keyOf(e) !== keyOf(entry));
next.push(entry);
next.sort((a, b) => keyOf(a).localeCompare(keyOf(b)) || String(a.sha256).localeCompare(String(b.sha256)));
manifest.entries = next;

const tempPath = `${manifestPath}.tmp`;
fs.writeFileSync(tempPath, `${JSON.stringify(manifest, null, 2)}\n`, "utf8");
fs.renameSync(tempPath, manifestPath);
console.log(`Recorded ${version} ${platform} ${channel}: ${sha256}`);
