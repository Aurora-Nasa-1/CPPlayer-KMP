export * from "./types.generated.js";
import type { Binary, Context, DiagnosticIssue, Provider } from "./types.generated.js";
export declare function defineProvider<T extends Provider>(provider: T): T;
/** Encode binary data as Base64URL without padding. */
export declare function encodeBase64Url(bytes: Binary): string;
/** Decode canonical unpadded Base64URL. Throws on invalid input. */
export declare function decodeBase64Url(text: string): Uint8Array;

export declare const FailureCategory: Readonly<{
    UNSUPPORTED: "Unsupported";
    NOT_FOUND: "NotFound";
    AUTHENTICATION: "Authentication";
    NETWORK: "Network";
    RATE_LIMIT: "RateLimit";
    TIMEOUT: "Timeout";
    INVALID_RESPONSE: "InvalidResponse";
    RUNTIME: "Runtime";
}>;

export declare const FailureReason: Readonly<{
    LOGIN_REQUIRED: "auth.login_required";
    SESSION_EXPIRED: "auth.session_expired";
    CHALLENGE_REQUIRED: "auth.challenge_required";
    ENTITLEMENT_REQUIRED: "auth.entitlement_required";
    NOT_FOUND: "resource.not_found";
    GEO_BLOCKED: "resource.geo_blocked";
    COPYRIGHT_UNAVAILABLE: "resource.copyright_unavailable";
    INVALID_SETTING: "config.invalid_setting";
    RATE_LIMITED: "upstream.rate_limited";
    HTTP_ERROR: "upstream.http_error";
    PROTOCOL_CHANGED: "upstream.protocol_changed";
}>;

export declare const RecoveryAction: Readonly<{
    RELOGIN: "relogin";
    OPEN_SETTINGS: "open_settings";
    SWITCH_QUALITY: "switch_quality";
    UPDATE_PROVIDER: "update_provider";
    RETRY_LATER: "retry_later";
    NONE: "none";
}>;

export interface ProviderErrorOptions {
    category?: string;
    reason?: string;
    userMessage?: string;
    upstreamCode?: string;
    retryable?: boolean;
    retryAfterMs?: number;
    recoveryAction?: string;
}

/** Structured provider failure mapped onto the host's Problem envelope. */
export declare class ProviderError extends Error {
    readonly category: string;
    readonly reason?: string;
    readonly userMessage?: string;
    readonly upstreamCode?: string;
    readonly retryable?: boolean;
    readonly retryAfterMs?: number;
    readonly recoveryAction?: string;
    constructor(message: string, options?: ProviderErrorOptions);
}

/** Throw a structured provider failure. */
export declare function fail(category: string, message: string, options?: ProviderErrorOptions): never;

/** Report a non-fatal problem; never throws. */
export declare function reportProblem(context: Context, issue: DiagnosticIssue): void;
