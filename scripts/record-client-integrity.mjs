#!/usr/bin/env node
/**
 * 更新/合并客户端 SHA-256 完整性清单（默认 app-integrity.json，或用 --out 指定输出路径）。
 *
 * 单条记录：
 *   node scripts/record-client-integrity.mjs \
 *     --version 2.2.0 --platform windows --channel stable \
 *     --sha256 <64位hex> [--size <bytes>] [--variant <name>] [--out <path>]
 *
 * 也可用 --file 直接计算安装产物 / 客户端可执行文件的 SHA-256：
 *   node scripts/record-client-integrity.mjs --version 2.2.0 --platform android --file CPPlayer-2.2.0-android.apk
 *
 * 合并多个清单片段为单个 app-integrity.json（--merge 可重复传入）：
 *   node scripts/record-client-integrity.mjs --out app-integrity.json --merge existing.json --merge app-integrity-android.json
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
function argAll(name) {
  const values = [];
  for (let i = 0; i < args.length; i += 1) {
    if (args[i] === `--${name}` && i + 1 < args.length) {
      values.push(args[i + 1]);
      i += 1;
    }
  }
  return values;
}

const keyOf = (e) => `${String(e.version).toLowerCase()}|${String(e.platform).toLowerCase()}|${(e.channel ?? "*").toLowerCase()}|${(e.variant ?? "*").toLowerCase()}`;

function readManifest(filePath) {
  const parsed = JSON.parse(fs.readFileSync(filePath, "utf8"));
  if (parsed.schemaVersion !== 1 || !Array.isArray(parsed.entries)) {
    throw new Error(`Unsupported manifest format: ${filePath}`);
  }
  return parsed;
}

function writeManifest(manifestPath, entries) {
  entries.sort((a, b) => keyOf(a).localeCompare(keyOf(b)) || String(a.sha256).localeCompare(String(b.sha256)));
  const manifest = { schemaVersion: 1, entries };
  fs.mkdirSync(path.dirname(manifestPath), { recursive: true });
  const tempPath = `${manifestPath}.tmp`;
  fs.writeFileSync(tempPath, `${JSON.stringify(manifest, null, 2)}\n`, "utf8");
  fs.renameSync(tempPath, manifestPath);
}

const mergeFiles = argAll("merge");
const outArg = arg("out");
const manifestPath = path.resolve(process.cwd(), outArg || "app-integrity.json");

if (mergeFiles.length > 0) {
  const byKey = new Map();
  for (const rawFile of mergeFiles) {
    const filePath = path.resolve(rawFile);
    const part = readManifest(filePath);
    for (const entry of part.entries) {
      byKey.set(keyOf(entry), entry);
    }
  }
  const merged = [...byKey.values()];
  writeManifest(manifestPath, merged);
  console.log(`Merged ${mergeFiles.length} file(s) -> ${manifestPath} (${merged.length} entries)`);
  process.exit(0);
}

const version = (arg("version") ?? "").trim();
const platform = (arg("platform") ?? "").trim().toLowerCase();
const channel = (arg("channel") ?? "stable").trim().toLowerCase();
const sizeArg = arg("size");
const variantArg = (arg("variant") ?? "").trim().toLowerCase();
const shaArg = arg("sha256");
const fileArg = arg("file");

const allowedPlatforms = new Set(["windows", "linux", "macos", "android", "wasm"]);
const allowedChannels = new Set(["stable", "debug"]);

if (!version || !allowedPlatforms.has(platform) || !allowedChannels.has(channel)) {
  console.error("Usage: record-client-integrity.mjs --version <ver> --platform <windows|linux|macos|android|wasm> [--channel stable|debug] [--variant <name>] [--out <path>] (--sha256 <hex> | --file <path>)");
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

let manifest = { schemaVersion: 1, entries: [] };
if (fs.existsSync(manifestPath)) {
  manifest = readManifest(manifestPath);
}

const entry = { version, platform, channel, sha256 };
if (variantArg) entry.variant = variantArg;
if (Number.isFinite(size) && size >= 0) entry.size = size;

const next = manifest.entries.filter((e) => keyOf(e) !== keyOf(entry));
next.push(entry);
writeManifest(manifestPath, next);
console.log(`Recorded ${version} ${platform} ${channel}${variantArg ? ` (${variantArg})` : ""}: ${sha256} -> ${manifestPath}`);
