#!/usr/bin/env node
/**
 * CPPlayer 云控配置校验、RSA-SHA256 签名与测试工具（零外部依赖）。
 *
 * 用法：
 *   node scripts/remote-config-tool.mjs --keygen <private.pem>
 *   node scripts/remote-config-tool.mjs --public-key <private.pem>
 *   node scripts/remote-config-tool.mjs --validate
 *   node scripts/remote-config-tool.mjs --sign [--key-file <pem>] [--out remote-config/v1/config.json]
 *   node scripts/remote-config-tool.mjs --verify --pub-b64 <base64_x509>
 *   node scripts/remote-config-tool.mjs --hash-id <installId_or_uid> [--salt <whitelistSalt>]
 */

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const ROOT = process.cwd();
const DEFAULT_SOURCE = path.join(ROOT, "remote-config", "v1", "source.json");
const DEFAULT_OUT = path.join(ROOT, "remote-config", "v1", "config.json");
const FEATURE_FLAGS_KT = path.join(
  ROOT,
  "core",
  "src",
  "commonMain",
  "kotlin",
  "cp",
  "player",
  "core",
  "flags",
  "FeatureFlags.kt",
);

const ISO_UTC_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?(?:\.\d+)?Z$/;
const SEMVER_RE = /^(?:debug-v|v)?\d+(?:\.\d+){0,2}(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$/;
const FLAG_KEY_RE = /^ff\.[a-z0-9_]+\.[a-z0-9_]+$/;

function parseArgs(argv) {
  const args = new Map();
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i];
    if (!token.startsWith("--")) continue;
    const next = argv[i + 1];
    if (next && !next.startsWith("--")) {
      args.set(token, next);
      i++;
    } else {
      args.set(token, true);
    }
  }
  return args;
}

function readRetiredFlagKeys() {
  if (!fs.existsSync(FEATURE_FLAGS_KT)) return new Set();
  const src = fs.readFileSync(FEATURE_FLAGS_KT, "utf8");
  const match = src.match(/RETIRED_FLAG_KEYS[^=]*=\s*setOf\(([^)]*)\)/s);
  if (!match) return new Set();
  const keys = new Set();
  for (const m of match[1].matchAll(/"([^"]+)"/g)) {
    keys.add(m[1]);
  }
  return keys;
}

function validateRollout(rollout, label, errors) {
  if (!rollout || typeof rollout !== "object") return;
  if (rollout.bucketBy && !["install_id", "account_uid"].includes(rollout.bucketBy)) {
    errors.push(`${label}: invalid bucketBy '${rollout.bucketBy}'`);
  }
  if (Array.isArray(rollout.stages) && rollout.stages.length > 0) {
    let prevStart = -1;
    let prevEnd = -1;
    for (let i = 0; i < rollout.stages.length; i++) {
      const stage = rollout.stages[i];
      if (!stage.startAt || !ISO_UTC_RE.test(stage.startAt)) {
        errors.push(`${label}.stages[${i}]: startAt must be ISO-8601 UTC (e.g. 2026-12-08T00:00:00Z)`);
      } else {
        const ts = Date.parse(stage.startAt);
        if (Number.isNaN(ts)) errors.push(`${label}.stages[${i}]: unparseable startAt`);
        else if (ts <= prevStart) errors.push(`${label}.stages[${i}]: startAt must be strictly ascending`);
        prevStart = ts;
      }
      const s = stage.bucketStart ?? 0;
      const e = stage.bucketEnd ?? 10000;
      if (s < 0 || e > 10000 || s > e) {
        errors.push(`${label}.stages[${i}]: bucket range [${s}, ${e}) out of 0..10000`);
      }
      if (e < prevEnd) {
        errors.push(`${label}.stages[${i}]: stage bucketEnd (${e}) shrinks vs previous (${prevEnd})`);
      }
      prevEnd = e;
    }
  } else {
    const s = rollout.bucketStart ?? 0;
    const e = rollout.bucketEnd ?? 10000;
    if (s < 0 || e > 10000 || s > e) {
      errors.push(`${label}: bucket range [${s}, ${e}) out of 0..10000`);
    }
  }
}

function validateMatch(match, label, errors) {
  if (!match || typeof match !== "object") return;
  if (match.minAppVersion && !SEMVER_RE.test(match.minAppVersion)) {
    errors.push(`${label}: invalid minAppVersion '${match.minAppVersion}'`);
  }
  if (match.maxAppVersionExclusive && !SEMVER_RE.test(match.maxAppVersionExclusive)) {
    errors.push(`${label}: invalid maxAppVersionExclusive '${match.maxAppVersionExclusive}'`);
  }
  for (const listName of ["hashedIds", "excludedHashedIds"]) {
    if (Array.isArray(match[listName])) {
      for (const h of match[listName]) {
        if (typeof h !== "string" || !/^[0-9a-fA-F]{64}$/.test(h)) {
          errors.push(`${label}.${listName}: '${h}' must be 64-char SHA-256 hex`);
        }
      }
    }
  }
}

function validateDocument(doc) {
  const errors = [];
  const retired = readRetiredFlagKeys();

  if (doc.schemaVersion !== 1) errors.push(`schemaVersion must be 1, got ${doc.schemaVersion}`);
  if (!Number.isInteger(doc.revision) || doc.revision < 1) {
    errors.push(`revision must be positive integer, got ${doc.revision}`);
  }
  if (doc.publishedAt && !ISO_UTC_RE.test(doc.publishedAt)) {
    errors.push(`publishedAt must be ISO-8601 UTC`);
  }
  const ttl = doc.ttlSeconds ?? 21600;
  if (typeof ttl !== "number" || ttl < 60 || ttl > 86400) {
    errors.push(`ttlSeconds must be in 60..86400, got ${ttl}`);
  }

  for (const ks of doc.killSwitches ?? []) {
    if (!ks.id) errors.push("killSwitch missing id");
    if (!FLAG_KEY_RE.test(ks.flagKey ?? "")) errors.push(`killSwitch '${ks.id}' invalid flagKey '${ks.flagKey}'`);
    if (retired.has(ks.flagKey)) errors.push(`killSwitch '${ks.id}' references retired flag '${ks.flagKey}'`);
    validateMatch(ks.match, `killSwitch.${ks.id}`, errors);
  }

  for (const [key, policy] of Object.entries(doc.features ?? {})) {
    if (!FLAG_KEY_RE.test(key)) errors.push(`feature key '${key}' does not match ff.<domain>.<name>`);
    if (retired.has(key)) errors.push(`feature key '${key}' is retired in FeatureFlags.kt`);
    for (const rule of policy.rules ?? []) {
      if (!rule.id) errors.push(`feature '${key}' rule missing id`);
      if (typeof rule.value !== "boolean") errors.push(`feature '${key}'.${rule.id} value must be boolean`);
      validateMatch(rule.match, `feature.${key}.${rule.id}`, errors);
      validateRollout(rule.rollout, `feature.${key}.${rule.id}.rollout`, errors);
    }
  }

  if (doc.appUpdateRollout) {
    validateMatch(doc.appUpdateRollout.match, "appUpdateRollout", errors);
    validateRollout(doc.appUpdateRollout.rollout, "appUpdateRollout.rollout", errors);
  }

  if (errors.length > 0) {
    throw new Error(`Remote config validation failed:\n- ${errors.join("\n- ")}`);
  }
}

function loadPrivateKeyPem(args) {
  const keyFile = args.get("--key-file");
  if (typeof keyFile === "string") {
    return fs.readFileSync(keyFile, "utf8");
  }
  const envPem = process.env.REMOTE_CONFIG_PRIVATE_KEY;
  if (envPem && envPem.trim()) return envPem.trim();
  const envB64 = process.env.REMOTE_CONFIG_PRIVATE_KEY_B64;
  if (envB64 && envB64.trim()) {
    return Buffer.from(envB64.trim(), "base64").toString("utf8");
  }
  return null;
}

function main() {
  const args = parseArgs(process.argv.slice(2));

  const keygenPath = args.get("--keygen");
  if (typeof keygenPath === "string") {
    const resolved = path.resolve(keygenPath);
    fs.mkdirSync(path.dirname(resolved), { recursive: true });
    const { privateKey } = crypto.generateKeyPairSync("rsa", { modulusLength: 3072 });
    fs.writeFileSync(resolved, privateKey.export({ type: "pkcs8", format: "pem" }), {
      flag: "wx",
      mode: 0o600,
    });
    console.log(`Generated RSA-3072 private key: ${resolved}`);
    return;
  }

  const pubFromPath = args.get("--public-key");
  if (typeof pubFromPath === "string") {
    const priv = crypto.createPrivateKey(fs.readFileSync(path.resolve(pubFromPath), "utf8"));
    console.log(crypto.createPublicKey(priv).export({ type: "spki", format: "der" }).toString("base64"));
    return;
  }

  const hashTarget = args.get("--hash-id");
  if (typeof hashTarget === "string") {
    const salt = typeof args.get("--salt") === "string" ? args.get("--salt") : "";
    const input = salt ? `${hashTarget}:${salt}` : hashTarget;
    console.log(crypto.createHash("sha256").update(input, "utf8").digest("hex"));
    return;
  }

  const sourcePath = typeof args.get("--source") === "string" ? args.get("--source") : DEFAULT_SOURCE;
  const outPath = typeof args.get("--out") === "string" ? args.get("--out") : DEFAULT_OUT;
  const rawSource = fs.readFileSync(sourcePath, "utf8");
  const doc = JSON.parse(rawSource);
  validateDocument(doc);
  console.log(`Validated ${sourcePath} (revision=${doc.revision})`);

  if (args.has("--sign")) {
    const canonicalPayload = JSON.stringify(doc);
    const pem = loadPrivateKeyPem(args);
    let signature = null;
    if (pem) {
      const signer = crypto.createSign("RSA-SHA256");
      signer.update(canonicalPayload, "utf8");
      signer.end();
      signature = signer.sign(pem, "base64");
    } else if (args.has("--require-key")) {
      throw new Error("Missing private key (REMOTE_CONFIG_PRIVATE_KEY or --key-file)");
    } else {
      console.warn("Warning: no private key provided; emitting unsigned envelope.");
    }
    const envelope = {
      schemaVersion: 1,
      payload: canonicalPayload,
      signature,
      keyId: typeof args.get("--key-id") === "string" ? args.get("--key-id") : "rsa-v1",
    };
    fs.mkdirSync(path.dirname(outPath), { recursive: true });
    fs.writeFileSync(outPath, `${JSON.stringify(envelope, null, 2)}\n`, "utf8");
    console.log(`Wrote ${outPath} (signed=${Boolean(signature)})`);
  }

  if (args.has("--verify")) {
    const envRaw = fs.readFileSync(outPath, "utf8");
    const envelope = JSON.parse(envRaw);
    const pubB64 = typeof args.get("--pub-b64") === "string"
      ? args.get("--pub-b64")
      : process.env.REMOTE_CONFIG_PUBLIC_KEY;
    if (!pubB64) throw new Error("Missing --pub-b64 or REMOTE_CONFIG_PUBLIC_KEY");
    const pubDer = Buffer.from(pubB64.trim(), "base64");
    const pubKey = crypto.createPublicKey({ key: pubDer, format: "der", type: "spki" });
    const verifier = crypto.createVerify("RSA-SHA256");
    verifier.update(envelope.payload, "utf8");
    verifier.end();
    const ok = verifier.verify(pubKey, Buffer.from(envelope.signature, "base64"));
    if (!ok) throw new Error(`Signature verification failed for ${outPath}`);
    console.log(`Verified signature of ${outPath}`);
  }
}

main();
