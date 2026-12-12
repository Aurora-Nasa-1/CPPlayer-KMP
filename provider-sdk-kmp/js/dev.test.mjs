import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const dev = fileURLToPath(new URL("./dev.mjs", import.meta.url));
const fixture = fileURLToPath(new URL("../examples/conformance-fixture", import.meta.url));

function run(directory, extra = []) {
    return spawnSync(process.execPath, [dev, directory, ...extra], { encoding: "utf8" });
}

test("passes the offline conformance fixture", () => {
    const result = run(fixture);
    assert.equal(result.status, 0, result.stdout + result.stderr);
    assert.match(result.stdout, /0 failed/);
    assert.match(result.stdout, /PASS search/);
});

test("reports a declared capability that has no method", () => {
    const directory = mkdtempSync(join(tmpdir(), "dev-harness-"));
    try {
        writeFileSync(join(directory, "manifest.json"), JSON.stringify({
            id: "broken", name: "Broken", version: "1.0.0", type: "js",
            contract: "kmp-sdk-v1", entryPoint: "index.js",
            capabilities: ["tracks.search", "discovery.banners"],
        }, null, 2));
        writeFileSync(join(directory, "index.js"), `
            globalThis.provider = {
                capabilities: ["tracks.search", "discovery.banners"],
                async search() { return { items: [] }; }
            };
        `);
        const result = run(directory, ["--caps"]);
        assert.equal(result.status, 1, result.stdout + result.stderr);
        assert.match(result.stdout, /discovery\.banners \(getBanners\)/);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test("enforces the manifest origin whitelist", () => {
    const directory = mkdtempSync(join(tmpdir(), "dev-harness-"));
    try {
        writeFileSync(join(directory, "manifest.json"), JSON.stringify({
            id: "origin", name: "Origin", version: "1.0.0", type: "js",
            contract: "kmp-sdk-v1", entryPoint: "index.js",
            capabilities: ["tracks.search"], sdkOrigins: [],
        }, null, 2));
        writeFileSync(join(directory, "index.js"), `
            globalThis.provider = {
                capabilities: ["tracks.search"],
                async search(request, context) {
                    await context.http({ url: "https://api.example.com/catalog.json", method: "GET" });
                    return { items: [] };
                }
            };
        `);
        const result = run(directory, ["--search", "all"]);
        assert.equal(result.status, 1, result.stdout + result.stderr);
        assert.match(result.stdout, /HTTP origin not permitted/);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});
