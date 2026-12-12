#!/usr/bin/env node
/*
 * Local harness for a kmp-sdk-v1 JavaScript provider.
 *
 * Runs the provider in plain Node with a mock of the host `context`, so a search /
 * get / resolve round trip can be checked without installing the ZIP into the app.
 * The mock mirrors the host limits that authors otherwise only meet at runtime:
 * origin whitelist, 4 MiB bodies, 10 s request timeout, result structure caps.
 *
 *   node provider-sdk-kmp/js/dev.mjs <providerDir> [options]
 *
 * Options:
 *   --search <keyword>     Run search with this keyword (default: all)
 *   --limit <n>            Search limit 1..500 (default: 5)
 *   --id <id>              ID for get / resolve (default: first search result)
 *   --quality <key>        Resolve quality key (default: standard)
 *   --setting key=value    Override a manifest settingsSchema entry (repeatable)
 *   --credential <value>   Credential snapshot handed to the provider
 *   --account <id>         Account slot id (default: default)
 *   --origin <url>         Shortcut for --setting origin=<url>
 *   --caps                 Only read capabilities and declared-method coverage
 *   --json                 Print a machine-readable report
 *
 * Exit code is 0 only when every check passes or is skipped.
 */
import { readFileSync } from "node:fs";
import {
    createCipheriv, createDecipheriv, createHash, createHmac, createPrivateKey,
    createPublicKey, createSign, createVerify, randomBytes,
} from "node:crypto";
import { resolve, join } from "node:path";
import { pathToFileURL } from "node:url";
import { providerMethods } from "./methods.generated.mjs";

const MAX_BYTES = 4 * 1024 * 1024;
const MAX_ITEMS = 500;
const HTTP_TIMEOUT_MS = 10_000;
const STRUCTURE_NODES = 20_000;
const STRUCTURE_DEPTH = 16;
const STRUCTURE_KEYS = 500;
const STRUCTURE_TEXT = 4 * 1024 * 1024;

const RESULT = { PASS: "pass", FAIL: "fail", SKIP: "skip" };
/** Harness report channel, captured before the provider gets its own console shim. */
const out = console.log.bind(console);

function parseArgs(argv) {
    const options = {
        dir: ".", keyword: "all", limit: 5, quality: "standard",
        settings: {}, credential: null, account: "default", capsOnly: false, json: false, id: null,
    };
    const rest = [];
    for (let index = 0; index < argv.length; index++) {
        const arg = argv[index];
        const value = () => {
            if (++index >= argv.length) throw new Error(`${arg} requires a value`);
            return argv[index];
        };
        switch (arg) {
            case "--search": options.keyword = value(); break;
            case "--limit": options.limit = Number(value()); break;
            case "--id": options.id = value(); break;
            case "--quality": options.quality = value(); break;
            case "--credential": options.credential = value(); break;
            case "--account": options.account = value(); break;
            case "--origin": options.settings.origin = value(); break;
            case "--setting": {
                const pair = value();
                const split = pair.indexOf("=");
                if (split <= 0) throw new Error("--setting expects key=value");
                options.settings[pair.slice(0, split)] = pair.slice(split + 1);
                break;
            }
            case "--caps": options.capsOnly = true; break;
            case "--json": options.json = true; break;
            case "--help":
            case "-h": options.help = true; break;
            default:
                if (arg.startsWith("-")) throw new Error(`Unknown option: ${arg}`);
                rest.push(arg);
        }
    }
    if (rest.length > 1) throw new Error("Only one provider directory may be checked at a time");
    if (rest.length === 1) options.dir = rest[0];
    if (!Number.isInteger(options.limit) || options.limit < 1 || options.limit > MAX_ITEMS) {
        throw new Error(`--limit must be an integer in 1..${MAX_ITEMS}`);
    }
    return options;
}

function usage() {
    const text = readFileSync(new URL(import.meta.url), "utf8");
    const header = text.slice(0, text.indexOf("*/\n") + 3);
    return header.replace(/^\/\*|\*\/$/g, "").replace(/^ ?\* ?/gm, "").trim();
}

/** Same canonical form the host uses: scheme, host and resolved port, nothing else. */
function canonicalOrigin(url) {
    const defaultPort = url.protocol === "https:" ? 443 : 80;
    return `${url.protocol}//${url.hostname}:${url.port || defaultPort}`;
}

function bytesOf(value, limit, label) {
    if (!(value instanceof Uint8Array || value instanceof Int8Array)) {
        throw new TypeError(`${label} must be Int8Array or Uint8Array`);
    }
    if (value.byteLength > limit) throw new RangeError(`${label} limit is ${limit} bytes`);
    return Buffer.from(value.buffer, value.byteOffset, value.byteLength);
}

function structureCheck(value) {
    let nodes = 0;
    let text = 0;
    const ancestors = new Set();
    const fail = (message) => {
        const error = Error(message);
        error.category = "InvalidResponse";
        throw error;
    };
    const visit = (current, depth) => {
        if (++nodes > STRUCTURE_NODES || depth > STRUCTURE_DEPTH) fail("Result structure limit");
        if (typeof current === "string") {
            text += current.length * 3;
            if (text > STRUCTURE_TEXT) fail("Result string limit");
        } else if (current !== null && typeof current === "object") {
            if (ancestors.has(current)) fail("Cyclic result");
            ancestors.add(current);
            const keys = Object.keys(current);
            if (keys.length > STRUCTURE_KEYS) fail("Result item limit");
            for (const key of keys) visit(current[key], depth + 1);
            ancestors.delete(current);
        } else if (current !== null && current !== undefined &&
            !["boolean", "number"].includes(typeof current)) {
            fail("Invalid result value");
        }
    };
    visit(value, 0);
    return value;
}

/** Provider-facing console shim: same shape the host installs before evaluating the script. */
function createConsole(emit) {
    const fmt = value => {
        if (typeof value === "string") return value.length > 512 ? `${value.slice(0, 512)}...` : value;
        if (value === null || value === undefined) return String(value);
        if (typeof value === "number" || typeof value === "boolean") return String(value);
        try {
            const text = JSON.stringify(value);
            return text === undefined ? String(value) : (text.length > 512 ? `${text.slice(0, 512)}...` : text);
        } catch {
            return String(value);
        }
    };
    const line = (level, args) => {
        let text = "";
        for (const value of args) {
            const part = fmt(value);
            if (text.length + part.length + 1 > 4000) break;
            text = text ? `${text} ${part}` : part;
        }
        emit(`log:${level}`, text);
    };
    return {
        log: (...args) => line("info", args),
        info: (...args) => line("info", args),
        warn: (...args) => line("warn", args),
        error: (...args) => line("error", args),
        debug: (...args) => line("debug", args),
    };
}

function createContext(manifest, options, emit) {    const declaredOrigins = new Set(
        (manifest.sdkOrigins ?? []).map(origin => canonicalOrigin(new URL(origin))),
    );
    const storage = new Map();
    const settings = { ...Object.fromEntries((manifest.settingsSchema ?? []).map(item => [item.key, item.default ?? ""])), ...options.settings };
    const hostState = { inBackgroundTray: false, dataSaver: false, preferredImagePx: 512 };

    const context = {
        providerId: manifest.id,
        accountId: options.account,
        settings: Object.freeze(settings),
        credential: options.credential,
        get hostState() { return { ...hostState }; },

        async http(request) {
            const url = new URL(request.url);
            if (url.protocol !== "https:" && !["localhost", "127.0.0.1", "::1"].includes(url.hostname)) {
                throw new Error(`Plain HTTP is only allowed on loopback: ${url.origin}`);
            }
            if (!declaredOrigins.has(canonicalOrigin(url))) {
                throw new Error(`HTTP origin not permitted: ${url.origin} (add it to manifest.sdkOrigins)`);
            }
            const method = (request.method ?? "GET").toUpperCase();
            if (!["GET", "POST", "PUT", "PATCH", "DELETE", "HEAD"].includes(method)) {
                throw new Error(`Unsupported method: ${method}`);
            }
            const headers = new Headers();
            for (const header of request.headers ?? []) {
                if (["host", "content-length", "transfer-encoding", "connection"].includes(header.name.toLowerCase())) {
                    throw new Error(`Header not allowed: ${header.name}`);
                }
                headers.append(header.name, header.value);
            }
            const body = request.body == null ? undefined : bytesOf(request.body, MAX_BYTES, "Request body");
            const response = await fetch(url, {
                method,
                headers,
                body,
                redirect: "manual",
                signal: AbortSignal.timeout(HTTP_TIMEOUT_MS),
            });
            const buffer = new Uint8Array(await response.arrayBuffer());
            if (buffer.byteLength > MAX_BYTES) throw new RangeError(`HTTP body limit is ${MAX_BYTES} bytes`);
            const flat = [];
            response.headers.forEach((value, name) => flat.push({ name, value }));
            return { status: response.status, headers: flat, body: buffer };
        },

        async sha256(bytes) {
            return new Uint8Array(createHash("sha256").update(bytesOf(bytes, MAX_BYTES, "sha256 input")).digest());
        },

        crypto: Object.freeze({
            async randomBytes(length) {
                if (!Number.isInteger(length) || length < 0 || length > 65_536) {
                    throw new RangeError("Random byte count out of range");
                }
                return new Uint8Array(randomBytes(length));
            },
            async hmacSha256(key, message) {
                const raw = bytesOf(key, 4096, "HMAC key");
                if (raw.byteLength < 1) throw new RangeError("HMAC key must not be empty");
                return new Uint8Array(createHmac("sha256", raw).update(bytesOf(message, MAX_BYTES, "HMAC input")).digest());
            },
            async md5(bytes) {
                return new Uint8Array(createHash("md5").update(bytesOf(bytes, MAX_BYTES, "MD5 input")).digest());
            },
            async aesCbcEncrypt(key, iv, data) {
                return aesCbc(key, iv, data, true);
            },
            async aesCbcDecrypt(key, iv, data) {
                return aesCbc(key, iv, data, false);
            },
            async rsaSign(key, data, digest) {
                const signer = createSign(digestName(digest));
                signer.update(bytesOf(data, MAX_BYTES, "RSA input"));
                return new Uint8Array(signer.sign(createPrivateKey({
                    key: bytesOf(key, 65_536, "RSA key"), format: "der", type: "pkcs8",
                })));
            },
            async rsaVerify(key, data, signature, digest) {
                const verifier = createVerify(digestName(digest));
                verifier.update(bytesOf(data, MAX_BYTES, "RSA input"));
                return verifier.verify(
                    createPublicKey({ key: bytesOf(key, 65_536, "RSA key"), format: "der", type: "spki" }),
                    bytesOf(signature, 65_536, "RSA signature"),
                );
            },
        }),

        async read(key) {
            const stored = storage.get(key);
            return stored ? new Uint8Array(stored) : null;
        },
        async write(key, value) {
            if (typeof key !== "string" || !key || key.length > 256) throw new Error("Storage key must be 1..256 characters");
            if (value == null) {
                storage.delete(key);
                return;
            }
            const bytes = bytesOf(value, 1024 * 1024, "Storage value");
            const total = [...storage].reduce((sum, [name, item]) => sum + (name === key ? 0 : item.byteLength), 0);
            if (total + bytes.byteLength > 1024 * 1024) throw new RangeError("Storage total limit is 1 MiB");
            storage.set(key, new Uint8Array(bytes));
        },

        text(bytes) {
            return new TextDecoder("utf-8", { fatal: true }).decode(bytesOf(bytes, MAX_BYTES, "Text input"));
        },
        utf8(text) {
            return new TextEncoder().encode(String(text));
        },
        log(level, message) {
            if (!["debug", "info", "warn", "error"].includes(level)) {
                throw new Error(`Log level must be debug, info, warn or error: ${level}`);
            }
            emit(`log:${level}`, String(message));
        },
        reportProblem(issue) {
            emit(`problem:${issue?.severity ?? "warning"}`, `${issue?.id ?? "issue"}: ${issue?.message ?? ""}`);
        },
    };
    return Object.freeze(context);
}

function digestName(name) {
    const upper = String(name).toUpperCase();
    if (upper === "SHA-256" || upper === "SHA256") return "sha256";
    if (upper === "SHA-1" || upper === "SHA1") return "sha1";
    if (upper === "MD5") return "md5";
    throw new Error(`Unsupported RSA digest: ${name}`);
}

function aesCbc(key, iv, data, encrypt) {
    const rawKey = bytesOf(key, 4096, "AES key");
    if (![16, 24, 32].includes(rawKey.byteLength)) throw new RangeError("AES key must be 16, 24 or 32 bytes");
    const rawIv = bytesOf(iv, 16, "AES iv");
    if (rawIv.byteLength !== 16) throw new RangeError("AES-CBC iv must be 16 bytes");
    const input = bytesOf(data, MAX_BYTES, "AES input");
    const algorithm = { 16: "aes-128-cbc", 24: "aes-192-cbc", 32: "aes-256-cbc" }[rawKey.byteLength];
    const engine = encrypt
        ? createCipheriv(algorithm, rawKey, rawIv)
        : createDecipheriv(algorithm, rawKey, rawIv);
    return new Uint8Array(Buffer.concat([engine.update(input), engine.final()]));
}

async function main() {
    const options = parseArgs(process.argv.slice(2));
    if (options.help) {
        out(usage());
        return 0;
    }
    const directory = resolve(options.dir);
    const manifest = JSON.parse(readFileSync(join(directory, "manifest.json"), "utf8"));
    const checks = [];
    const emit = (kind, message) => {
        if (!options.json) process.stderr.write(`  ${kind} | ${message}\n`);
    };
    const report = (name, status, detail, ms, stack) => checks.push({ name, status, detail, ms, stack });

    const fail = (name, error) => {
        const message = error && typeof error === "object" ? `${error.name ?? "Error"}: ${error.message}` : String(error);
        report(name, RESULT.FAIL, message);
    };

    if (manifest.contract !== "kmp-sdk-v1") {
        report("manifest", RESULT.FAIL, `Unexpected contract: ${manifest.contract ?? "(missing)"}`);
        return finish(manifest, checks, options);
    }
    if (!manifest.entryPoint) {
        report("manifest", RESULT.FAIL, "manifest.entryPoint is missing");
        return finish(manifest, checks, options);
    }
    report("manifest", RESULT.PASS, `id=${manifest.id}, contract=${manifest.contract}`);

    let provider;
    try {
        const entry = pathToFileURL(join(directory, manifest.entryPoint)).href;
        // Mirror the host: console.* lands on the same stream as context.log.
        globalThis.console = createConsole(emit);
        await import(`${entry}?dev=${Date.now()}`);
        provider = globalThis.provider;
    } catch (error) {
        fail("load", error);
        return finish(manifest, checks, options);
    }
    if (!provider || !Array.isArray(provider.capabilities)) {
        report("load", RESULT.FAIL, "Entry did not set globalThis.provider with a capabilities array");
        return finish(manifest, checks, options);
    }
    report("load", RESULT.PASS, `${manifest.entryPoint} evaluated`);

    globalThis.context = createContext(manifest, options, emit);

    const declared = [...provider.capabilities];
    const missing = declared
        .map(capability => [capability, providerMethods[capability]])
        .filter(([, method]) => method && typeof provider[method] !== "function");
    if (missing.length > 0) {
        report("capabilities", RESULT.FAIL,
            `Declared without a method: ${missing.map(([capability, method]) => `${capability} (${method})`).join(", ")}`);
    } else {
        report("capabilities", RESULT.PASS, `${declared.length} declared${declared.length ? `: ${declared.join(", ")}` : ""}`);
    }

    const supports = capability => declared.includes(capability);
    let firstId = options.id;
    const timed = async (name, run) => {
        const started = Date.now();
        try {
            const detail = await run();
            report(name, RESULT.PASS, detail, Date.now() - started);
        } catch (error) {
            if (error && error.category === "Unsupported") {
                report(name, RESULT.SKIP, `declared but returned Unsupported: ${error.message || ""}`, Date.now() - started);
            } else {
                report(name, RESULT.FAIL, describe(error), Date.now() - started, error?.stack);
            }
        }
    };

    if (!options.capsOnly) {
        if (!supports("tracks.search")) {
            report("search", RESULT.SKIP, "tracks.search is not declared");
        } else {
            await timed("search", async () => {
                const page = structureCheck(await provider.search({ keyword: options.keyword, limit: options.limit, offset: 0 }, globalThis.context));
                const items = page?.items ?? [];
                if (!Array.isArray(items)) throw new Error("search must return { items: Track[] }");
                if (items.length > options.limit) throw new Error(`Returned ${items.length} items for limit ${options.limit}`);
                firstId = firstId ?? items[0]?.id;
                return items.length === 0 ? `0 items for ${options.keyword}` : `${items.length} items; first=${items[0].id}`;
            });
        }

        if (!supports("tracks.get")) {
            report("get", RESULT.SKIP, "tracks.get is not declared");
        } else if (!firstId) {
            report("get", RESULT.SKIP, "no track id (search returned nothing; pass --id)");
        } else {
            await timed("get", async () => {
                const track = structureCheck(await provider.get({ id: firstId }, globalThis.context));
                if (String(track?.id) !== String(firstId)) throw new Error(`Returned ${track?.id} for requested ${firstId}`);
                if (typeof track.durationMs === "number" && (!Number.isFinite(track.durationMs) || track.durationMs < 0)) {
                    throw new Error(`durationMs must be milliseconds, got ${track.durationMs}`);
                }
                return `id=${track.id}, title=${track.title}`;
            });
        }

        if (!supports("tracks.resolve")) {
            report("resolve", RESULT.SKIP, "tracks.resolve is not declared");
        } else if (!firstId) {
            report("resolve", RESULT.SKIP, "no track id (search returned nothing; pass --id)");
        } else {
            await timed("resolve", async () => {
                const media = structureCheck(await provider.resolve({ id: firstId, quality: options.quality }, globalThis.context));
                if (!/^https?:\/\//.test(media?.url ?? "")) throw new Error("Resolved url must be http(s)");
                for (const header of media.headers ?? []) {
                    if (!header?.name || typeof header.value !== "string") throw new Error("headers must be { name, value } entries");
                }
                return `quality=${media.actualQuality}, url=${media.url.split("?")[0]}`;
            });
        }
    }

    return finish(manifest, checks, options);
}

function describe(error) {
    if (error && typeof error === "object") {
        const category = error.category ? ` [${error.category}]` : "";
        return `${error.name ?? "Error"}: ${error.message}${category}`;
    }
    return String(error);
}

function finish(manifest, checks, options) {
    const passed = checks.filter(check => check.status === RESULT.PASS).length;
    const failed = checks.filter(check => check.status === RESULT.FAIL).length;
    const skipped = checks.filter(check => check.status === RESULT.SKIP).length;
    if (options.json) {
        out(JSON.stringify({
            provider: { id: manifest.id, version: manifest.version, type: manifest.type, contract: manifest.contract },
            checks,
            summary: { passed, failed, skipped },
        }, null, 2));
    } else {
        out(`\ndev: ${manifest.id} ${manifest.version ?? ""} (${manifest.type ?? "js"})  entry=${manifest.entryPoint}`);
        for (const check of checks) {
            const mark = { pass: "PASS", fail: "FAIL", skip: "SKIP" }[check.status];
            const timing = check.ms == null ? "" : `  (${check.ms} ms)`;
            out(`  ${mark} ${check.name.padEnd(12)} ${check.detail}${timing}`);
            if (check.status === RESULT.FAIL && check.stack) {
                const frames = check.stack.split("\n").slice(1).filter(line => !line.includes("dev.mjs"));
                for (const line of frames.slice(0, 3)) out(`       ${line.trim()}`);
            }
        }
        out(`  Result: ${passed} passed, ${failed} failed, ${skipped} skipped`);
    }
    return failed === 0 ? 0 : 1;
}

main().then(
    code => process.exit(code),
    error => {
        console.error(`dev: ${error.message}`);
        process.exit(2);
    },
);
