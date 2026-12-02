import { providerMethods } from "./methods.generated.mjs";

const base64UrlAlphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

/** @param {import("./types.generated.js").Binary} bytes */
export function encodeBase64Url(bytes) {
    let bits = 0;
    let pending = 0;
    let encoded = "";
    for (const byte of bytes) {
        pending = (pending << 8) | (byte & 255);
        bits += 8;
        while (bits >= 6) {
            bits -= 6;
            encoded += base64UrlAlphabet[(pending >> bits) & 63];
        }
    }
    if (bits) encoded += base64UrlAlphabet[(pending << (6 - bits)) & 63];
    return encoded;
}

/** @param {string} text */
export function decodeBase64Url(text) {
    if (typeof text !== "string" || text.length % 4 === 1 || /[^A-Za-z0-9_-]/u.test(text))
        throw new TypeError("Expected unpadded Base64URL");
    const decoded = new Uint8Array(Math.floor(text.length * 6 / 8));
    let bits = 0;
    let pending = 0;
    let offset = 0;
    for (const char of text) {
        pending = (pending << 6) | base64UrlAlphabet.indexOf(char);
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            decoded[offset++] = (pending >> bits) & 255;
        }
    }
    if ((pending & ((1 << bits) - 1)) !== 0) throw new TypeError("Invalid Base64URL trailing bits");
    return decoded;
}

/**
 * @template {import("./types.generated.js").Provider} T
 * @param {T} provider
 * @returns {T}
 */
export function defineProvider(provider) {
    if (!Array.isArray(provider.capabilities)) throw new TypeError("Expected capabilities");
    for (const capability of provider.capabilities) {
        const method = Object.hasOwn(providerMethods, capability) ? providerMethods[capability] : undefined;
        if (method && typeof provider[method] !== "function")
            throw new TypeError(`Capability requires ${method}`);
    }
    return provider;
}

/** Stable business categories. Unknown values are normalized to Runtime by the host. */
export const FailureCategory = Object.freeze({
    UNSUPPORTED: "Unsupported",
    NOT_FOUND: "NotFound",
    AUTHENTICATION: "Authentication",
    NETWORK: "Network",
    RATE_LIMIT: "RateLimit",
    TIMEOUT: "Timeout",
    INVALID_RESPONSE: "InvalidResponse",
    RUNTIME: "Runtime",
});

/** Standardized sub-reasons carried by `ProviderError#reason`. */
export const FailureReason = Object.freeze({
    LOGIN_REQUIRED: "auth.login_required",
    SESSION_EXPIRED: "auth.session_expired",
    CHALLENGE_REQUIRED: "auth.challenge_required",
    ENTITLEMENT_REQUIRED: "auth.entitlement_required",
    NOT_FOUND: "resource.not_found",
    GEO_BLOCKED: "resource.geo_blocked",
    COPYRIGHT_UNAVAILABLE: "resource.copyright_unavailable",
    INVALID_SETTING: "config.invalid_setting",
    RATE_LIMITED: "upstream.rate_limited",
    HTTP_ERROR: "upstream.http_error",
    PROTOCOL_CHANGED: "upstream.protocol_changed",
});

/** Host guidance for recovering from a failure. */
export const RecoveryAction = Object.freeze({
    RELOGIN: "relogin",
    OPEN_SETTINGS: "open_settings",
    SWITCH_QUALITY: "switch_quality",
    UPDATE_PROVIDER: "update_provider",
    RETRY_LATER: "retry_later",
    NONE: "none",
});

const MAX_MESSAGE = 4096;
const MAX_USER_MESSAGE = 512;
const MAX_REASON = 128;
const MAX_UPSTREAM_CODE = 64;
const MAX_RETRY_AFTER_MS = 86_400_000;

/**
 * Business failure that the SDK host maps onto the structured Problem envelope.
 * Throw it directly, or use {@link fail} for the common path.
 */
export class ProviderError extends Error {
    /**
     * @param {string} message Sanitized diagnostic text (no credentials).
     * @param {object} [options]
     * @param {string} [options.category]
     * @param {string} [options.reason]
     * @param {string} [options.userMessage]
     * @param {string} [options.upstreamCode]
     * @param {boolean} [options.retryable]
     * @param {number} [options.retryAfterMs]
     * @param {string} [options.recoveryAction]
     */
    constructor(message, options = {}) {
        super(typeof message === "string" && message.length > 0 ? message : "Provider failure");
        this.name = "ProviderError";
        this.category = typeof options.category === "string" ? options.category : FailureCategory.RUNTIME;
        if (typeof options.reason === "string") this.reason = options.reason;
        if (typeof options.userMessage === "string") this.userMessage = options.userMessage;
        if (typeof options.upstreamCode === "string") this.upstreamCode = options.upstreamCode;
        if (typeof options.retryable === "boolean") this.retryable = options.retryable;
        if (Number.isSafeInteger(options.retryAfterMs) && options.retryAfterMs >= 0) this.retryAfterMs = options.retryAfterMs;
        if (typeof options.recoveryAction === "string") this.recoveryAction = options.recoveryAction;
    }
}

/**
 * Throw a structured provider failure.
 * Invalid optional values are dropped instead of poisoning the whole response.
 *
 * @param {string} category
 * @param {string} message
 * @param {object} [options]
 * @returns {never}
 */
export function fail(category, message, options = {}) {
    const normalizedCategory = Object.hasOwn(FailureCategory, category)
        ? FailureCategory[category]
        : Object.values(FailureCategory).includes(category) ? category : FailureCategory.RUNTIME;
    const text = typeof message === "string" && message.trim() ? message : "Provider request failed";
    throw new ProviderError(text.slice(0, MAX_MESSAGE), {
        category: normalizedCategory,
        reason: clamp(options.reason, MAX_REASON),
        userMessage: clamp(options.userMessage, MAX_USER_MESSAGE),
        upstreamCode: clamp(options.upstreamCode, MAX_UPSTREAM_CODE),
        retryable: typeof options.retryable === "boolean" ? options.retryable : undefined,
        retryAfterMs: Number.isSafeInteger(options.retryAfterMs) && options.retryAfterMs >= 0 && options.retryAfterMs <= MAX_RETRY_AFTER_MS
            ? options.retryAfterMs : undefined,
        recoveryAction: clamp(options.recoveryAction, MAX_REASON),
    });
}

/**
 * Report a non-fatal problem; never throws and never changes the business result.
 * @param {import("./types.generated.js").Context} context
 * @param {import("./types.generated.js").DiagnosticIssue} issue
 */
export function reportProblem(context, issue) {
    if (context && typeof context.reportProblem === "function") {
        try { context.reportProblem(issue); } catch { /* diagnostics are best-effort */ }
    }
}

/** @param {unknown} value @param {number} max @returns {string|undefined} */
function clamp(value, max) {
    if (typeof value !== "string") return undefined;
    const trimmed = value.trim();
    if (!trimmed) return undefined;
    return trimmed.slice(0, max);
}
