/**
 * Emulator integration tests for VYBES Phase 2.3 / 2.4 server-side counter reconciliation.
 * Runs against the Firestore Emulator targeting the exact named database ID:
 *   ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854
 *
 * Exercises the exact exported transaction helpers from lib/counters.js:
 *  - Post likes create/delete + duplicate event delivery
 *  - Reel likes create/delete + retry idempotency
 *  - Post & Reel comment create/delete
 *  - Follow / unfollow dual-profile counter updates + duplicate delivery
 *  - Story views & Reel views create-once increments
 *  - Underflow clamping (never goes below 0)
 *  - Missing parent doc safely records marker without crashing
 */
const test = require("node:test");
const assert = require("node:assert/strict");
const admin = require("firebase-admin");
const { getFirestore } = require("firebase-admin/firestore");

const NAMED_DB_ID = "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";
process.env.VYBES_FIRESTORE_DATABASE_ID = NAMED_DB_ID;

const { reconcileSingleCounter, reconcileFollowEdge } = require("./lib/counters");

let db;

test.before(() => {
  if (!process.env.FIRESTORE_EMULATOR_HOST) {
    throw new Error("FIRESTORE_EMULATOR_HOST must be set (run via firebase emulators:exec)");
  }
  if (!admin.apps.length) {
    admin.initializeApp({ projectId: "demo-no-project" });
  }
  db = getFirestore(admin.app(), NAMED_DB_ID);
});

test.after(async () => {
  await Promise.all(admin.apps.map((app) => app.delete()));
});

test("Post likes: create, duplicate delivery, retry, delete, underflow clamp", async () => {
  const postRef = db.collection("posts").doc("p_int_1");
  await postRef.set({ likesCount: 0, commentsCount: 0 });

  const applied1 = await reconcileSingleCounter("evt_pl_1", "post_likes", postRef, "likesCount", false, true, db);
  const appliedDup = await reconcileSingleCounter("evt_pl_1", "post_likes", postRef, "likesCount", false, true, db);
  assert.equal(applied1, true);
  assert.equal(appliedDup, false);
  assert.equal((await postRef.get()).get("likesCount"), 1);

  const marker = await db.collection("counter_events").doc("post_likes_evt_pl_1").get();
  assert.equal(marker.exists, true);
  assert.equal(marker.get("delta"), 1);

  // Unlike + duplicate unlike + extra delete underflow check
  await reconcileSingleCounter("evt_pl_2", "post_likes", postRef, "likesCount", true, false, db);
  await reconcileSingleCounter("evt_pl_2", "post_likes", postRef, "likesCount", true, false, db);
  await reconcileSingleCounter("evt_pl_3", "post_likes", postRef, "likesCount", true, false, db);
  assert.equal((await postRef.get()).get("likesCount"), 0);
});

test("Reel likes, views, and comments: atomic reconciliation and duplicate suppression", async () => {
  const reelRef = db.collection("reels").doc("r_int_1");
  await reelRef.set({ likesCount: 0, commentsCount: 0, viewsCount: 0 });

  await reconcileSingleCounter("evt_rl_1", "reel_likes", reelRef, "likesCount", false, true, db);
  await reconcileSingleCounter("evt_rl_1", "reel_likes", reelRef, "likesCount", false, true, db);
  await reconcileSingleCounter("evt_rv_1", "reel_views", reelRef, "viewsCount", false, true, db);
  await reconcileSingleCounter("evt_rv_1", "reel_views", reelRef, "viewsCount", false, true, db);
  await reconcileSingleCounter("evt_rc_1", "reel_comments", reelRef, "commentsCount", false, true, db);
  await reconcileSingleCounter("evt_rc_2", "reel_comments", reelRef, "commentsCount", false, true, db);
  await reconcileSingleCounter("evt_rc_3", "reel_comments", reelRef, "commentsCount", true, false, db);

  const snap = await reelRef.get();
  assert.equal(snap.get("likesCount"), 1);
  assert.equal(snap.get("viewsCount"), 1);
  assert.equal(snap.get("commentsCount"), 1);
});

test("Post comments & story views + missing parent doc safety", async () => {
  const postRef = db.collection("posts").doc("p_int_c");
  const storyRef = db.collection("stories").doc("s_int_v");
  const missingRef = db.collection("posts").doc("p_deleted_missing");
  await postRef.set({ commentsCount: 0 });
  await storyRef.set({ viewersCount: 0 });

  await reconcileSingleCounter("evt_pc_1", "post_comments", postRef, "commentsCount", false, true, db);
  await reconcileSingleCounter("evt_pc_2", "post_comments", postRef, "commentsCount", true, false, db);
  await reconcileSingleCounter("evt_sv_1", "story_viewers", storyRef, "viewersCount", false, true, db);
  await reconcileSingleCounter("evt_sv_1", "story_viewers", storyRef, "viewersCount", false, true, db);

  const missingApplied = await reconcileSingleCounter("evt_miss_1", "post_likes", missingRef, "likesCount", false, true, db);
  assert.equal(missingApplied, false);
  const missMarker = await db.collection("counter_events").doc("post_likes_evt_miss_1").get();
  assert.equal(missMarker.get("skippedMissingParent"), true);

  assert.equal((await postRef.get()).get("commentsCount"), 0);
  assert.equal((await storyRef.get()).get("viewersCount"), 1);
});

test("Follow / unfollow dual-profile reconciliation + duplicate event + underflow clamp", async () => {
  const aliceRef = db.collection("public_profiles").doc("int_alice");
  const bobRef = db.collection("public_profiles").doc("int_bob");
  await aliceRef.set({ followersCount: 0, followingCount: 0 });
  await bobRef.set({ followersCount: 0, followingCount: 0 });

  const f1 = await reconcileFollowEdge("evt_fw_1", "int_alice", "int_bob", false, true, db);
  const f1Dup = await reconcileFollowEdge("evt_fw_1", "int_alice", "int_bob", false, true, db);
  assert.equal(f1, true);
  assert.equal(f1Dup, false);
  assert.equal((await aliceRef.get()).get("followingCount"), 1);
  assert.equal((await bobRef.get()).get("followersCount"), 1);

  // Unfollow + extra unfollow clamps cleanly at 0
  await reconcileFollowEdge("evt_fw_2", "int_alice", "int_bob", true, false, db);
  await reconcileFollowEdge("evt_fw_3", "int_alice", "int_bob", true, false, db);
  assert.equal((await aliceRef.get()).get("followingCount"), 0);
  assert.equal((await bobRef.get()).get("followersCount"), 0);
});
