#!/usr/bin/env node
/**
 * One-click local publisher for CPPlayer plugin releases.
 *
 * It packages a provider directory (or accepts pre-built ZIPs), updates the catalog
 * repository's v2/index.json and the legacy index.json projection, then optionally
 * uploads GitHub release assets and commits/pushes the catalog.
 *
 * Usage:
 *   node scripts/publish-plugin.mjs --config <publish.json>
 *   node scripts/publish-plugin.mjs --plugin <dir> --catalog <dir> --version 1.2.3 \
 *     --changelog "..." --artifact windows,x64,native,dist/win.zip [--upload] [--push]
 *
 * The config file is the recommended one-click path. All paths in it are relative to
 * the config file. CLI flags override config values.
 */
import { createHash } from "node:crypto";
import { spawnSync } from "node:child_process";
import {
  copyFileSync,
  existsSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  rmSync,
  statSync,
  writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { basename, dirname, isAbsolute, join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { inflateRawSync } from "node:zlib";
import { packDirectory } from "../provider-contract/pack.mjs";

const REPO_ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const SEMVER = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$/;
const ID_PATTERN = /^[a-z0-9][a-z0-9._-]{0,127}$/;
const PLATFORMS = new Set(["any", "windows", "linux", "macos", "android", "web"]);
const ARCHES = new Set(["any", "x64", "arm64", "armv7", "x86", "wasm32"]);
const RUNTIMES = new Set(["js", "script", "native", "jni", "rhino-js"]);
const CHANNELS = new Set(["stable", "beta", "nightly"]);
const STATUSES = new Set(["active", "deprecated"]);
const V1_PLATFORMS = new Set(["any", "windows", "linux", "macos", "android"]);
const V1_ARCHES = new Set(["any", "x64", "arm64", "armv7"]);

class PublishError extends Error {
  constructor(message) {
    super(message);
    this.name = "PublishError";
  }
}

function fail(message) {
  throw new PublishError(message);
}

function log(message) {
  console.log(`[publish-plugin] ${message}`);
}

function readJson(file) {
  return JSON.parse(readFileSync(file, "utf8"));
}

function writeJson(file, value) {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`, "utf8");
}

function sha256(file) {
  return createHash("sha256").update(readFileSync(file)).digest("hex");
}

function parseArgs(argv) {
  const flags = { _: [] };
  for (let index = 0; index < argv.length; index++) {
    const arg = argv[index];
    if (!arg.startsWith("-")) {
      flags._.push(arg);
      continue;
    }
    const [name, inline] = arg.split("=", 2);
    const key = name.replace(/^--?/, "");
    if (["help", "upload", "commit", "push", "dry-run", "json", "set-version", "skip-v1", "skip-v2", "replace", "allow-empty-changelog", "include-sha256"].includes(key)) {
      flags[key] = true;
      continue;
    }
    const value = inline ?? argv[++index];
    if (value === undefined || value.startsWith("--")) fail(`${name} requires a value`);
    if (key === "artifact") {
      flags.artifact = flags.artifact ?? [];
      flags.artifact.push(value);
    } else {
      flags[key] = value;
    }
  }
  return flags;
}

function printHelp() {
  console.log(`Usage: node scripts/publish-plugin.mjs --config <publish.json> [options]

Options:
  --plugin <dir>              Plugin source directory (contains manifest.json)
  --catalog <dir>             Catalog repository (contains index.json / v2/index.json)
  --version <semver>          Release version (defaults to manifest.version)
  --changelog <text>          User-facing changelog (or @file)
  --channel stable|beta|nightly
  --status active|deprecated
  --publisher <id>            Stable publisher namespace
  --repository-id <id>        v2 repository id
  --release-repo owner/repo   GitHub repo that hosts release assets
  --tag v<version>            Release tag (default v<version>)
  --icon <https-url>          Plugin icon HTTPS URL for the catalog
  --artifact <spec>           platform,arch,runtime,path[,asset[,priority]]
  --set-version               Write --version into the source manifest before packing
  --version-code <int>        Lyrics versionCode when --set-version is used
  --upload                    Create/upload GitHub release assets with gh
  --commit                    Commit catalog changes
  --push                      Commit and push catalog changes
  --skip-v1 / --skip-v2       Skip one catalog format
  --dry-run                   Do everything except write/upload/commit
  --json                      Print a machine-readable summary

Config example:
{
  "plugin": ".",
  "catalog": "E:/project/CPPlayer-Plugins-KMP",
  "publisher": "aurora-nasa-1",
  "repositoryId": "io.github.aurora-nasa-1.cp-player",
  "repositoryName": "CPPlayer Official Plugins",
  "releaseRepo": "Aurora-Nasa-1/kugouMusic-api-cpplayer",
  "tag": "v{version}",
  "artifacts": [
    { "platform": "windows", "arch": "x64", "runtime": "native",
      "path": "dist/kugou-music-rs-windows-x86_64.zip" }
  ]
}
`);
}

function parseArtifactSpec(value) {
  const [platform, arch, runtime, path, asset, priority] = value.split(",");
  if (!platform || !arch || !runtime || !path) {
    fail("--artifact must be platform,arch,runtime,path[,asset[,priority]]");
  }
  return {
    platform,
    arch,
    runtime,
    path,
    asset,
    priority: priority ? Number(priority) : undefined,
  };
}

function findCommand(candidates) {
  for (const candidate of candidates) {
    if (!candidate) continue;
    const probe = spawnSync(candidate, ["--version"], { stdio: "ignore", windowsHide: true });
    if (!probe.error && probe.status === 0) return candidate;
  }
  return null;
}

function findEocd(buffer) {
  for (let offset = buffer.length - 22; offset >= Math.max(0, buffer.length - 65557); offset--) {
    if (buffer.readUInt32LE(offset) === 0x06054b50) return offset;
  }
  fail("Not a ZIP file");
}

function readZipManifest(zipPath) {
  const buffer = readFileSync(zipPath);
  const eocd = findEocd(buffer);
  const count = buffer.readUInt16LE(eocd + 10);
  let offset = buffer.readUInt32LE(eocd + 16);
  for (let index = 0; index < count; index++) {
    if (buffer.readUInt32LE(offset) !== 0x02014b50) fail("Invalid ZIP central directory");
    const method = buffer.readUInt16LE(offset + 10);
    const compressedSize = buffer.readUInt32LE(offset + 20);
    const nameLength = buffer.readUInt16LE(offset + 28);
    const extraLength = buffer.readUInt16LE(offset + 30);
    const commentLength = buffer.readUInt16LE(offset + 32);
    const localOffset = buffer.readUInt32LE(offset + 42);
    const name = buffer.toString("utf8", offset + 46, offset + 46 + nameLength);
    if (name === "manifest.json") {
      if (buffer.readUInt32LE(localOffset) !== 0x04034b50) fail("Invalid ZIP local header");
      const localNameLength = buffer.readUInt16LE(localOffset + 26);
      const localExtraLength = buffer.readUInt16LE(localOffset + 28);
      const dataStart = localOffset + 30 + localNameLength + localExtraLength;
      const data = buffer.subarray(dataStart, dataStart + compressedSize);
      const text = method === 0 ? data.toString("utf8") : inflateRawSync(data).toString("utf8");
      try {
        return JSON.parse(text);
      } catch {
        fail("ZIP manifest.json is not valid JSON");
      }
    }
    offset += 46 + nameLength + extraLength + commentLength;
  }
  fail("ZIP has no root manifest.json");
}

function resolveInput(value, base) {
  const path = isAbsolute(value) ? value : resolve(base, value);
  if (!existsSync(path)) fail(`Path does not exist: ${path}`);
  return path;
}

function slug(value) {
  return String(value ?? "")
    .toLowerCase()
    .replace(/[^a-z0-9._-]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 128) || "unknown";
}

function nowIso() {
  return new Date().toISOString().replace(/\.\d{3}Z$/, "Z");
}

function requireHttps(value, label) {
  let url;
  try {
    url = new URL(value);
  } catch {
    fail(`${label} is not a valid URL: ${value}`);
  }
  if (url.protocol !== "https:" || !url.hostname || url.username || url.password || url.hash) {
    fail(`${label} must be an HTTPS URL without credentials or a fragment: ${value}`);
  }
  return url.toString();
}

function readChangelog(value) {
  if (value?.startsWith("@")) {
    const file = resolve(process.cwd(), value.slice(1));
    if (!existsSync(file)) fail(`Changelog file does not exist: ${file}`);
    return readFileSync(file, "utf8").trim();
  }
  return String(value ?? "").trim();
}

function nativeExportsFor(spec, kind) {
  if (kind === "lyrics" || spec.runtime === "rhino-js") return [];
  if (!["native", "jni"].includes(spec.runtime)) return [];
  if (Array.isArray(spec.nativeExports) && spec.nativeExports.length > 0) {
    return spec.nativeExports;
  }
  return spec.platform === "android" ? ["jni"] : ["jni", "c-abi-v1"];
}

function v1Compatible(spec, kind) {
  if (!V1_PLATFORMS.has(spec.platform) || !V1_ARCHES.has(spec.arch)) return false;
  if (kind === "lyrics") return spec.runtime === "rhino-js";
  return ["js", "script", "native", "jni"].includes(spec.runtime);
}

function validateArtifactSpec(spec, kind) {
  if (!PLATFORMS.has(spec.platform)) fail(`Unknown platform: ${spec.platform}`);
  if (!ARCHES.has(spec.arch)) fail(`Unknown architecture: ${spec.arch}`);
  if (!RUNTIMES.has(spec.runtime)) fail(`Unknown runtime: ${spec.runtime}`);
  if (kind === "lyrics" && spec.runtime !== "rhino-js") {
    fail("Lyrics artifacts must use runtime=rhino-js");
  }
  if (kind === "provider" && spec.runtime === "rhino-js") {
    fail("rhino-js is only valid for lyrics plugins");
  }
  if (["native", "jni"].includes(spec.runtime)) {
    if (spec.platform === "any" || spec.arch === "any") {
      fail("Native artifacts need an exact platform and architecture");
    }
    const exports = nativeExportsFor(spec, kind);
    if (exports.length === 0) fail("Native artifacts need nativeExports");
    for (const value of exports) {
      if (!["jni", "c-abi-v1"].includes(value)) fail(`Unknown native export: ${value}`);
    }
  }
  if (!Number.isInteger(spec.priority ?? 0) || (spec.priority ?? 0) < 0 || (spec.priority ?? 0) > 1000) {
    fail("Artifact priority must be an integer in 0..1000");
  }
}

function findGitRemoteRepo(catalogDir) {
  const result = spawnSync("git", ["-C", catalogDir, "remote", "get-url", "origin"], {
    encoding: "utf8",
    windowsHide: true,
  });
  if (result.status !== 0) return null;
  const match = result.stdout.trim().match(/github\.com[:/]([^/]+)\/(.+?)(?:\.git)?$/i);
  return match ? `${match[1]}/${match[2]}` : null;
}

function buildArtifactUrl(spec, options) {
  if (spec.url) return requireHttps(spec.url, "artifact.url");
  const template = options.urlTemplate;
  if (template) {
    return requireHttps(
      template
        .replaceAll("{repo}", options.releaseRepo ?? "")
        .replaceAll("{tag}", options.tag)
        .replaceAll("{asset}", spec.asset),
      "artifact URL",
    );
  }
  if (!options.releaseRepo) {
    fail(`No URL for ${spec.platform}/${spec.arch}; set artifact.url, urlTemplate, or releaseRepo`);
  }
  return requireHttps(
    `https://github.com/${options.releaseRepo}/releases/download/${options.tag}/${spec.asset}`,
    "artifact URL",
  );
}

function validateV2(catalog) {
  if (catalog.schemaVersion !== 2) fail("v2 catalog schemaVersion must be 2");
  if (!ID_PATTERN.test(catalog.repository?.id ?? "")) fail("Invalid v2 repository id");
  if (!catalog.repository?.name?.trim()) fail("Invalid v2 repository name");
  if (!Array.isArray(catalog.plugins)) fail("v2 plugins must be an array");
  const keys = new Set();
  for (const plugin of catalog.plugins) {
    const key = `${plugin.kind}:${plugin.id}`;
    if (keys.has(key)) fail(`Duplicate v2 plugin ${key}`);
    keys.add(key);
    if (!ID_PATTERN.test(plugin.id)) fail(`Invalid v2 plugin id: ${plugin.id}`);
    if (!ID_PATTERN.test(plugin.publisher)) fail(`Invalid v2 publisher: ${plugin.publisher}`);
    if (!["provider", "lyrics"].includes(plugin.kind)) fail(`Invalid v2 kind: ${plugin.kind}`);
    if (!plugin.name?.trim()) fail(`Invalid v2 plugin name: ${key}`);
    if (plugin.icon !== undefined) requireHttps(plugin.icon, "plugin.icon");
    if (plugin.supportUrl !== undefined) requireHttps(plugin.supportUrl, "plugin.supportUrl");
    if (!Array.isArray(plugin.releases) || plugin.releases.length === 0) {
      fail(`v2 plugin ${key} has no releases`);
    }
    const versions = new Set();
    for (const release of plugin.releases) {
      if (!SEMVER.test(release.version)) fail(`Invalid v2 version ${key} ${release.version}`);
      if (versions.has(release.version)) fail(`Duplicate v2 release ${key} ${release.version}`);
      versions.add(release.version);
      if (!CHANNELS.has(release.channel)) fail(`Invalid channel for ${key} ${release.version}`);
      if (!["active", "deprecated", "yanked", "revoked"].includes(release.status)) {
        fail(`Invalid status for ${key} ${release.version}`);
      }
      if (!Array.isArray(release.artifacts) || release.artifacts.length === 0) {
        fail(`v2 release ${key} ${release.version} has no artifacts`);
      }
      const targets = new Set();
      for (const artifact of release.artifacts) {
        if (!PLATFORMS.has(artifact.target?.platform) || !ARCHES.has(artifact.target?.arch)) {
          fail(`Invalid target for ${key} ${release.version}`);
        }
        if (!RUNTIMES.has(artifact.runtime)) fail(`Invalid runtime for ${key} ${release.version}`);
        if (["native", "jni"].includes(artifact.runtime) && artifact.nativeExports.length === 0) {
          fail(`Native artifact without nativeExports for ${key} ${release.version}`);
        }
        const target = `${artifact.target.platform}/${artifact.target.arch}/${artifact.priority}`;
        if (targets.has(target)) fail(`Duplicate target/priority for ${key} ${release.version}: ${target}`);
        targets.add(target);
        requireHttps(artifact.url, "artifact.url");
        if (artifact.sha256 && !/^[0-9a-f]{64}$/.test(artifact.sha256)) {
          fail(`Invalid SHA-256 for ${key} ${release.version}`);
        }
      }
    }
  }
}

function validateV1(catalog) {
  if (catalog.schemaVersion !== 1) fail("v1 catalog schemaVersion must be 1");
  if (!catalog.name?.trim()) fail("Invalid v1 catalog name");
  if (!Array.isArray(catalog.plugins)) fail("v1 plugins must be an array");
  const keys = new Set();
  for (const plugin of catalog.plugins) {
    const key = `${plugin.kind}:${plugin.id}`;
    if (keys.has(key)) fail(`Duplicate v1 plugin ${key}`);
    keys.add(key);
    if (!["provider", "lyrics"].includes(plugin.kind)) fail(`Invalid v1 kind: ${plugin.kind}`);
    if (!ID_PATTERN.test(plugin.id)) fail(`Invalid v1 plugin id: ${plugin.id}`);
    if (!plugin.name?.trim()) fail(`Invalid v1 plugin name: ${key}`);
    if (plugin.icon !== undefined) requireHttps(plugin.icon, "plugin.icon");
    if (plugin.supportUrl !== undefined) requireHttps(plugin.supportUrl, "plugin.supportUrl");
    if (!SEMVER.test(plugin.version)) fail(`Invalid v1 version: ${key} ${plugin.version}`);
    if (plugin.apiVersion !== undefined && (!Number.isInteger(plugin.apiVersion) || plugin.apiVersion <= 0)) {
      fail(`Invalid v1 apiVersion: ${key}`);
    }
    if (plugin.minHostApiVersion !== undefined &&
      (!Number.isInteger(plugin.minHostApiVersion) || plugin.minHostApiVersion <= 0)) {
      fail(`Invalid v1 minHostApiVersion: ${key}`);
    }
    if (plugin.kind === "lyrics" && (!Number.isInteger(plugin.versionCode) || plugin.versionCode <= 0)) {
      fail(`Lyrics v1 plugin needs versionCode: ${key}`);
    }
    if (!Array.isArray(plugin.artifacts) || plugin.artifacts.length === 0) {
      fail(`v1 plugin ${key} has no artifacts`);
    }
    const targets = new Set();
    for (const artifact of plugin.artifacts) {
      if (!V1_PLATFORMS.has(artifact.platform) || !V1_ARCHES.has(artifact.arch ?? "any")) {
        fail(`Invalid v1 target for ${key}`);
      }
      const runtime = artifact.runtime;
      const allowed = plugin.kind === "lyrics" ? ["rhino-js"] : ["js", "script", "native", "jni"];
      if (!allowed.includes(runtime)) fail(`Invalid v1 runtime for ${key}: ${runtime}`);
      if (["native", "jni"].includes(runtime) && (artifact.platform === "any" || (artifact.arch ?? "any") === "any")) {
        fail(`Native v1 artifact needs an exact target for ${key}`);
      }
      const target = `${artifact.platform}/${artifact.arch ?? "any"}`;
      if (targets.has(target)) fail(`Duplicate v1 target for ${key}: ${target}`);
      targets.add(target);
      requireHttps(artifact.url, "artifact.url");
      if (!/^[0-9a-f]{64}$/.test(artifact.sha256 ?? "")) fail(`Invalid v1 SHA-256 for ${key}`);
      if (!Number.isInteger(artifact.bytes) || artifact.bytes <= 0) fail(`Invalid v1 byte size for ${key}`);
    }
  }
}

function run(command, args, options = {}) {
  log(`$ ${command} ${args.join(" ")}`);
  const result = spawnSync(command, args, {
    stdio: "inherit",
    windowsHide: true,
    ...options,
  });
  if (result.error) fail(`${command} failed: ${result.error.message}`);
  if (result.status !== 0) fail(`${command} exited with ${result.status}`);
}

function main() {
  const flags = parseArgs(process.argv.slice(2));
  if (flags.help) {
    printHelp();
    return;
  }

  const configPath = flags.config ? resolve(process.cwd(), flags.config) : null;
  if (configPath && !existsSync(configPath)) fail(`Config not found: ${configPath}`);
  const config = configPath ? readJson(configPath) : {};
  const configDir = configPath ? dirname(configPath) : process.cwd();

  const pluginDir = resolveInput(flags.plugin ?? config.plugin ?? ".", configDir);
  const catalogDir = resolveInput(flags.catalog ?? config.catalog ?? "", configDir);
  const kind = flags.kind ?? config.kind ?? "provider";
  if (!["provider", "lyrics"].includes(kind)) fail(`Unknown plugin kind: ${kind}`);

  const manifestPath = join(pluginDir, "manifest.json");
  let manifest = existsSync(manifestPath) ? readJson(manifestPath) : null;
  const version = flags.version ?? config.version
    ?? (kind === "lyrics" ? manifest?.versionName : manifest?.version);
  if (!version || !SEMVER.test(version)) fail(`Invalid or missing version: ${version}`);

  if (flags["set-version"]) {
    if (!manifest) fail("--set-version needs a source manifest.json");
    if (kind === "lyrics") {
      manifest.versionName = version;
      if (flags["version-code"] !== undefined) {
        const code = Number(flags["version-code"]);
        if (!Number.isInteger(code) || code <= 0) fail("--version-code must be a positive integer");
        manifest.versionCode = code;
      }
    } else {
      manifest.version = version;
    }
    if (!flags["dry-run"]) {
      writeJson(manifestPath, manifest);
      log(`Updated ${manifestPath}`);
    }
  }

  const changelog = readChangelog(flags.changelog ?? config.changelog);
  if (!changelog && !flags["allow-empty-changelog"]) {
    fail("A changelog is required (or pass --allow-empty-changelog)");
  }
  const channel = flags.channel ?? config.channel ?? "stable";
  if (!CHANNELS.has(channel)) fail(`Unknown channel: ${channel}`);
  const status = flags.status ?? config.status ?? "active";
  if (!STATUSES.has(status)) fail(`Unknown release status: ${status}`);
  const includeSha256 = Boolean(flags["include-sha256"] ?? config.includeSha256);

  const specs = (flags.artifact?.map(parseArtifactSpec) ?? config.artifacts ?? []);
  if (specs.length === 0) fail("No artifacts; pass --artifact or set config.artifacts");
  const tag = (flags.tag ?? config.tag ?? "v{version}").replaceAll("{version}", version);
  const releaseRepo = flags["release-repo"] ?? config.releaseRepo ?? findGitRemoteRepo(pluginDir);
  const urlTemplate = flags["url-template"] ?? config.urlTemplate;

  const catalogV2Path = join(catalogDir, "v2", "index.json");
  const catalogV1Path = join(catalogDir, "index.json");
  const existingV2 = existsSync(catalogV2Path) ? readJson(catalogV2Path) : null;
  const existingV1 = existsSync(catalogV1Path) ? readJson(catalogV1Path) : null;

  const resolvedArtifacts = [];
  const zipsToUpload = new Map();
  for (const rawSpec of specs) {
    const spec = { ...rawSpec };
    spec.platform = spec.platform ?? "any";
    spec.arch = spec.arch ?? "any";
    spec.runtime = spec.runtime ?? "js";
    spec.priority = spec.priority ?? 0;
    spec.path = resolveInput(spec.path, configDir);
    const explicitAsset = spec.asset;
    validateArtifactSpec(spec, kind);

    let zipPath = spec.path;
    if (statSync(zipPath).isDirectory()) {
      if (kind === "lyrics") fail("Lyrics packaging is not supported; pass a built ZIP");
      const output = join(dirname(zipPath), "dist", `${manifest.id}-${version}-${spec.platform}-${spec.arch}.zip`);
      const packed = packDirectory(zipPath, { output });
      zipPath = packed.path;
      log(`Packed ${manifest.id} ${version} (${spec.platform}/${spec.arch}) -> ${zipPath}`);
    }
    if (!zipPath.toLowerCase().endsWith(".zip")) fail(`Artifact is not a ZIP: ${zipPath}`);
    spec.asset = explicitAsset ?? basename(zipPath);
    const zipManifest = readZipManifest(zipPath);
    if (!manifest) manifest = zipManifest;
    if (zipManifest.id !== manifest.id) fail(`ZIP id ${zipManifest.id} does not match ${manifest.id}`);
    const zipVersion = kind === "lyrics" ? zipManifest.versionName : zipManifest.version;
    if (zipVersion !== version) fail(`ZIP version ${zipVersion} does not match ${version}`);
    if (kind === "lyrics" && (!Number.isInteger(zipManifest.versionCode) || zipManifest.versionCode <= 0)) {
      fail(`Lyrics ZIP ${zipPath} needs a positive versionCode`);
    }
    if (kind === "provider" && zipManifest.contract !== "kmp-sdk-v1") {
      fail(`ZIP contract must be kmp-sdk-v1, got ${zipManifest.contract}`);
    }
    if (kind === "provider" && zipManifest.type !== spec.runtime) {
      fail(`ZIP type ${zipManifest.type} does not match runtime ${spec.runtime}`);
    }
    const bytes = statSync(zipPath).size;
    const digest = sha256(zipPath);
    const asset = spec.asset;
    const url = buildArtifactUrl({ ...spec, asset }, { releaseRepo, tag, urlTemplate });
    const nativeExports = nativeExportsFor(spec, kind);
    const artifact = {
      target: { platform: spec.platform, arch: spec.arch },
      runtime: spec.runtime,
      ...(nativeExports.length > 0 ? { nativeExports } : {}),
      priority: spec.priority,
      url,
      sha256: digest,
      _zipPath: zipPath,
      _bytes: bytes,
      _asset: asset,
    };
    resolvedArtifacts.push(artifact);
    if (!zipsToUpload.has(zipPath)) zipsToUpload.set(zipPath, asset);
    else if (zipsToUpload.get(zipPath) !== asset && flags.upload) {
      fail(`The same ZIP is used with different asset names: ${zipPath}`);
    }
  }

  if (!manifest) fail("No manifest.json found in the plugin directory or artifacts");
  if (!ID_PATTERN.test(manifest.id)) fail(`Invalid plugin id: ${manifest.id}`);

  const existingPlugin = existingV2?.plugins?.find((plugin) => plugin.id === manifest.id && plugin.kind === kind);
  const publisher = slug(
    flags.publisher ?? config.publisher ?? existingPlugin?.publisher
      ?? manifest.author ?? existingV1?.plugins?.find((plugin) => plugin.id === manifest.id)?.author
      ?? "",
  );
  if (!publisher || publisher === "unknown") {
    fail("No publisher; pass --publisher or set config.publisher");
  }
  if (!ID_PATTERN.test(publisher)) fail(`Invalid publisher id: ${publisher}`);

  const repositoryId = flags["repository-id"] ?? config.repositoryId
    ?? existingV2?.repository?.id
    ?? `local.${publisher}`;
  if (!ID_PATTERN.test(repositoryId)) fail(`Invalid repository id: ${repositoryId}`);
  const repositoryName = flags["repository-name"] ?? config.repositoryName
    ?? existingV2?.repository?.name
    ?? existingV1?.name
    ?? "CPPlayer Plugins";

  if (!flags["skip-v2"]) {
    const catalog = existingV2 ?? {
      schemaVersion: 2,
      repository: { id: repositoryId, name: repositoryName },
      plugins: [],
    };
    catalog.schemaVersion = 2;
    catalog.repository = {
      ...(catalog.repository ?? {}),
      id: repositoryId,
      name: repositoryName,
    };
    catalog.plugins = catalog.plugins ?? [];
    let plugin = catalog.plugins.find((item) => item.id === manifest.id && item.kind === kind);
    if (!plugin) {
      plugin = {
        id: manifest.id,
        publisher,
        kind,
        name: manifest.name ?? manifest.id,
        description: manifest.description ?? "",
        releases: [],
      };
      catalog.plugins.push(plugin);
    }
    if (plugin.publisher !== publisher) {
      fail(`Plugin ${manifest.id} already belongs to publisher ${plugin.publisher}, not ${publisher}`);
    }
    plugin.name = flags.name ?? config.name ?? manifest.name ?? plugin.name;
    plugin.description = flags.description ?? config.description ?? manifest.description ?? plugin.description ?? "";
    if (flags.homepage ?? config.homepage ?? manifest.homepage) {
      plugin.homepage = flags.homepage ?? config.homepage ?? manifest.homepage;
    }
    if (kind === "provider" && (flags.supportUrl ?? config.supportUrl ?? manifest.supportUrl)) {
      plugin.supportUrl = flags.supportUrl ?? config.supportUrl ?? manifest.supportUrl;
    }
    const manifestIconUrl = typeof manifest.icon === "string" && manifest.icon.trim().startsWith("https://")
      ? manifest.icon.trim()
      : undefined;
    const iconUrl = flags.icon ?? config.icon ?? manifestIconUrl;
    if (iconUrl) plugin.icon = iconUrl;
    plugin.status = "active";

    const previous = plugin.releases.find((release) => release.version === version);
    if (previous && !flags.replace) {
      fail(`Release ${manifest.id} ${version} already exists; pass --replace to overwrite it`);
    }
    plugin.releases = plugin.releases.filter((release) => release.version !== version);

    const v2Artifacts = resolvedArtifacts.map(({ _zipPath, _bytes, _asset, sha256, ...artifact }) => ({
      ...artifact,
      ...(includeSha256 ? { sha256 } : {}),
    }));
    const requirements = {
      contract: kind === "lyrics" ? "lyrico-js-v1" : "kmp-sdk-v1",
      hostApi: {
        min: manifest.minHostApiVersion ?? 1,
        ...(config.hostApiMax ? { max: Number(config.hostApiMax) } : {}),
      },
      apiVersion: manifest.apiVersion ?? 1,
      ...(kind === "lyrics" ? {
        pluginApi: {
          min: manifest.apiVersion ?? 1,
          ...(config.pluginApiMax ? { max: Number(config.pluginApiMax) } : {}),
        },
      } : {}),
      ...(kind === "provider" && manifest.minAppVersion ? {
        app: {
          min: manifest.minAppVersion,
          ...(config.appMax ? { max: config.appMax } : {}),
        },
      } : {}),
      features: config.features ?? [],
    };
    plugin.releases.unshift({
      version,
      ...(kind === "lyrics" ? { versionCode: manifest.versionCode } : {}),
      channel,
      status,
      publishedAt: nowIso(),
      changelog,
      requires: requirements,
      artifacts: v2Artifacts,
    });
    validateV2(catalog);

    if (!flags["dry-run"]) {
      writeJson(catalogV2Path, catalog);
      log(`Updated ${catalogV2Path}`);
    }
  }

  if (!flags["skip-v1"]) {
    const v1Artifacts = resolvedArtifacts.filter((artifact) => v1Compatible({
      platform: artifact.target.platform,
      arch: artifact.target.arch,
      runtime: artifact.runtime,
    }, kind));
    if (v1Artifacts.length === 0) {
      fail("No v1-compatible artifacts (platform/arch/runtime); pass --skip-v1 to publish v2 only");
    }
    const catalog = existingV1 ?? {
      schemaVersion: 1,
      name: repositoryName,
      plugins: [],
    };
    catalog.schemaVersion = 1;
    catalog.name = catalog.name ?? repositoryName;
    catalog.plugins = catalog.plugins ?? [];
    const old = catalog.plugins.find((item) => item.id === manifest.id && item.kind === kind);
    const entry = {
      id: manifest.id,
      kind,
      name: flags.name ?? config.name ?? manifest.name ?? manifest.id,
      version,
      description: flags.description ?? config.description ?? manifest.description ?? old?.description ?? "",
      author: flags.author ?? config.author ?? old?.author ?? publisher,
      ...(flags.homepage ?? config.homepage ?? manifest.homepage ?? old?.homepage
        ? { homepage: flags.homepage ?? config.homepage ?? manifest.homepage ?? old?.homepage }
        : {}),
      ...(flags.icon ?? config.icon ?? (typeof manifest.icon === "string" && manifest.icon.trim().startsWith("https://") ? manifest.icon.trim() : undefined) ?? old?.icon
        ? { icon: flags.icon ?? config.icon ?? (typeof manifest.icon === "string" && manifest.icon.trim().startsWith("https://") ? manifest.icon.trim() : undefined) ?? old?.icon }
        : {}),
      ...(kind === "provider" && (flags.supportUrl ?? config.supportUrl ?? manifest.supportUrl ?? old?.supportUrl)
        ? { supportUrl: flags.supportUrl ?? config.supportUrl ?? manifest.supportUrl ?? old?.supportUrl }
        : {}),
      changelog,
      apiVersion: manifest.apiVersion ?? 1,
      minHostApiVersion: manifest.minHostApiVersion ?? 1,
      ...(kind === "provider" && manifest.minAppVersion ? { minAppVersion: manifest.minAppVersion } : {}),
      ...(kind === "lyrics" ? { versionCode: manifest.versionCode } : {}),
      artifacts: v1Artifacts.map((artifact) => ({
        platform: artifact.target.platform,
        arch: artifact.target.arch,
        runtime: artifact.runtime,
        url: artifact.url,
        sha256: artifact.sha256,
        bytes: artifact._bytes,
      })),
    };
    const index = catalog.plugins.findIndex((item) => item.id === manifest.id && item.kind === kind);
    if (index >= 0) catalog.plugins[index] = entry;
    else catalog.plugins.push(entry);
    validateV1(catalog);

    if (!flags["dry-run"]) {
      writeJson(catalogV1Path, catalog);
      log(`Updated ${catalogV1Path}`);
    }
  }

  if (flags.upload && flags["dry-run"]) {
    log("Dry run: skipped GitHub release upload");
  } else if (flags.upload) {
    if (!releaseRepo) fail("--upload needs --release-repo (or config.releaseRepo)");
    const gh = findCommand([process.env.GH, "gh"]);
    if (!gh) fail("gh CLI was not found; install GitHub CLI or omit --upload");
    const uploadDir = mkdtempSync(join(tmpdir(), "cpplayer-publish-"));
    const uploads = [];
    const seenAssets = new Set();
    try {
      for (const [zipPath, asset] of zipsToUpload) {
        if (!asset || /[\\/]/.test(asset) || asset === "." || asset === "..") {
          fail(`Invalid asset name: ${asset}`);
        }
        if (seenAssets.has(asset)) fail(`Duplicate asset name: ${asset}`);
        seenAssets.add(asset);
        const target = basename(zipPath) === asset ? zipPath : join(uploadDir, asset);
        if (target !== zipPath) copyFileSync(zipPath, target);
        uploads.push(target);
      }
      const view = spawnSync(gh, ["release", "view", tag, "--repo", releaseRepo], {
        stdio: "ignore",
        windowsHide: true,
      });
      if (view.status !== 0) {
        run(gh, ["release", "create", tag, "--repo", releaseRepo,
          "--title", `${manifest.name ?? manifest.id} ${version}`,
          "--notes", changelog || `${manifest.id} ${version}`]);
      }
      run(gh, ["release", "upload", tag, ...uploads, "--repo", releaseRepo, "--clobber"]);
    } finally {
      rmSync(uploadDir, { recursive: true, force: true });
    }
  }

  if (flags.commit || flags.push) {
    const files = [];
    if (!flags["skip-v1"]) files.push("index.json");
    if (!flags["skip-v2"]) files.push("v2/index.json");
    if (!flags["dry-run"]) {
      run("git", ["-C", catalogDir, "add", "--", ...files]);
      run("git", ["-C", catalogDir, "commit", "-m", `feat(catalog): publish ${manifest.id} ${version}`]);
      if (flags.push) run("git", ["-C", catalogDir, "push"]);
    }
  }

  const summary = {
    id: manifest.id,
    kind,
    version,
    publisher,
    catalog: catalogDir,
    v2: !flags["skip-v2"],
    v1: !flags["skip-v1"],
    artifacts: resolvedArtifacts.map((artifact) => ({
      platform: artifact.target.platform,
      arch: artifact.target.arch,
      runtime: artifact.runtime,
      url: artifact.url,
      sha256: artifact.sha256,
      bytes: artifact._bytes,
    })),
    dryRun: Boolean(flags["dry-run"]),
    uploaded: Boolean(flags.upload && !flags["dry-run"]),
    pushed: Boolean(flags.push && !flags["dry-run"]),
  };
  if (flags.json) console.log(JSON.stringify(summary, null, 2));
  else log(`Published ${manifest.id} ${version} (${resolvedArtifacts.length} artifact(s))`);
}

if (process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url) {
  try {
    main();
  } catch (error) {
    if (error instanceof PublishError) {
      console.error(`[publish-plugin] ${error.message}`);
    } else {
      console.error(error.stack ?? error.message);
    }
    process.exitCode = 1;
  }
}

export { readZipManifest, validateV1, validateV2 };
