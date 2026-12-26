import test from "node:test";
import assert from "node:assert/strict";
import {
  applyClampedDelta,
  classifyWriteTransition,
  computeCounterDelta,
  evaluateCounterEvent,
  sanitizeCounterEventId,
} from "./counterLogic.ts";

test("classifyWriteTransition detects CREATE, DELETE, UPDATE, and NOOP", () => {
  assert.equal(classifyWriteTransition(false, true), "CREATE");
  assert.equal(classifyWriteTransition(true, false), "DELETE");
  assert.equal(classifyWriteTransition(true, true), "UPDATE");
  assert.equal(classifyWriteTransition(false, false), "NOOP");
});

test("computeCounterDelta produces +1 on create, -1 on delete, 0 otherwise", () => {
  assert.equal(computeCounterDelta(false, true), 1);
  assert.equal(computeCounterDelta(true, false), -1);
  assert.equal(computeCounterDelta(true, true), 0);
  assert.equal(computeCounterDelta(false, false), 0);
});

test("applyClampedDelta clamps negative values and malformed inputs safely at 0", () => {
  assert.equal(applyClampedDelta(0, -1), 0);
  assert.equal(applyClampedDelta(5, -1), 4);
  assert.equal(applyClampedDelta(5, 1), 6);
  assert.equal(applyClampedDelta(undefined, 1), 1);
  assert.equal(applyClampedDelta(null, -1), 0);
  assert.equal(applyClampedDelta(Number.NaN, 1), 1);
});

test("evaluateCounterEvent enforces idempotency under duplicate deliveries and retries", () => {
  assert.deepEqual(evaluateCounterEvent(false, 1), {
    shouldApply: true,
    reason: "APPLY",
  });
  assert.deepEqual(evaluateCounterEvent(true, 1), {
    shouldApply: false,
    reason: "DUPLICATE_EVENT",
  });
  assert.deepEqual(evaluateCounterEvent(false, 0), {
    shouldApply: false,
    reason: "NO_DELTA",
  });
});

test("sanitizeCounterEventId produces safe bounded Firestore document IDs", () => {
  const id = sanitizeCounterEventId("evt/123:abc?def", "reel_views");
  assert.equal(id, "reel_views_evt_123_abc_def");
  const longId = sanitizeCounterEventId("x".repeat(300), "post_likes");
  assert.equal(longId.length, 180);
});
