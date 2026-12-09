import test from "node:test";
import assert from "node:assert/strict";
import { ApiError, createApiClient } from "../src/main/resources/static/js/api-client.mjs";

test("sends the API key only as a bearer header and disables ambient credentials and caching", async () => {
    let request;
    const client = createApiClient("private-token", async (url, options) => {
        request = { url, options };
        return { ok: true, status: 200, json: async () => ({ content: [] }) };
    });

    await client.listLinks(2, 50);

    assert.equal(request.url, "/api/v1/links?page=2&size=50");
    assert.equal(request.options.headers.get("Authorization"), "Bearer private-token");
    assert.equal(request.options.credentials, "omit");
    assert.equal(request.options.cache, "no-store");
    assert.equal(request.options.redirect, "error");
    assert.equal(request.options.body, undefined);
});

test("encodes aliases and sends link creation as JSON", async () => {
    const requests = [];
    const client = createApiClient("key", async (url, options) => {
        requests.push({ url, options });
        return { ok: true, status: 201, json: async () => ({ alias: "new-link" }) };
    });

    await client.createLink({ originalUrl: "https://example.com/" });
    await client.getStats("a/b");

    assert.equal(requests[0].options.headers.get("Content-Type"), "application/json");
    assert.equal(requests[0].options.body, JSON.stringify({ originalUrl: "https://example.com/" }));
    assert.equal(requests[1].url, "/api/v1/links/a%2Fb/stats");
});

test("surfaces API problem details and accepts no-content responses", async () => {
    const client = createApiClient("key", async () => ({
        ok: false,
        status: 403,
        json: async () => ({ detail: "Missing required scope: links:write" })
    }));

    await assert.rejects(client.createLink({ originalUrl: "https://example.com/" }), (error) => {
        assert.ok(error instanceof ApiError);
        assert.equal(error.status, 403);
        assert.equal(error.message, "Missing required scope: links:write");
        return true;
    });

    const noContentClient = createApiClient("key", async () => ({ ok: true, status: 204 }));
    assert.equal(await noContentClient.deactivateLink("abc"), null);
});

test("requires a non-empty API key", () => {
    assert.throws(() => createApiClient("  "), TypeError);
});
