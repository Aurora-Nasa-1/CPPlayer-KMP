#!/usr/bin/env node
/**
 * Convert the legacy CPPlayer-Plugins-KMP index.json into a v2 catalog.
 *
 * This is a one-shot migration helper. It keeps index.json untouched and writes
 * v2/index.json with one stable release per plugin, preserving the existing
 * versions and artifact URLs. New releases should go through publish-plugin.mjs.
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";

class MigrateError extends Error {}

function fail(message) {
  throw new MigrateError(message);
}

function readJson(file) {
  return JSON.parse(readFileSync(file, "utf8"));
}

function writeJson(file, value) {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`, "utf8");
}

function parseArgs(argv) {
  const options = {};
  for (let index = 0; index < argv.length; index++) {
    const arg = argv[index];
    if (arg === "--help" || arg === "-h") options.help = true;
    else if (arg === "--dry-run") options.dryRun = true;
    else if (arg === "--include-sha256") options.includeSha256 = true;
    else if (arg.startsWith("--")) options[arg.slice(2)] = argv[++index];
    else fail(`Unexpected argument: ${arg}`);
  }
  return options;
}

function slug(value) {
  return String(value ?? "")
    .toLowerCase()
    .replace(/[^a-z0-9._-]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 128) || "unknown";
}

function nativeExports(platform, runtime) {
  if (!["native", "jni"].includes(runtime)) return [];
  return platform === "android" ? ["jni"] : ["jni", "c-abi-v1"];
}

function convert(v1, options) {
  if (v1.schemaVersion !== 1) fail("Expected schemaVersion 1");
  const repositoryId = options["repository-id"] ?? "io.github.aurora-nasa-1.cp-player";
  const repositoryName = options["repository-name"] ?? v1.name ?? "CPPlayer Official Plugins";
  const plugins = [];
  for (const plugin of v1.plugins ?? []) {
    const kind = plugin.kind === "lyrics" ? "lyrics" : "provider";
    const artifacts = [];
    for (const artifact of plugin.artifacts ?? []) {
      const runtime = artifact.runtime;
      if (!["js", "script", "native", "jni", "rhino-js"].includes(runtime)) {
        fail(`Unsupported runtime ${runtime} in ${plugin.id}`);
      }
      artifacts.push({
        target: { platform: artifact.platform, arch: artifact.arch ?? "any" },
        runtime,
        ...(nativeExports(artifact.platform, runtime).length > 0
          ? { nativeExports: nativeExports(artifact.platform, runtime) }
          : {}),
        priority: 0,
        url: artifact.url,
        ...(artifact.sha256 && options.includeSha256 ? { sha256: artifact.sha256 } : {}),
      });
    }
    if (artifacts.length === 0) fail(`Plugin ${plugin.id} has no artifacts`);
    const publisher = slug(plugin.author);
    plugins.push({
      id: plugin.id,
      publisher,
      kind,
      name: plugin.name,
      description: plugin.description ?? "",
      ...(plugin.homepage ? { homepage: plugin.homepage } : {}),
      ...(plugin.icon ? { icon: plugin.icon } : {}),
      releases: [
        {
          version: plugin.version,
          ...(kind === "lyrics" ? { versionCode: plugin.versionCode } : {}),
          channel: "stable",
          status: "active",
          changelog: plugin.changelog ?? "",
          requires: {
            contract: kind === "lyrics" ? "lyrico-js-v1" : "kmp-sdk-v1",
            hostApi: { min: plugin.minHostApiVersion ?? 1 },
            apiVersion: plugin.apiVersion ?? 1,
            ...(kind === "lyrics"
              ? { pluginApi: { min: plugin.apiVersion ?? 1 } }
              : {}),
            ...(kind === "provider" && plugin.minAppVersion
              ? { app: { min: plugin.minAppVersion } }
              : {}),
            features: [],
          },
          artifacts,
        },
      ],
      status: "active",
    });
  }
  return {
    schemaVersion: 2,
    repository: { id: repositoryId, name: repositoryName },
    plugins,
  };
}

function main() {
  const options = parseArgs(process.argv.slice(2));
  if (options.help) {
    console.log("Usage: node scripts/migrate-catalog-v2.mjs --catalog <repo> [--dry-run] [--include-sha256]");
    return;
  }
  const catalog = resolve(options.catalog);
  if (!options.catalog || !existsSync(join(catalog, "index.json"))) {
    fail("--catalog must point to a repository with index.json");
  }
  const v1 = readJson(join(catalog, "index.json"));
  const v2 = convert(v1, options);
  const output = join(catalog, "v2", "index.json");
  if (options.dryRun) {
    console.log(JSON.stringify(v2, null, 2));
    return;
  }
  writeJson(output, v2);
  console.log(`Wrote ${output} (${v2.plugins.length} plugin(s))`);
}

try {
  main();
} catch (error) {
  console.error(error instanceof MigrateError ? error.message : error.stack);
  process.exitCode = 1;
}
