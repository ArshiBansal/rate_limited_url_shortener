import test from "node:test";
import assert from "node:assert/strict";
import { createQrMatrix } from "../src/main/resources/static/js/qr-code.mjs";

test("generates a square QR matrix with finder patterns and a quiet-zone-independent core", () => {
    const matrix = createQrMatrix("https://s.t/a");

    assert.equal(matrix.length, 21);
    assert.ok(matrix.every((row) => row.length === 21));
    assert.deepEqual(matrix.slice(0, 7).map((row) => row.slice(0, 7)), [
        [true, true, true, true, true, true, true],
        [true, false, false, false, false, false, true],
        [true, false, true, true, true, false, true],
        [true, false, true, true, true, false, true],
        [true, false, true, true, true, false, true],
        [true, false, false, false, false, false, true],
        [true, true, true, true, true, true, true]
    ]);
});

test("uses larger QR versions for longer URLs and supports version information", () => {
    const matrix = createQrMatrix(`https://sho.rt/${"a".repeat(120)}`);
    assert.equal(matrix.length, 45);
    assert.ok(matrix[0].length === 45);
});

test("rejects empty and over-capacity inputs", () => {
    assert.throws(() => createQrMatrix(""), TypeError);
    assert.throws(() => createQrMatrix(`https://sho.rt/${"a".repeat(260)}`), RangeError);
});

test("encodes UTF-8 URL content", () => {
    const matrix = createQrMatrix("https://sho.rt/café");
    assert.equal(matrix.length, 25);
});

test("supports the maximum 271-byte URL in version 10", () => {
    const matrix = createQrMatrix(`https://s.t/${"a".repeat(259)}`);
    assert.equal(matrix.length, 57);
});
