import test from "node:test";
import assert from "node:assert/strict";
import * as crypto from "node:crypto";
import {
  authorizeEndCall,
  authorizeInitiateCall,
  authorizeJoinCall,
  buildCallDataOnlyFcmSpec,
  canTransitionCallState,
  computeDurationSec,
  createLiveKitTokenSigner,
  DEFAULT_RING_TIMEOUT_MS,
  evaluateRateLimit,
  finalizeParticipantsMap,
  isCallRingExpired,
  isSafeDocId,
  isTerminalCallState,
  MAX_CALL_TOKEN_TTL_SEC,
  MAX_GROUP_CALL_PARTICIPANTS,
  MIN_CALL_TOKEN_TTL_SEC,
  parseCallType,
  shouldSendCallPush,
  TERMINAL_CALL_STATES,
} from "./callsLogic.ts";
import type { CallRecord, CallState, UserSafetySnapshot } from "./callsLogic.ts";
import { shouldDeliverNotification } from "./guards.ts";

const NOW = 1_766_675_000_000;

function safety(uid: string, opts: Partial<UserSafetySnapshot> = {}): UserSafetySnapshot {
  return {
    uid,
    suspended: opts.suspended ?? false,
    blockedUids: opts.blockedUids ?? [],
    notifyCalls: opts.notifyCalls ?? true,
  };
}

function makeCall(overrides: Partial<CallRecord> = {}): CallRecord {
  return {
    id: "call_1",
    conversationId: "conv_1",
    callType: "AUDIO",
    mode: "DIRECT",
    initiatorId: "alice",
    initiatorName: "Alice",
    initiatorAvatarUrl: "",
    memberUids: ["alice", "bob"],
    invitedUids: ["bob"],
    activeParticipantIds: ["alice"],
    state: "RINGING",
    endReason: "",
    roomName: "vybes_room_uuid",
    ringExpiresAtMs: NOW + DEFAULT_RING_TIMEOUT_MS,
    startedAtMs: NOW,
    connectedAtMs: 0,
    endedAtMs: 0,
    durationSec: 0,
    ...overrides,
  };
}

test("parseCallType & isSafeDocId enforce strict validation", () => {
  assert.equal(parseCallType("audio"), "AUDIO");
  assert.equal(parseCallType(" VIDEO "), "VIDEO");
  assert.equal(parseCallType("SCREENSHARE"), null);
  assert.equal(parseCallType(null), null);

  assert.equal(isSafeDocId("conv_123-abc"), true);
  assert.equal(isSafeDocId("../escape"), false);
  assert.equal(isSafeDocId("a/b"), false);
  assert.equal(isSafeDocId(""), false);
});

test("State machine enforces valid transitions and terminal immutability", () => {
  assert.equal(canTransitionCallState("INITIATED", "RINGING"), true);
  assert.equal(canTransitionCallState("RINGING", "CONNECTING"), true);
  assert.equal(canTransitionCallState("CONNECTING", "ACTIVE"), true);
  assert.equal(canTransitionCallState("ACTIVE", "ENDED"), true);
  assert.equal(canTransitionCallState("RINGING", "CANCELLED"), true);
  assert.equal(canTransitionCallState("RINGING", "DECLINED"), true);
  assert.equal(canTransitionCallState("RINGING", "MISSED"), true);

  // Invalid jumps rejected
  assert.equal(canTransitionCallState("INITIATED", "ACTIVE"), false);
  assert.equal(canTransitionCallState("RINGING", "ACTIVE"), false);
  assert.equal(canTransitionCallState("ACTIVE", "RINGING"), false);
  assert.equal(canTransitionCallState("CONNECTING", "CANCELLED"), false);

  // Terminal states cannot resurrect to any state
  const allStates: CallState[] = [
    "INITIATED",
    "RINGING",
    "CONNECTING",
    "ACTIVE",
    "ENDED",
    "MISSED",
    "DECLINED",
    "CANCELLED",
    "FAILED",
  ];
  for (const terminal of TERMINAL_CALL_STATES) {
    assert.equal(isTerminalCallState(terminal), true);
    for (const target of allStates) {
      assert.equal(canTransitionCallState(terminal, target), false);
    }
  }
});

test("authorizeInitiateCall: direct & group happy paths and all denials", () => {
  const map = new Map<string, UserSafetySnapshot>([
    ["alice", safety("alice")],
    ["bob", safety("bob")],
    ["carol", safety("carol")],
  ]);

  // Direct happy path
  const directOk = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "VIDEO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
    safetyByUid: map,
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(directOk.ok, true);
  if (directOk.ok) {
    assert.equal(directOk.value.mode, "DIRECT");
    assert.deepEqual(directOk.value.invitedUids, ["bob"]);
    assert.deepEqual(directOk.value.authoritativeMemberUids, ["alice", "bob"]);
  }

  // Unauthenticated
  assert.equal(
    authorizeInitiateCall({
      callerUid: "",
      requestedCallType: "AUDIO",
      conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
      safetyByUid: map,
      existingActiveCall: null,
      nowMs: NOW,
    }).ok,
    false
  );

  // Non-member
  const nonMember = authorizeInitiateCall({
    callerUid: "eve",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
    safetyByUid: map,
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(nonMember.ok, false);
  if (!nonMember.ok) assert.equal(nonMember.code, "NOT_CONVERSATION_MEMBER");

  // Pending & declined message requests
  const pending = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false, isRequest: true, requestStatus: "PENDING" },
    safetyByUid: map,
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(pending.ok, false);
  if (!pending.ok) assert.equal(pending.code, "CONVERSATION_REQUEST_PENDING");

  const declined = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false, requestStatus: "DECLINED" },
    safetyByUid: map,
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(declined.ok, false);
  if (!declined.ok) assert.equal(declined.code, "CONVERSATION_DECLINED");

  // Invalid timeout
  const badTimeout = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
    safetyByUid: map,
    existingActiveCall: null,
    ringTimeoutMs: 500,
    nowMs: NOW,
  });
  assert.equal(badTimeout.ok, false);
  if (!badTimeout.ok) assert.equal(badTimeout.code, "INVALID_RING_TIMEOUT");

  // Suspended caller / suspended direct peer
  const suspCaller = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
    safetyByUid: new Map([["alice", safety("alice", { suspended: true })], ["bob", safety("bob")]]),
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(suspCaller.ok, false);
  if (!suspCaller.ok) assert.equal(suspCaller.code, "CALLER_SUSPENDED");

  // Mutual block in direct fails; in group excludes blocked member
  const blockedMap = new Map([
    ["alice", safety("alice")],
    ["bob", safety("bob", { blockedUids: ["alice"] })],
    ["carol", safety("carol")],
  ]);
  const directBlock = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
    safetyByUid: blockedMap,
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(directBlock.ok, false);
  if (!directBlock.ok) assert.equal(directBlock.code, "USER_BLOCKED");

  const groupBlock = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "VIDEO",
    conversation: { id: "g1", memberUids: ["alice", "bob", "carol"], groupChat: true },
    safetyByUid: blockedMap,
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(groupBlock.ok, true);
  if (groupBlock.ok) {
    assert.deepEqual(groupBlock.value.invitedUids, ["carol"]);
    assert.deepEqual(groupBlock.value.excludedBlockedOrSuspendedUids, ["bob"]);
  }

  // Group size cap > 16 rejected
  const tooMany = Array.from({ length: MAX_GROUP_CALL_PARTICIPANTS + 1 }, (_, i) => `u${i}`);
  const overCap = authorizeInitiateCall({
    callerUid: "u0",
    requestedCallType: "AUDIO",
    conversation: { id: "gbig", memberUids: tooMany, groupChat: true },
    safetyByUid: map,
    existingActiveCall: null,
    nowMs: NOW,
  });
  assert.equal(overCap.ok, false);
  if (!overCap.ok) assert.equal(overCap.code, "CALL_SIZE_EXCEEDED");

  // Duplicate active call rejected; expired ringing call allowed
  const dupActive = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
    safetyByUid: map,
    existingActiveCall: { state: "RINGING", ringExpiresAtMs: NOW + 10_000 },
    nowMs: NOW,
  });
  assert.equal(dupActive.ok, false);
  if (!dupActive.ok) assert.equal(dupActive.code, "CALL_ALREADY_ACTIVE");

  const expiredAllowed = authorizeInitiateCall({
    callerUid: "alice",
    requestedCallType: "AUDIO",
    conversation: { id: "c1", memberUids: ["alice", "bob"], groupChat: false },
    safetyByUid: map,
    existingActiveCall: { state: "RINGING", ringExpiresAtMs: NOW - 1 },
    nowMs: NOW,
  });
  assert.equal(expiredAllowed.ok, true);
});

test("authorizeJoinCall & authorizeEndCall enforce role, kicked, expiry, and terminal checks", () => {
  const safetyMap = new Map([
    ["alice", safety("alice")],
    ["bob", safety("bob")],
    ["carol", safety("carol")],
  ]);
  const call = makeCall({
    mode: "GROUP",
    memberUids: ["alice", "bob", "carol"],
    invitedUids: ["bob", "carol"],
    state: "ACTIVE",
  });

  // Non-member cannot join or end
  assert.equal(
    authorizeJoinCall({ uid: "eve", call, participant: null, safetyByUid: safetyMap, nowMs: NOW }).ok,
    false
  );
  assert.equal(authorizeEndCall({ uid: "eve", call }).ok, false);

  // Kicked participant cannot join
  const kicked = authorizeJoinCall({
    uid: "bob",
    call,
    participant: {
      callId: call.id,
      userId: "bob",
      displayName: "Bob",
      avatarUrl: "",
      role: "PARTICIPANT",
      status: "KICKED",
      muted: false,
      videoEnabled: false,
      joinedAtMs: 0,
      leftAtMs: 0,
      updatedAtMs: NOW,
    },
    safetyByUid: safetyMap,
    nowMs: NOW,
  });
  assert.equal(kicked.ok, false);
  if (!kicked.ok) assert.equal(kicked.code, "PARTICIPANT_KICKED");

  // Group end: non-host denied, host allowed, terminal idempotent
  const nonHostEnd = authorizeEndCall({ uid: "bob", call });
  assert.equal(nonHostEnd.ok, false);
  if (!nonHostEnd.ok) assert.equal(nonHostEnd.code, "HOST_REQUIRED");

  const hostEnd = authorizeEndCall({ uid: "alice", call });
  assert.equal(hostEnd.ok, true);
  if (hostEnd.ok) assert.equal(hostEnd.value, "TERMINATE");

  const termEnd = authorizeEndCall({ uid: "bob", call: makeCall({ ...call, state: "ENDED" }) });
  assert.equal(termEnd.ok, true);
  if (termEnd.ok) assert.equal(termEnd.value, "IDEMPOTENT");

  // Direct callee cannot use endCall while RINGING (must use respondToCall DECLINE)
  const directRingingCalleeEnd = authorizeEndCall({
    uid: "bob",
    call: makeCall({ mode: "DIRECT", state: "RINGING" }),
  });
  assert.equal(directRingingCalleeEnd.ok, false);
  if (!directRingingCalleeEnd.ok) {
    assert.equal(directRingingCalleeEnd.code, "HOST_REQUIRED");
  }

  // Initiator CAN cancel their own ringing direct call
  const directRingingHostEnd = authorizeEndCall({
    uid: "alice",
    call: makeCall({ mode: "DIRECT", state: "RINGING" }),
  });
  assert.equal(directRingingHostEnd.ok, true);

  // Ring expiry helper
  assert.equal(isCallRingExpired(makeCall({ state: "RINGING", ringExpiresAtMs: NOW }), NOW), true);
  assert.equal(isCallRingExpired(makeCall({ state: "ACTIVE", ringExpiresAtMs: NOW - 10_000 }), NOW), false);
});

test("evaluateRateLimit allows 6 calls per 60s window and resets after expiry", () => {
  let state = { timestampsMs: [] as number[] };
  for (let i = 0; i < 6; i++) {
    const r = evaluateRateLimit(state, NOW + i * 1000);
    assert.equal(r.allowed, true);
    state = { timestampsMs: r.nextTimestampsMs };
  }
  const seventh = evaluateRateLimit(state, NOW + 6_000);
  assert.equal(seventh.allowed, false);
  assert.ok(seventh.retryAfterSec >= 1);

  const afterWindow = evaluateRateLimit(state, NOW + 65_000);
  assert.equal(afterWindow.allowed, true);
});

test("computeDurationSec & finalizeParticipantsMap handle edge cases", () => {
  assert.equal(computeDurationSec(0, NOW), 0);
  assert.equal(computeDurationSec(NOW, NOW - 10), 0);
  assert.equal(computeDurationSec(NOW - 12_900, NOW), 12);

  const finalized = finalizeParticipantsMap(
    [
      {
        callId: "c1", userId: "a", displayName: "A", avatarUrl: "",
        role: "HOST", status: "JOINED", muted: false, videoEnabled: false,
        joinedAtMs: NOW - 5000, leftAtMs: 0, updatedAtMs: NOW - 5000,
      },
      {
        callId: "c1", userId: "b", displayName: "B", avatarUrl: "",
        role: "PARTICIPANT", status: "RINGING", muted: false, videoEnabled: false,
        joinedAtMs: 0, leftAtMs: 0, updatedAtMs: NOW - 5000,
      },
      {
        callId: "c1", userId: "c", displayName: "C", avatarUrl: "",
        role: "PARTICIPANT", status: "DECLINED", muted: false, videoEnabled: false,
        joinedAtMs: 0, leftAtMs: 0, updatedAtMs: NOW - 4000,
      },
    ],
    "MISSED",
    NOW
  );
  assert.equal(finalized[0].status, "LEFT");
  assert.equal(finalized[1].status, "MISSED");
  assert.equal(finalized[2].status, "DECLINED");
});

test("createLiveKitTokenSigner mints valid HS256 JWT with least-privilege grants and fails closed", () => {
  // Missing / invalid credentials fail closed
  assert.throws(() => createLiveKitTokenSigner({ url: "", apiKey: "k", apiSecret: "s" }));
  assert.throws(() => createLiveKitTokenSigner({ url: "wss://livekit.example.com", apiKey: "", apiSecret: "s" }));
  assert.throws(() => createLiveKitTokenSigner({ url: "https://not-ws.example.com", apiKey: "k", apiSecret: "s" }));

  const secret = "unit_test_only_signing_secret_not_real";
  const signer = createLiveKitTokenSigner({
    url: "wss://livekit.example.com",
    apiKey: "APITESTKEY",
    apiSecret: secret,
  });

  const nowSec = Math.floor(NOW / 1000);
  const issued = signer.mintParticipantToken({
    identity: "uid_alice",
    roomName: "vybes_opaque_room_123",
    ttlSec: 99_999, // clamped down to MAX_CALL_TOKEN_TTL_SEC
    nowEpochSec: nowSec,
  });
  assert.equal(issued.provider, "LIVEKIT");
  assert.equal(issued.identity, "uid_alice");
  assert.equal(issued.roomName, "vybes_opaque_room_123");
  assert.equal(issued.expiresAtEpochSec, nowSec + MAX_CALL_TOKEN_TTL_SEC);

  const shortIssued = signer.mintParticipantToken({
    identity: "uid_bob",
    roomName: "vybes_opaque_room_123",
    ttlSec: 1, // clamped up to MIN_CALL_TOKEN_TTL_SEC
    nowEpochSec: nowSec,
  });
  assert.equal(shortIssued.expiresAtEpochSec, nowSec + MIN_CALL_TOKEN_TTL_SEC);

  // Verify HMAC-SHA256 signature & claims
  const parts = issued.token.split(".");
  assert.equal(parts.length, 3);
  const expectedSig = crypto
    .createHmac("sha256", secret)
    .update(`${parts[0]}.${parts[1]}`)
    .digest("base64")
    .replace(/=/g, "")
    .replace(/\+/g, "-")
    .replace(/\//g, "_");
  assert.equal(parts[2], expectedSig);

  const claims = JSON.parse(Buffer.from(parts[1], "base64url").toString("utf8"));
  assert.equal(claims.iss, "APITESTKEY");
  assert.equal(claims.sub, "uid_alice");
  assert.equal(claims.video.room, "vybes_opaque_room_123");
  assert.equal(claims.video.roomJoin, true);
  assert.equal(claims.video.roomCreate, false);
  assert.equal(claims.video.roomAdmin, false);
  assert.equal(claims.video.roomList, false);
  assert.equal(claims.video.roomRecord, false);
  assert.equal(claims.video.canPublish, true);
  assert.equal(claims.video.canSubscribe, true);
});

test("buildCallDataOnlyFcmSpec omits notification block, clamps TTL 30-45s, and honors notifyCalls", () => {
  const spec = buildCallDataOnlyFcmSpec({
    eventType: "CALL_INVITE",
    callId: "call_xyz",
    conversationId: "conv_abc",
    callType: "VIDEO",
    mode: "DIRECT",
    state: "RINGING",
    callerId: "alice",
    callerName: "Alice",
    expiresAtMs: NOW + 45_000,
    ttlMs: 999_000, // clamped to 45s
  });

  assert.equal("notification" in spec, false);
  assert.equal(spec.android.priority, "high");
  assert.equal(spec.android.ttl, 45_000);
  assert.equal(spec.data.type, "CALL_INVITE");
  assert.equal(spec.data.callId, "call_xyz");

  const lowTtl = buildCallDataOnlyFcmSpec({
    eventType: "CALL_CANCEL",
    callId: "call_xyz",
    conversationId: "conv_abc",
    callType: "AUDIO",
    mode: "DIRECT",
    state: "CANCELLED",
    callerId: "alice",
    callerName: "Alice",
    ttlMs: 5_000, // clamped to 30s
  });
  assert.equal(lowTtl.android.ttl, 30_000);

  // Preference checks (both callsLogic and guards.ts)
  assert.equal(shouldSendCallPush({}), true);
  assert.equal(shouldSendCallPush({ notifyCalls: true }), true);
  assert.equal(shouldSendCallPush({ notifyCalls: false }), false);
  assert.equal(shouldDeliverNotification("CALL", { notifyCalls: false }), false);
  assert.equal(shouldDeliverNotification("CALL_INVITE", { notifyCalls: false }), false);
  assert.equal(shouldDeliverNotification("CALL_INVITE", { notifyCalls: true }), true);
});
