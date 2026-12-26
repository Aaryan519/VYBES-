/**
 * Emulator integration tests for VYBES Phase 3.2 server-authoritative calling.
 * Targets the exact named Firestore database:
 *   ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854
 *
 * Exercises compiled lib/calls.js *Core handlers with a TEST-ONLY fake token signer
 * and FCM spy injected via deps (never used in production execution paths).
 */
const test = require("node:test");
const assert = require("node:assert/strict");
const admin = require("firebase-admin");
const { getFirestore } = require("firebase-admin/firestore");

const NAMED_DB_ID = "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";
process.env.VYBES_FIRESTORE_DATABASE_ID = NAMED_DB_ID;

const {
  initiateCallCore,
  respondToCallCore,
  joinCallCore,
  leaveCallCore,
  endCallCore,
  refreshCallTokenCore,
  cleanupStaleCallsCore,
} = require("./lib/calls");

let db;
let fcmLog = [];
let fakeClockMs = 1_766_680_000_000;

function makeTestDeps(overrides = {}) {
  const fakeSigner = {
    mintParticipantToken(req) {
      return {
        provider: "LIVEKIT",
        url: "wss://test-only.example.invalid",
        token: `TEST_ONLY_JWT_${req.identity}_${req.roomName}_${req.nowEpochSec}`,
        roomName: req.roomName,
        identity: req.identity,
        expiresAtEpochSec: req.nowEpochSec + 900,
      };
    },
  };

  return {
    db,
    nowMs: () => fakeClockMs,
    tokenSigner: fakeSigner,
    fcmSender: async (uids, spec, options) => {
      let deliveredUids = uids;
      let skippedPref = 0;
      if (options?.checkNotifyPref) {
        deliveredUids = [];
        for (const u of uids) {
          const snap = await db.collection("users").doc(u).get();
          if (snap.exists && snap.get("notifyCalls") === false) {
            skippedPref += 1;
          } else {
            deliveredUids.push(u);
          }
        }
      }
      fcmLog.push({ uids: deliveredUids, skippedPref, spec });
      return { sent: deliveredUids.length, skippedPref, invalidTokensRemoved: 0 };
    },
    ...overrides,
  };
}

async function seedUser(uid, { displayName = uid, suspended = false, blockedUids = [], notifyCalls = true } = {}) {
  await db.collection("public_profiles").doc(uid).set({
    userId: uid,
    displayName,
    username: uid,
    avatarUrl: "",
    suspended,
  });
  await db.collection("users").doc(uid).set({
    userId: uid,
    displayName,
    blockedUids,
    notifyCalls,
  });
}

async function seedConversation(id, memberUids, { groupChat = false, isRequest = false, requestStatus = "ACCEPTED" } = {}) {
  await db.collection("conversations").doc(id).set({
    id,
    memberUids,
    groupChat,
    isRequest,
    requestStatus,
  });
}

async function clearCollection(name) {
  const snap = await db.collection(name).get();
  if (snap.empty) return;
  const batch = db.batch();
  snap.docs.forEach((d) => batch.delete(d.ref));
  await batch.commit();
}

test.before(() => {
  if (!process.env.FIRESTORE_EMULATOR_HOST) {
    throw new Error("FIRESTORE_EMULATOR_HOST must be set (run via firebase emulators:exec)");
  }
  if (!admin.apps.length) {
    admin.initializeApp({ projectId: "demo-no-project" });
  }
  db = getFirestore(admin.app(), NAMED_DB_ID);
});

test.beforeEach(async () => {
  fcmLog = [];
  fakeClockMs += 120_000;
  await Promise.all([
    clearCollection("call_locks"),
    clearCollection("call_rate_limits"),
    clearCollection("calls"),
  ]);
});

test.after(async () => {
  await Promise.all(admin.apps.map((app) => app.delete()));
});

test("Direct call happy path: initiate -> accept -> join -> refresh -> leave; no token stored", async () => {
  await seedUser("d_alice", { displayName: "Alice" });
  await seedUser("d_bob", { displayName: "Bob" });
  await seedConversation("conv_direct_1", ["d_alice", "d_bob"]);
  const deps = makeTestDeps();

  const init = await initiateCallCore("d_alice", { conversationId: "conv_direct_1", callType: "VIDEO" }, deps);
  assert.equal(init.ok, true);
  assert.equal(init.state, "RINGING");
  assert.equal(init.mode, "DIRECT");
  assert.equal("roomName" in init, false);

  // Verify data-only CALL_INVITE FCM with no notification block and no secret/token
  assert.equal(fcmLog.length, 1);
  assert.equal("notification" in fcmLog[0].spec, false);
  assert.equal(fcmLog[0].spec.data.type, "CALL_INVITE");
  assert.deepEqual(fcmLog[0].uids, ["d_bob"]);

  const accept = await respondToCallCore("d_bob", { callId: init.callId, action: "ACCEPT" }, deps);
  assert.equal(accept.state, "CONNECTING");

  // Duplicate accept is idempotent
  const dupAccept = await respondToCallCore("d_bob", { callId: init.callId, action: "ACCEPT" }, deps);
  assert.equal(dupAccept.idempotent, true);

  fakeClockMs += 2_000;
  const joined = await joinCallCore("d_bob", { callId: init.callId }, deps);
  assert.equal(joined.state, "ACTIVE");
  assert.equal(joined.media.identity, "d_bob");
  assert.ok(joined.media.token.startsWith("TEST_ONLY_JWT_d_bob_"));

  // Token must NOT exist anywhere in the call doc or FCM payloads
  const callDoc = (await db.collection("calls").doc(init.callId).get()).data();
  assert.equal(JSON.stringify(callDoc).includes(joined.media.token), false);
  assert.equal(JSON.stringify(fcmLog).includes(joined.media.token), false);

  fakeClockMs += 5_000;
  const refreshed = await refreshCallTokenCore("d_bob", { callId: init.callId }, deps);
  assert.equal(refreshed.media.identity, "d_bob");

  fakeClockMs += 10_000;
  const left = await leaveCallCore("d_bob", { callId: init.callId }, deps);
  assert.equal(left.state, "ENDED");
  assert.equal(left.endReason, "COMPLETED");
  assert.equal(left.durationSec, 15);

  // Duplicate leave is idempotent
  const dupLeave = await leaveCallCore("d_bob", { callId: init.callId }, deps);
  assert.equal(dupLeave.idempotent, true);

  // Lock released & call_events written once per member without roomName/tokens
  assert.equal((await db.collection("call_locks").doc("conv_direct_1").get()).exists, false);
  const aliceEvent = await db.collection("users").doc("d_alice").collection("call_events").doc(init.callId).get();
  const bobEvent = await db.collection("users").doc("d_bob").collection("call_events").doc(init.callId).get();
  assert.equal(aliceEvent.exists, true);
  assert.equal(bobEvent.exists, true);
  assert.equal("roomName" in aliceEvent.data(), false);
  assert.equal(aliceEvent.get("ownerId"), "d_alice");
  assert.equal(aliceEvent.get("peerId"), "d_bob");
  assert.equal(aliceEvent.get("outgoing"), true);
  assert.equal(aliceEvent.get("finalState"), "ENDED");
  assert.equal(aliceEvent.get("durationSec"), 15);
  assert.equal(bobEvent.get("ownerId"), "d_bob");
  assert.equal(bobEvent.get("peerId"), "d_alice");
  assert.equal(bobEvent.get("outgoing"), false);

  // Terminal immutability: cannot accept, join, or refresh ended call
  await assert.rejects(() => respondToCallCore("d_bob", { callId: init.callId, action: "ACCEPT" }, deps));
  await assert.rejects(() => joinCallCore("d_alice", { callId: init.callId }, deps));
  await assert.rejects(() => refreshCallTokenCore("d_bob", { callId: init.callId }, deps));
});

test("Group call: 3 participants, partial leave keeps ACTIVE, last leave ends ALL_PARTICIPANTS_LEFT", async () => {
  await seedUser("g_a");
  await seedUser("g_b");
  await seedUser("g_c");
  await seedConversation("conv_grp_1", ["g_a", "g_b", "g_c"], { groupChat: true });
  const deps = makeTestDeps();

  const init = await initiateCallCore("g_a", { conversationId: "conv_grp_1", callType: "AUDIO" }, deps);
  await respondToCallCore("g_b", { callId: init.callId, action: "ACCEPT" }, deps);
  await joinCallCore("g_b", { callId: init.callId }, deps);
  await respondToCallCore("g_c", { callId: init.callId, action: "ACCEPT" }, deps);
  const cJoin = await joinCallCore("g_c", { callId: init.callId }, deps);
  assert.equal(cJoin.state, "ACTIVE");

  // Non-host cannot end group call for everyone
  await assert.rejects(() => endCallCore("g_b", { callId: init.callId }, deps), /Only the host/);

  // g_b leaves -> stays ACTIVE with g_a, g_c
  const bLeave = await leaveCallCore("g_b", { callId: init.callId }, deps);
  assert.equal(bLeave.state, "ACTIVE");
  assert.deepEqual(bLeave.activeParticipantIds.sort(), ["g_a", "g_c"]);

  // g_c leaves -> stays ACTIVE with g_a (1 joined remains)
  const cLeave = await leaveCallCore("g_c", { callId: init.callId }, deps);
  assert.equal(cLeave.state, "ACTIVE");
  assert.deepEqual(cLeave.activeParticipantIds, ["g_a"]);

  // Last participant g_a leaves -> ends ALL_PARTICIPANTS_LEFT
  const aLeave = await leaveCallCore("g_a", { callId: init.callId }, deps);
  assert.equal(aLeave.state, "ENDED");
  assert.equal(aLeave.endReason, "ALL_PARTICIPANTS_LEFT");
  assert.equal((await db.collection("call_locks").doc("conv_grp_1").get()).exists, false);
});

test("Group host endCall and partial vs full decline semantics", async () => {
  await seedUser("gd_a");
  await seedUser("gd_b");
  await seedUser("gd_c");
  await seedConversation("conv_grp_decl", ["gd_a", "gd_b", "gd_c"], { groupChat: true });
  const deps = makeTestDeps();

  const init1 = await initiateCallCore("gd_a", { conversationId: "conv_grp_decl", callType: "AUDIO" }, deps);
  const d1 = await respondToCallCore("gd_b", { callId: init1.callId, action: "DECLINE" }, deps);
  assert.equal(d1.state, "RINGING"); // g_c still ringing
  const d2 = await respondToCallCore("gd_c", { callId: init1.callId, action: "DECLINE" }, deps);
  assert.equal(d2.state, "DECLINED");
  assert.equal((await db.collection("call_locks").doc("conv_grp_decl").get()).exists, false);

  // New call ended directly by host
  const init2 = await initiateCallCore("gd_a", { conversationId: "conv_grp_decl", callType: "VIDEO" }, deps);
  await respondToCallCore("gd_b", { callId: init2.callId, action: "ACCEPT" }, deps);
  await joinCallCore("gd_b", { callId: init2.callId }, deps);
  // Group late DECLINE while ACTIVE marks only gd_c DECLINED without changing call state
  const lateGroupDecline = await respondToCallCore("gd_c", { callId: init2.callId, action: "DECLINE" }, deps);
  assert.equal(lateGroupDecline.state, "ACTIVE");
  assert.equal(lateGroupDecline.participantStatus, "DECLINED");
  assert.equal((await db.collection("calls").doc(init2.callId).get()).get("state"), "ACTIVE");

  const hostEnd = await endCallCore("gd_a", { callId: init2.callId }, deps);
  assert.equal(hostEnd.state, "ENDED");
  assert.equal(hostEnd.endReason, "HOST_ENDED");
  const dupEnd = await endCallCore("gd_a", { callId: init2.callId }, deps);
  assert.equal(dupEnd.idempotent, true);
});

test("Authorization denials, notifyCalls preference, and missing secrets fail closed", async () => {
  await seedUser("u_ok");
  await seedUser("u_muted", { notifyCalls: false });
  await seedUser("u_susp", { suspended: true });
  await seedUser("u_blk_target", { blockedUids: ["u_ok"] });
  await seedConversation("c_muted", ["u_ok", "u_muted"]);
  await seedConversation("c_susp", ["u_ok", "u_susp"]);
  await seedConversation("c_blk", ["u_ok", "u_blk_target"]);
  await seedConversation("c_pend", ["u_ok", "u_muted"], { isRequest: true, requestStatus: "PENDING" });
  await seedConversation("c_decl", ["u_ok", "u_muted"], { requestStatus: "DECLINED" });

  const deps = makeTestDeps();

  await assert.rejects(() => initiateCallCore(undefined, { conversationId: "c_muted", callType: "AUDIO" }, deps));
  await assert.rejects(() => initiateCallCore("outsider", { conversationId: "c_muted", callType: "AUDIO" }, deps));
  await assert.rejects(() => initiateCallCore("u_ok", { conversationId: "c_susp", callType: "AUDIO" }, deps));
  await assert.rejects(() => initiateCallCore("u_ok", { conversationId: "c_blk", callType: "AUDIO" }, deps));
  await assert.rejects(() => initiateCallCore("u_ok", { conversationId: "c_pend", callType: "AUDIO" }, deps));
  await assert.rejects(() => initiateCallCore("u_ok", { conversationId: "c_decl", callType: "AUDIO" }, deps));

  // notifyCalls: false suppresses CALL_INVITE FCM while call still creates
  const init = await initiateCallCore("u_ok", { conversationId: "c_muted", callType: "AUDIO" }, deps);
  assert.equal(fcmLog[0].uids.length, 0);
  assert.equal(fcmLog[0].skippedPref, 1);

  // Unauthorized token refresh rejected (not joined yet)
  await assert.rejects(() => refreshCallTokenCore("u_muted", { callId: init.callId }, deps));

  // Missing LiveKit secrets (no tokenSigner injected) fails closed
  const noSecretDeps = { ...deps, tokenSigner: undefined };
  await assert.rejects(() => joinCallCore("u_muted", { callId: init.callId }, noSecretDeps), /not configured/i);
  await assert.rejects(() => refreshCallTokenCore("u_ok", { callId: init.callId }, noSecretDeps), /not configured/i);

  // Verify call stayed RINGING after failed join attempt
  assert.equal((await db.collection("calls").doc(init.callId).get()).get("state"), "RINGING");
});

test("Concurrency: duplicate initiateCall, simultaneous accept+cancel, concurrent group leaves", async () => {
  await seedUser("cc_a");
  await seedUser("cc_b");
  await seedUser("cc_c");
  await seedConversation("conv_cc_direct", ["cc_a", "cc_b"]);
  await seedConversation("conv_cc_group", ["cc_a", "cc_b", "cc_c"], { groupChat: true });
  const deps = makeTestDeps();

  // Simultaneous initiateCall on same conversation -> strictly one succeeds
  const initResults = await Promise.allSettled([
    initiateCallCore("cc_a", { conversationId: "conv_cc_direct", callType: "AUDIO" }, deps),
    initiateCallCore("cc_b", { conversationId: "conv_cc_direct", callType: "AUDIO" }, deps),
  ]);
  const successes = initResults.filter((r) => r.status === "fulfilled");
  const failures = initResults.filter((r) => r.status === "rejected");
  assert.equal(successes.length, 1);
  assert.equal(failures.length, 1);
  const callId = successes[0].value.callId;
  const caller = successes[0].value.invitedUids[0] === "cc_b" ? "cc_a" : "cc_b";
  const callee = caller === "cc_a" ? "cc_b" : "cc_a";

  // Simultaneous accept vs cancel -> never ends in corrupted state
  await Promise.allSettled([
    respondToCallCore(callee, { callId, action: "ACCEPT" }, deps),
    endCallCore(caller, { callId }, deps),
  ]);
  const finalDirect = (await db.collection("calls").doc(callId).get()).get("state");
  assert.equal(["CANCELLED", "ENDED"].includes(finalDirect), true);
  assert.equal((await db.collection("call_locks").doc("conv_cc_direct").get()).exists, false);

  // Concurrent leaves in 3-user group call -> ends cleanly with empty activeParticipantIds
  const grp = await initiateCallCore("cc_a", { conversationId: "conv_cc_group", callType: "VIDEO" }, deps);
  await respondToCallCore("cc_b", { callId: grp.callId, action: "ACCEPT" }, deps);
  await joinCallCore("cc_b", { callId: grp.callId }, deps);
  await respondToCallCore("cc_c", { callId: grp.callId, action: "ACCEPT" }, deps);
  await joinCallCore("cc_c", { callId: grp.callId }, deps);
  await Promise.all([
    leaveCallCore("cc_a", { callId: grp.callId }, deps),
    leaveCallCore("cc_b", { callId: grp.callId }, deps),
    leaveCallCore("cc_c", { callId: grp.callId }, deps),
  ]);
  const finalGrpSnap = await db.collection("calls").doc(grp.callId).get();
  assert.equal(finalGrpSnap.get("state"), "ENDED");
  assert.equal(finalGrpSnap.get("endReason"), "ALL_PARTICIPANTS_LEFT");
  assert.deepEqual(finalGrpSnap.get("activeParticipantIds"), []);
  assert.equal((await db.collection("call_locks").doc("conv_cc_group").get()).exists, false);
});

test("cleanupStaleCallsCore: expires RINGING->MISSED, spares ACTIVE & terminal, idempotent", async () => {
  await seedUser("st_a");
  await seedUser("st_b");
  await seedConversation("conv_st_1", ["st_a", "st_b"]);
  await seedConversation("conv_st_2", ["st_a", "st_b"]);
  const deps = makeTestDeps();

  const expired = await initiateCallCore("st_a", { conversationId: "conv_st_1", callType: "AUDIO", ringTimeoutMs: 15_000 }, deps);
  const active = await initiateCallCore("st_a", { conversationId: "conv_st_2", callType: "VIDEO" }, deps);
  await respondToCallCore("st_b", { callId: active.callId, action: "ACCEPT" }, deps);
  await joinCallCore("st_b", { callId: active.callId }, deps);

  // Advance clock past expired call's timeout
  fakeClockMs += 20_000;
  const run1 = await cleanupStaleCallsCore(deps);
  assert.equal(run1.transitioned, 1);

  const expSnap = await db.collection("calls").doc(expired.callId).get();
  assert.equal(expSnap.get("state"), "MISSED");
  assert.equal(expSnap.get("endReason"), "RING_TIMEOUT");
  assert.equal((await db.collection("call_locks").doc("conv_st_1").get()).exists, false);

  // Active call untouched and its lock preserved
  assert.equal((await db.collection("calls").doc(active.callId).get()).get("state"), "ACTIVE");
  assert.equal((await db.collection("call_locks").doc("conv_st_2").get()).exists, true);

  // Repeated cleanup is strictly idempotent
  const run2 = await cleanupStaleCallsCore(deps);
  assert.equal(run2.transitioned, 0);

  // call_events written once
  const ev = await db.collection("users").doc("st_a").collection("call_events").doc(expired.callId).get();
  assert.equal(ev.exists, true);
  assert.equal(ev.get("finalState"), "MISSED");
  assert.equal(ev.get("endReason"), "RING_TIMEOUT");
  assert.equal(ev.get("ownerId"), "st_a");
  assert.equal(ev.get("outgoing"), true);
});

test("Phase 3.4 regressions: direct join bypass, direct callee endCall, and atomic token failure rollback", async () => {
  await seedUser("rg_a");
  await seedUser("rg_b");
  await seedConversation("conv_rg_1", ["rg_a", "rg_b"]);
  const deps = makeTestDeps();

  const call = await initiateCallCore("rg_a", { conversationId: "conv_rg_1", callType: "AUDIO" }, deps);

  // 1. Direct callee cannot endCall while RINGING
  await assert.rejects(() => endCallCore("rg_b", { callId: call.callId }, deps), /DECLINE/i);
  assert.equal((await db.collection("calls").doc(call.callId).get()).get("state"), "RINGING");

  // 2. Non-host cannot bypass respondToCall(ACCEPT) by calling joinCall directly while RINGING
  await assert.rejects(() => joinCallCore("rg_b", { callId: call.callId }, deps), /respondToCall/i);
  assert.equal((await db.collection("calls").doc(call.callId).get()).get("state"), "RINGING");

  // 3. Token minting failure during joinCall aborts transaction cleanly (no stuck JOINED/ACTIVE state)
  await respondToCallCore("rg_b", { callId: call.callId, action: "ACCEPT" }, deps);
  const throwingSignerDeps = makeTestDeps({
    tokenSigner: {
      mintParticipantToken() {
        throw new Error("simulated signer outage");
      },
    },
  });
  await assert.rejects(() => joinCallCore("rg_b", { callId: call.callId }, throwingSignerDeps));
  // State must remain CONNECTING (not ACTIVE) and no invalid token returned
  assert.equal((await db.collection("calls").doc(call.callId).get()).get("state"), "CONNECTING");

  // 4. Empty token returned also aborts transaction cleanly
  const emptyTokenDeps = makeTestDeps({
    tokenSigner: {
      mintParticipantToken(req) {
        return {
          provider: "LIVEKIT",
          url: "wss://test-only.example.invalid",
          token: "   ",
          roomName: req.roomName,
          identity: req.identity,
          expiresAtEpochSec: req.nowEpochSec + 900,
        };
      },
    },
  });
  await assert.rejects(() => joinCallCore("rg_b", { callId: call.callId }, emptyTokenDeps));
  assert.equal((await db.collection("calls").doc(call.callId).get()).get("state"), "CONNECTING");

  // 5. Host pre-join with failing signer must NOT leave invalid state or advance RINGING
  await seedConversation("conv_rg_2", ["rg_a", "rg_b"]);
  const call2 = await initiateCallCore("rg_a", { conversationId: "conv_rg_2", callType: "AUDIO" }, deps);
  await db.collection("calls").doc(call2.callId).collection("participants").doc("rg_b").set({
    callId: call2.callId,
    userId: "rg_b",
    displayName: "rg_b",
    avatarUrl: "",
    role: "PARTICIPANT",
    status: "RINGING",
    muted: false,
    videoEnabled: false,
    joinedAtMs: 0,
    leftAtMs: 0,
    updatedAtMs: fakeClockMs,
  });
  await assert.rejects(() => joinCallCore("rg_a", { callId: call2.callId }, throwingSignerDeps));
  assert.equal((await db.collection("calls").doc(call2.callId).get()).get("state"), "RINGING");

  // 6. Direct callee cannot DECLINE after accepting (state is CONNECTING)
  await assert.rejects(() => respondToCallCore("rg_b", { callId: call.callId, action: "DECLINE" }, deps));
});
