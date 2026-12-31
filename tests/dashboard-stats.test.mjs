import test from "node:test";
import assert from "node:assert/strict";
import { isCurrentStatsRequest } from "../src/main/resources/static/js/stats-request.mjs";

test("a stale stats request cannot override a newer selection or its loading state", () => {
    const client = {};
    const state = {
        client,
        generation: 4,
        statsRequestId: 2
    };

    assert.equal(isCurrentStatsRequest(state, client, 4, 1), false);
    assert.equal(isCurrentStatsRequest(state, client, 4, 2), true);
});

test("stats requests from an older client generation are stale", () => {
    const client = {};
    const state = {
        client: {},
        generation: 5,
        statsRequestId: 3
    };

    assert.equal(isCurrentStatsRequest(state, client, 4, 3), false);
});
