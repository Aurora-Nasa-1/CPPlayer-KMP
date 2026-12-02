import { test, describe } from "node:test";
import assert from "node:assert/strict";
import { decodeBase64Url, defineProvider, encodeBase64Url, fail, FailureReason, ProviderError, RecoveryAction } from "./index.mjs";
import schema from "../../provider-contract/schema.mjs";
import { providerMethods } from "./methods.generated.mjs";

describe("KMP SDK author helper", () => {
test("Base64URL helpers preserve signed binary bytes without padding", () => {
    for (const bytes of [[], [-1], [-5, -1], [-5, -1, -17], [-5, -1, -17, 0]]) {
        const reference = Buffer.from(bytes);
        const text = reference.toString("base64url");
        assert.equal(encodeBase64Url(Int8Array.from(bytes)), text);
        assert.deepEqual(decodeBase64Url(text), Uint8Array.from(reference));
    }
    for (const text of ["Y", "YR", "_x", "YQ==", "YWJj\n", "+/8"])
        assert.throws(() => decodeBase64Url(text), TypeError);
});
test("business provider remains the supplied object", () => {
    const provider = { capabilities: ["tracks.get"], async get(request) { return { id: request.id }; } };
    assert.equal(defineProvider(provider), provider);
});
test("capability without its method is rejected", () => {
    assert.throws(() => defineProvider({ capabilities: ["tracks.resolve"] }), TypeError);
});
test("fail throws a structured ProviderError and normalizes category keys", () => {
    assert.throws(
        () => fail("RATE_LIMIT", "too many", {
            reason: FailureReason.RATE_LIMITED,
            retryable: true,
            retryAfterMs: 1500,
            recoveryAction: RecoveryAction.RETRY_LATER,
        }),
        (error) => error instanceof ProviderError &&
            error.category === "RateLimit" &&
            error.reason === "upstream.rate_limited" &&
            error.retryable === true &&
            error.retryAfterMs === 1500 &&
            error.recoveryAction === "retry_later",
    );
    assert.throws(() => fail("NotARealCategory", "x"), (error) => error.category === "Runtime");
    assert.throws(() => fail("Network", "x", { retryAfterMs: -1 }), (error) => error.retryAfterMs === undefined);
});
test("recommendation capabilities require their typed methods", () => {
    assert.throws(() => defineProvider({ capabilities: ["recommendations.songs"] }), TypeError);
    assert.throws(() => defineProvider({ capabilities: ["recommendations.playlists"] }), TypeError);
    assert.throws(() => defineProvider({ capabilities: ["recommendations.personalizedPlaylists"] }), TypeError);
    assert.throws(() => defineProvider({ capabilities: ["recommendations.topPlaylists"] }), TypeError);
    assert.throws(() => defineProvider({ capabilities: ["recommendations.highqualityPlaylists"] }), TypeError);
    assert.doesNotThrow(() => defineProvider({
        capabilities: [
            "recommendations.songs", "recommendations.playlists", "recommendations.personalizedPlaylists",
            "recommendations.topPlaylists", "recommendations.highqualityPlaylists"
        ],
        async getRecommendedSongs() { return { items: [] }; },
        async getRecommendedPlaylists() { return { items: [] }; },
        async getPersonalizedPlaylists() { return { items: [] }; },
        async getTopPlaylists() { return { items: [] }; },
        async getHighqualityPlaylists() { return { items: [] }; }
    }));
});
test("discovery capabilities require their typed methods", () => {
    const pairs = [
        ["recommendations.newSongs", "getPersonalizedNewSongs"],
        ["discovery.banners", "getBanners"],
        ["discovery.rankings", "getRankings"],
        ["discovery.newAlbums", "getNewAlbums"],
        ["discovery.topSongs", "getTopSongs"],
        ["discovery.hotArtists", "getHotArtists"]
    ];
    for (const [capability] of pairs)
        assert.throws(() => defineProvider({ capabilities: [capability] }), TypeError);
    const provider = { capabilities: pairs.map(([capability]) => capability) };
    for (const [, method] of pairs) provider[method] = async () => ({ items: [] });
    assert.doesNotThrow(() => defineProvider(provider));
});
test("unknown capabilities are forward compatible", () => {
    assert.deepEqual(defineProvider({ capabilities: ["future.discovery"] }).capabilities, ["future.discovery"]);
});
test("every generated capability requires exactly its declared typed method", () => {
    const operations = Object.entries(schema.operations).filter(([, op]) => op.capability);
    assert.equal(Object.keys(providerMethods).length, operations.length);
    for (const [name, operation] of operations) {
        assert.equal(providerMethods[operation.capability], name);
        assert.throws(() => defineProvider({ capabilities: [operation.capability] }), TypeError, name);
        const provider = { capabilities: [operation.capability], [name]: async () => ({}) };
        assert.equal(defineProvider(provider), provider, name);
    }
    const tags = Object.values(schema.operations).map(op => op.tag);
    assert.equal(new Set(tags).size, tags.length);
});
test("undefined capabilities do not silently enable everything", () => {
    assert.throws(() => defineProvider({}), TypeError);
});
test("async authentication preserves typed country code and challenge result", async () => {
    const request = { action: "login.phone", phone: "447361501642", countryCode: "44", md5: false };
    const challenge = {
        success: false,
        status: 201,
        challenge: true,
        verifyUrl: "https://verify.example.test/session"
    };
    let received;
    const provider = defineProvider({
        capabilities: ["auth.actions"],
        async authenticate(input) {
            received = input;
            await Promise.resolve();
            return challenge;
        }
    });

    assert.equal(await provider.authenticate(request, {}), challenge);
    assert.deepEqual(received, request);
});
test("getCurrentAccount preserves optional accountType and expiresAtEpochMs", async () => {
    const session = {
        loggedIn: true,
        userId: "user-001",
        nickname: "VIP Listener",
        avatarUrl: "https://example.test/avatar.png",
        accountType: "黑胶VIP",
        expiresAtEpochMs: 1893456000000
    };
    const provider = defineProvider({
        capabilities: ["accounts.session"],
        async getCurrentAccount() {
            return session;
        }
    });

    assert.deepEqual(await provider.getCurrentAccount({ value: new Int8Array(0) }, {}), session);
});
});
