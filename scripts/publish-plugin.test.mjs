import assert from "node:assert/strict";
import { mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { spawnSync } from "node:child_process";
import test from "node:test";
import { fileURLToPath } from "node:url";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const script = join(root, "scripts", "publish-plugin.mjs");

function tempDir() {
  return mkdtempSync(join(tmpdir(), "cpplayer-publish-"));
}

function writeJson(file, value) {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`, "utf8");
}

function run(args) {
  return spawnSync(process.execPath, [script, ...args], {
    cwd: root,
    encoding: "utf8",
  });
}

function setupJsPlugin(rootDir, id = "publish-test") {
  const plugin = join(rootDir, "plugin");
  mkdirSync(plugin, { recursive: true });
  writeJson(join(plugin, "manifest.json"), {
    id,
    name: "Publish Test",
    version: "0.1.0",
    type: "js",
    contract: "kmp-sdk-v1",
    entryPoint: "index.js",
  });
  writeFileSync(join(plugin, "index.js"), "globalThis.provider = {};\n", "utf8");
  const catalog = join(rootDir, "catalog");
  writeJson(join(catalog, "index.json"), { schemaVersion: 1, name: "Test", plugins: [] });
  writeJson(join(rootDir, "publish.json"), {
    plugin: "plugin",
    catalog: "catalog",
    publisher: "publish-test",
    repositoryId: "local.publish-test",
    repositoryName: "Test",
    releaseRepo: "example/publish-test",
    artifacts: [{ platform: "any", arch: "any", runtime: "js", path: "plugin" }],
  });
  return { plugin, catalog, config: join(rootDir, "publish.json") };
}

test("publishes a JS plugin into v2 and the v1 projection", () => {
  const workspace = tempDir();
  try {
    const { catalog, config } = setupJsPlugin(workspace);
    const result = run(["--config", config, "--changelog", "first release"]);
    assert.equal(result.status, 0, result.stderr);

    const v2 = JSON.parse(readFileSync(join(catalog, "v2", "index.json"), "utf8"));
    assert.equal(v2.schemaVersion, 2);
    assert.equal(v2.repository.id, "local.publish-test");
    assert.equal(v2.plugins.length, 1);
    const release = v2.plugins[0].releases[0];
    assert.equal(release.version, "0.1.0");
    assert.equal(release.channel, "stable");
    assert.equal(release.status, "active");
    assert.equal(release.artifacts[0].runtime, "js");
    assert.deepEqual(release.artifacts[0].target, { platform: "any", arch: "any" });
    assert.equal(release.artifacts[0].sha256, undefined);

    const v1 = JSON.parse(readFileSync(join(catalog, "index.json"), "utf8"));
    assert.equal(v1.plugins[0].version, "0.1.0");
    assert.match(v1.plugins[0].artifacts[0].sha256, /^[0-9a-f]{64}$/);
    assert.ok(v1.plugins[0].artifacts[0].bytes > 0);
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});

test("rejects an existing version without --replace", () => {
  const workspace = tempDir();
  try {
    const { config } = setupJsPlugin(workspace);
    assert.equal(run(["--config", config, "--changelog", "first"]).status, 0);
    const duplicate = run(["--config", config, "--changelog", "second"]);
    assert.notEqual(duplicate.status, 0);
    assert.match(duplicate.stderr, /already exists/);
    const replaced = run(["--config", config, "--changelog", "second", "--replace"]);
    assert.equal(replaced.status, 0, replaced.stderr);
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});

test("derives native exports per platform and keeps v1 hashes", () => {
  const workspace = tempDir();
  try {
    const plugin = join(workspace, "plugin");
    mkdirSync(plugin, { recursive: true });
    writeJson(join(plugin, "manifest.json"), {
      id: "native-test",
      name: "Native Test",
      version: "0.2.0",
      type: "native",
      contract: "kmp-sdk-v1",
      entryPoint: "demo.dll",
      supportedAbis: ["x86_64", "arm64-v8a"],
    });
    writeFileSync(join(plugin, "demo.dll"), Buffer.from([0x4d, 0x5a, 0x90, 0, 3, 0, 0, 0, 4, 0, 0, 0, 0xff, 0xff, 0, 0]));
    const catalog = join(workspace, "catalog");
    writeJson(join(catalog, "index.json"), { schemaVersion: 1, name: "Test", plugins: [] });
    const config = join(workspace, "publish.json");
    writeJson(config, {
      plugin: "plugin",
      catalog: "catalog",
      publisher: "native-test",
      repositoryId: "local.native-test",
      repositoryName: "Test",
      releaseRepo: "example/native-test",
      artifacts: [
        { platform: "windows", arch: "x64", runtime: "native", path: "plugin" },
        { platform: "android", arch: "arm64", runtime: "native", path: "plugin" },
      ],
    });
    const result = run(["--config", config, "--changelog", "native release"]);
    assert.equal(result.status, 0, result.stderr);

    const v2 = JSON.parse(readFileSync(join(catalog, "v2", "index.json"), "utf8"));
    const artifacts = v2.plugins[0].releases[0].artifacts;
    assert.deepEqual(artifacts.find((item) => item.target.platform === "windows").nativeExports,
      ["jni", "c-abi-v1"]);
    assert.deepEqual(artifacts.find((item) => item.target.platform === "android").nativeExports, ["jni"]);

    const v1 = JSON.parse(readFileSync(join(catalog, "index.json"), "utf8"));
    assert.equal(v1.plugins[0].artifacts.every((item) => item.runtime === "native"), true);
    assert.equal(v1.plugins[0].artifacts.every((item) => /^[0-9a-f]{64}$/.test(item.sha256)), true);
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});

test("carries https icon from manifest or flag into v2 and v1 catalogs", () => {
  const workspace = tempDir();
  try {
    const { plugin, catalog, config } = setupJsPlugin(workspace, "icon-test");
    const manifestPath = join(plugin, "manifest.json");
    const manifest = JSON.parse(readFileSync(manifestPath, "utf8"));
    manifest.icon = "https://example.com/icon.png";
    writeJson(manifestPath, manifest);

    const result = run(["--config", config, "--changelog", "add icon"]);
    assert.equal(result.status, 0, result.stderr);

    const v2 = JSON.parse(readFileSync(join(catalog, "v2", "index.json"), "utf8"));
    assert.equal(v2.plugins[0].icon, "https://example.com/icon.png");

    const v1 = JSON.parse(readFileSync(join(catalog, "index.json"), "utf8"));
    assert.equal(v1.plugins[0].icon, "https://example.com/icon.png");
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});
