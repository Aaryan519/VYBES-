import test from "node:test";
import assert from "node:assert/strict";
import {
  MAX_SCHEDULE_RETRIES,
  buildDailyInsightSnapshotDoc,
  computeStickerStatDelta,
  evaluateScheduledPostTransition,
  formatUtcDateId,
  sanitizeChannelTopic,
  shouldSendBroadcastFanout,
} from "./phase24Logic.ts";

test("evaluateScheduledPostTransition blocks early publishing", () => {
  const res = evaluateScheduledPostTransition({
    scheduleId: "sched_1",
    status: "SCHEDULED",
    scheduledForMs: 2_000,
    nowMs: 1_000,
    attemptCount: 0,
    targetPostExists: false,
  });
  assert.equal(res.action, "SKIP_NOT_DUE");
});

test("evaluateScheduledPostTransition publishes due scheduled post", () => {
  const res = evaluateScheduledPostTransition({
    scheduleId: "sched_2",
    status: "SCHEDULED",
    scheduledForMs: 1_000,
    nowMs: 1_500,
    attemptCount: 0,
    targetPostExists: false,
  });
  assert.equal(res.action, "PUBLISH");
  assert.equal(res.targetPostId, "sched_2");
});

test("evaluateScheduledPostTransition prevents duplicate publishing when target exists", () => {
  const res = evaluateScheduledPostTransition({
    scheduleId: "sched_3",
    status: "SCHEDULED",
    scheduledForMs: 1_000,
    nowMs: 1_500,
    attemptCount: 1,
    targetPostExists: true,
  });
  assert.equal(res.action, "SKIP_TERMINAL");
  assert.equal(res.reason, "target_post_already_exists");
});

test("evaluateScheduledPostTransition blocks terminal and max-retried docs", () => {
  assert.equal(
    evaluateScheduledPostTransition({
      scheduleId: "s4",
      status: "CANCELLED",
      scheduledForMs: 1_000,
      nowMs: 2_000,
      attemptCount: 0,
      targetPostExists: false,
    }).action,
    "SKIP_TERMINAL"
  );
  assert.equal(
    evaluateScheduledPostTransition({
      scheduleId: "s5",
      status: "FAILED",
      scheduledForMs: 1_000,
      nowMs: 2_000,
      attemptCount: MAX_SCHEDULE_RETRIES,
      targetPostExists: false,
    }).action,
    "SKIP_MAX_RETRIES"
  );
});

test("computeStickerStatDelta increments poll/quiz options and total safely", () => {
  const s1 = computeStickerStatDelta(0, [0, 0], "POLL", 1);
  assert.equal(s1.totalResponses, 1);
  assert.deepEqual(s1.optionCounts, [0, 1, 0, 0]);

  const s2 = computeStickerStatDelta(s1.totalResponses, s1.optionCounts, "QUESTION", -1);
  assert.equal(s2.totalResponses, 2);
  assert.deepEqual(s2.optionCounts, [0, 1, 0, 0]);
});

test("buildDailyInsightSnapshotDoc clamps negatives and formats UTC date id", () => {
  const doc = buildDailyInsightSnapshotDoc({
    dateId: formatUtcDateId(Date.UTC(2026, 11, 25, 12, 0, 0)),
    followersCount: 120,
    postsCount: -3,
    reelsCount: 4,
    totalLikes: 500,
    totalComments: 42,
    totalViews: 1900,
  });
  assert.equal(doc.dateId, "2026-12-25");
  assert.equal(doc.postsCount, 0);
  assert.equal(doc.followersCount, 120);
});

test("shouldSendBroadcastFanout enforces owner/mod and blocks deleted channels", () => {
  assert.equal(
    shouldSendBroadcastFanout({
      channelDeleted: true,
      ownerId: "owner1",
      moderatorUids: ["mod1"],
      senderId: "owner1",
    }),
    false
  );
  assert.equal(
    shouldSendBroadcastFanout({
      channelDeleted: false,
      ownerId: "owner1",
      moderatorUids: ["mod1"],
      senderId: "mod1",
    }),
    true
  );
  assert.equal(
    shouldSendBroadcastFanout({
      channelDeleted: false,
      ownerId: "owner1",
      moderatorUids: ["mod1"],
      senderId: "random",
    }),
    false
  );
  assert.equal(sanitizeChannelTopic("abc/123!"), "vybes_channel_abc_123_");
});
