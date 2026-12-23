import test from "node:test";
import assert from "node:assert/strict";
import {
  ALL_PERMISSIONS,
  filterAllowedPermissions,
  isValidInviteAcceptance,
  shouldDeliverNotification,
  chunkArray,
} from "./guards.ts";

test("filterAllowedPermissions strips unknown or elevated strings", () => {
  const res = filterAllowedPermissions([
    "manage_music",
    "super_root_hack",
    "manage_music",
    123,
    "view_analytics",
  ]);
  assert.deepEqual(res, ["manage_music", "view_analytics"]);
  assert.ok(ALL_PERMISSIONS.includes("manage_team"));
});

test("isValidInviteAcceptance enforces verified email, status, expiry, role, and match", () => {
  const now = 1_000_000;
  const base = {
    status: "PENDING",
    email: "mod@vybes.app",
    expiresAtMs: now + 60_000,
    role: "MODERATOR",
  };
  assert.deepEqual(isValidInviteAcceptance(base, "MOD@vybes.app", true, now), { ok: true });
  assert.equal(isValidInviteAcceptance(base, "mod@vybes.app", false, now).ok, false);
  assert.equal(isValidInviteAcceptance(base, "attacker@vybes.app", true, now).ok, false);
  assert.equal(isValidInviteAcceptance(base, "mod@vybes.app", true, now + 120_000).ok, false);
  assert.equal(
    isValidInviteAcceptance({ ...base, status: "ACCEPTED" }, "mod@vybes.app", true, now).ok,
    false
  );
  assert.equal(
    isValidInviteAcceptance({ ...base, role: "SUPER_ADMIN" }, "mod@vybes.app", true, now).ok,
    false
  );
});

test("shouldDeliverNotification honors disabled categories while preserving security & invites", () => {
  const prefs = {
    notifyLikes: false,
    notifyComments: true,
    notifyMessages: false,
    notifyFollows: false,
    notifyStories: false,
    notifyRequests: false,
  };
  assert.equal(shouldDeliverNotification("LIKE", prefs), false);
  assert.equal(shouldDeliverNotification("COMMENT", prefs), true);
  assert.equal(shouldDeliverNotification("MESSAGE", prefs), false);
  assert.equal(shouldDeliverNotification("FOLLOW", prefs), false);
  assert.equal(shouldDeliverNotification("STORY", prefs), false);
  assert.equal(shouldDeliverNotification("REQUEST", prefs), false);
  // Security & team invites ALWAYS deliver regardless of muted social prefs
  assert.equal(shouldDeliverNotification("SECURITY", prefs), true);
  assert.equal(shouldDeliverNotification("TEAM_INVITE", prefs), true);
});

test("chunkArray splits large deletions safely below Firestore batch limit", () => {
  const items = Array.from({ length: 950 }, (_, i) => i);
  const chunks = chunkArray(items, 400);
  assert.equal(chunks.length, 3);
  assert.equal(chunks[0].length, 400);
  assert.equal(chunks[1].length, 400);
  assert.equal(chunks[2].length, 150);
});
