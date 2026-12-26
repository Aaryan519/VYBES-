import * as crypto from "crypto";
import * as admin from "firebase-admin";
import { FieldValue, getFirestore } from "firebase-admin/firestore";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { defineSecret } from "firebase-functions/params";
import { formatSafeStepErrorTag, resolveVybesFirestoreDatabaseId } from "./guards";
import {
  authorizeEndCall,
  authorizeInitiateCall,
  authorizeJoinCall,
  buildCallDataOnlyFcmSpec,
  CallEndReason,
  CallParticipantRecord,
  CallRecord,
  CallState,
  CallTokenSigner,
  canTransitionCallState,
  computeDurationSec,
  ConversationSnapshot,
  createLiveKitTokenSigner,
  DataOnlyFcmMessageSpec,
  DEFAULT_CALL_TOKEN_TTL_SEC,
  DEFAULT_FCM_CALL_TTL_MS,
  evaluateRateLimit,
  finalizeParticipantsMap,
  isCallRingExpired,
  isSafeDocId,
  isTerminalCallState,
  MAX_GROUP_CALL_PARTICIPANTS,
  parseCallType,
  RateLimitWindowState,
  shouldSendCallPush,
  UserSafetySnapshot,
} from "./callsLogic";

const dbId = resolveVybesFirestoreDatabaseId(process.env);
const getDb = () => getFirestore(admin.app(), dbId);

// Toggle strictly via environment config once App Check is activated in Firebase Console.
const ENFORCE_APP_CHECK = process.env.VYBES_ENFORCE_APP_CHECK === "true";

// Managed exclusively via Firebase Secret Manager (never stored in Firestore, code, or .env).
// Attached only to token-minting callables (`joinCall`, `refreshCallToken`) for least privilege.
const LIVEKIT_URL = defineSecret("LIVEKIT_URL");
const LIVEKIT_API_KEY = defineSecret("LIVEKIT_API_KEY");
const LIVEKIT_API_SECRET = defineSecret("LIVEKIT_API_SECRET");

export interface FcmSendResult {
  sent: number;
  skippedPref: number;
  invalidTokensRemoved: number;
}

export interface CallServiceDeps {
  db?: admin.firestore.Firestore;
  nowMs?: () => number;
  tokenSigner?: CallTokenSigner;
  fcmSender?: (
    targetUids: string[],
    spec: DataOnlyFcmMessageSpec,
    options?: { checkNotifyPref?: boolean }
  ) => Promise<FcmSendResult>;
}

const INVALID_FCM_TOKEN_CODES = new Set<string>([
  "messaging/registration-token-not-registered",
  "messaging/invalid-registration-token",
]);

function getNow(deps?: CallServiceDeps): number {
  return deps?.nowMs ? deps.nowMs() : Date.now();
}

function resolveTokenSigner(deps?: CallServiceDeps): CallTokenSigner {
  if (deps?.tokenSigner) {
    return deps.tokenSigner;
  }
  try {
    return createLiveKitTokenSigner({
      url: LIVEKIT_URL.value(),
      apiKey: LIVEKIT_API_KEY.value(),
      apiSecret: LIVEKIT_API_SECRET.value(),
    });
  } catch {
    // Fail closed without exposing secret names, values, or stack details to callers.
    throw new HttpsError("failed-precondition", "Call media provider is not configured.");
  }
}

function toStringArray(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter((v): v is string => typeof v === "string" && v.trim().length > 0).map((v) => v.trim());
}

function mapCallRecord(id: string, data: admin.firestore.DocumentData): CallRecord {
  return {
    id,
    conversationId: String(data.conversationId || ""),
    callType: data.callType === "VIDEO" ? "VIDEO" : "AUDIO",
    mode: data.mode === "GROUP" ? "GROUP" : "DIRECT",
    initiatorId: String(data.initiatorId || ""),
    initiatorName: String(data.initiatorName || "VYBES User"),
    initiatorAvatarUrl: String(data.initiatorAvatarUrl || ""),
    memberUids: toStringArray(data.memberUids),
    invitedUids: toStringArray(data.invitedUids),
    activeParticipantIds: toStringArray(data.activeParticipantIds),
    state: String(data.state || "FAILED") as CallState,
    endReason: String(data.endReason || ""),
    roomName: String(data.roomName || ""),
    ringExpiresAtMs: Number(data.ringExpiresAtMs || 0),
    startedAtMs: Number(data.startedAtMs || 0),
    connectedAtMs: Number(data.connectedAtMs || 0),
    endedAtMs: Number(data.endedAtMs || 0),
    durationSec: Number(data.durationSec || 0),
  };
}

function mapParticipantRecord(
  callId: string,
  userId: string,
  data: admin.firestore.DocumentData
): CallParticipantRecord {
  return {
    callId,
    userId,
    displayName: String(data.displayName || "VYBES User"),
    avatarUrl: String(data.avatarUrl || ""),
    role: data.role === "HOST" ? "HOST" : "PARTICIPANT",
    status: String(data.status || "INVITED") as CallParticipantRecord["status"],
    muted: data.muted === true,
    videoEnabled: data.videoEnabled === true,
    joinedAtMs: Number(data.joinedAtMs || 0),
    leftAtMs: Number(data.leftAtMs || 0),
    updatedAtMs: Number(data.updatedAtMs || 0),
  };
}

function requireAuthUid(uid: string | undefined | null): string {
  if (!uid || typeof uid !== "string" || !uid.trim()) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  return uid.trim();
}

function requireDocId(raw: unknown, fieldName: string): string {
  if (!isSafeDocId(raw)) {
    throw new HttpsError("invalid-argument", `Invalid ${fieldName}.`);
  }
  return raw.trim();
}

async function sendCallFcmToUsers(
  db: admin.firestore.Firestore,
  targetUids: string[],
  spec: DataOnlyFcmMessageSpec,
  deps?: CallServiceDeps,
  options?: { checkNotifyPref?: boolean }
): Promise<FcmSendResult> {
  const uniqueUids = [...new Set(targetUids.map((u) => u.trim()).filter(Boolean))];
  if (uniqueUids.length === 0) {
    return { sent: 0, skippedPref: 0, invalidTokensRemoved: 0 };
  }
  if (deps?.fcmSender) {
    return deps.fcmSender(uniqueUids, spec, options);
  }

  let sent = 0;
  let skippedPref = 0;
  let invalidTokensRemoved = 0;

  for (const uid of uniqueUids) {
    try {
      if (options?.checkNotifyPref) {
        const userSnap = await db.collection("users").doc(uid).get();
        const prefs = userSnap.exists ? userSnap.data() || {} : {};
        if (!shouldSendCallPush(prefs)) {
          skippedPref += 1;
          continue;
        }
      }
      const tokensSnap = await db.collection("users").doc(uid).collection("fcm_tokens").get();
      if (tokensSnap.empty) continue;

      const tokenDocs: Array<{ ref: admin.firestore.DocumentReference; token: string }> = [];
      for (const doc of tokensSnap.docs) {
        const token = typeof doc.data().token === "string" ? doc.data().token.trim() : "";
        if (token) tokenDocs.push({ ref: doc.ref, token });
      }
      if (tokenDocs.length === 0) continue;

      const response = await admin.messaging().sendEachForMulticast({
        tokens: tokenDocs.map((d) => d.token),
        data: spec.data,
        android: spec.android,
      });

      const deletions: Promise<unknown>[] = [];
      response.responses.forEach((res, idx) => {
        if (res.success) {
          sent += 1;
        } else if (res.error?.code && INVALID_FCM_TOKEN_CODES.has(res.error.code)) {
          invalidTokensRemoved += 1;
          deletions.push(tokenDocs[idx].ref.delete().catch(() => undefined));
        }
      });
      if (deletions.length > 0) {
        await Promise.all(deletions);
      }
    } catch (err) {
      // Never fail a committed call transition due to push delivery; never log tokens/secrets.
      console.warn(`[calls] FCM delivery skipped for recipient (${formatSafeStepErrorTag(err)})`);
    }
  }

  return { sent, skippedPref, invalidTokensRemoved };
}

function buildCallEventDoc(
  ownerUid: string,
  call: CallRecord,
  participants: CallParticipantRecord[],
  finalState: CallState,
  endReason: CallEndReason,
  endedAtMs: number,
  durationSec: number
): Record<string, unknown> {
  const outgoing = ownerUid === call.initiatorId;
  const peer =
    call.mode === "DIRECT"
      ? participants.find((p) => p.userId !== ownerUid) ?? null
      : null;

  // Owner-only summary history matching CallModels.kt VybesCallEvent exactly.
  // Deliberately excludes roomName, tokens, and provider details.
  return {
    callId: call.id,
    conversationId: call.conversationId,
    ownerId: ownerUid,
    peerId: peer ? peer.userId : call.initiatorId,
    peerName: peer ? peer.displayName : call.initiatorName,
    peerAvatarUrl: peer ? peer.avatarUrl : call.initiatorAvatarUrl,
    callType: call.callType,
    mode: call.mode,
    outgoing,
    finalState,
    endReason,
    durationSec,
    eventAtMs: endedAtMs,
    createdAt: FieldValue.serverTimestamp(),
  };
}

function applyTerminalTransitionInTx(params: {
  tx: admin.firestore.Transaction;
  db: admin.firestore.Firestore;
  call: CallRecord;
  callRef: admin.firestore.DocumentReference;
  participants: CallParticipantRecord[];
  lockRef: admin.firestore.DocumentReference;
  lockSnap: admin.firestore.DocumentSnapshot;
  existingEventSnaps: Map<string, admin.firestore.DocumentSnapshot>;
  targetState: CallState;
  endReason: CallEndReason;
  nowMs: number;
}): { durationSec: number } {
  const {
    tx,
    db,
    call,
    callRef,
    participants,
    lockRef,
    lockSnap,
    existingEventSnaps,
    targetState,
    endReason,
    nowMs,
  } = params;

  const durationSec = computeDurationSec(call.connectedAtMs, nowMs);
  const finalized = finalizeParticipantsMap(participants, targetState, nowMs);

  tx.update(callRef, {
    state: targetState,
    endReason,
    activeParticipantIds: [],
    endedAtMs: nowMs,
    durationSec,
    updatedAt: FieldValue.serverTimestamp(),
  });

  for (const p of finalized) {
    tx.set(
      callRef.collection("participants").doc(p.userId),
      {
        status: p.status,
        leftAtMs: p.leftAtMs,
        updatedAtMs: nowMs,
      },
      { merge: true }
    );
  }

  if (lockSnap.exists && lockSnap.get("activeCallId") === call.id) {
    tx.delete(lockRef);
  }

  for (const memberUid of call.memberUids) {
    const existing = existingEventSnaps.get(memberUid);
    if (existing && !existing.exists) {
      const eventPayload = buildCallEventDoc(
        memberUid,
        call,
        participants,
        targetState,
        endReason,
        nowMs,
        durationSec
      );
      tx.set(db.collection("users").doc(memberUid).collection("call_events").doc(call.id), eventPayload);
    }
  }

  return { durationSec };
}

async function readEventSnapsInTx(
  tx: admin.firestore.Transaction,
  db: admin.firestore.Firestore,
  memberUids: string[],
  callId: string
): Promise<Map<string, admin.firestore.DocumentSnapshot>> {
  const refs = memberUids.map((uid) => db.collection("users").doc(uid).collection("call_events").doc(callId));
  const map = new Map<string, admin.firestore.DocumentSnapshot>();
  if (refs.length === 0) return map;
  const snaps = await Promise.all(refs.map((r) => tx.get(r)));
  memberUids.forEach((uid, i) => map.set(uid, snaps[i]));
  return map;
}

async function safeSendPostCommitFcm(
  db: admin.firestore.Firestore,
  uids: string[],
  params: Parameters<typeof buildCallDataOnlyFcmSpec>[0],
  deps?: CallServiceDeps,
  options?: { checkNotifyPref?: boolean }
): Promise<FcmSendResult> {
  if (uids.length === 0) return { sent: 0, skippedPref: 0, invalidTokensRemoved: 0 };
  const spec = buildCallDataOnlyFcmSpec(params);
  return sendCallFcmToUsers(db, uids, spec, deps, options);
}

// ---------------------------------------------------------------------------
// 1. initiateCall
// ---------------------------------------------------------------------------

export async function initiateCallCore(
  authUid: string | undefined,
  data: Record<string, unknown> | undefined,
  deps?: CallServiceDeps
) {
  const callerUid = requireAuthUid(authUid);
  const conversationId = requireDocId(data?.conversationId, "conversationId");
  const callType = parseCallType(data?.callType);
  if (!callType) {
    throw new HttpsError("invalid-argument", "callType must be AUDIO or VIDEO.");
  }
  const ringTimeoutMs = data?.ringTimeoutMs;
  const db = deps?.db ?? getDb();
  const nowMs = getNow(deps);

  const convRef = db.collection("conversations").doc(conversationId);
  const lockRef = db.collection("call_locks").doc(conversationId);
  const rateRef = db.collection("call_rate_limits").doc(callerUid);

  const txResult = await db.runTransaction(async (tx) => {
    const [convSnap, lockSnap, rateSnap] = await Promise.all([
      tx.get(convRef),
      tx.get(lockRef),
      tx.get(rateRef),
    ]);

    const conversation: ConversationSnapshot | null = convSnap.exists
      ? {
          id: convSnap.id,
          memberUids: toStringArray(convSnap.get("memberUids")),
          groupChat: convSnap.get("groupChat") === true,
          isRequest: convSnap.get("isRequest") === true,
          requestStatus: String(convSnap.get("requestStatus") || "ACCEPTED"),
        }
      : null;

    // Rate limit initiation attempts per caller (checked before creating any call).
    const rlState = rateSnap.exists
      ? ({ timestampsMs: rateSnap.get("timestampsMs") } as RateLimitWindowState)
      : null;
    const rl = evaluateRateLimit(rlState, nowMs);
    if (!rl.allowed) {
      throw new HttpsError(
        "resource-exhausted",
        `Too many call attempts. Try again in ${rl.retryAfterSec}s.`
      );
    }

    // Read any active locked call referenced by call_locks/{conversationId}.
    let existingCall: CallRecord | null = null;
    let existingCallRef: admin.firestore.DocumentReference | null = null;
    let existingParticipants: CallParticipantRecord[] = [];
    let existingEvents = new Map<string, admin.firestore.DocumentSnapshot>();
    const lockedCallId = lockSnap.exists ? String(lockSnap.get("activeCallId") || "") : "";
    if (lockedCallId && isSafeDocId(lockedCallId)) {
      existingCallRef = db.collection("calls").doc(lockedCallId);
      const existingSnap = await tx.get(existingCallRef);
      if (existingSnap.exists) {
        existingCall = mapCallRecord(existingSnap.id, existingSnap.data() || {});
        if (isCallRingExpired(existingCall, nowMs)) {
          const [pSnap, evMap] = await Promise.all([
            tx.get(existingCallRef.collection("participants")),
            readEventSnapsInTx(tx, db, existingCall.memberUids, existingCall.id),
          ]);
          existingParticipants = pSnap.docs.map((d) =>
            mapParticipantRecord(existingCall!.id, d.id, d.data())
          );
          existingEvents = evMap;
        }
      }
    }

    // Read safety snapshots for caller and unique conversation members (bounded).
    const uniqueMembers = conversation
      ? [...new Set(conversation.memberUids)]
      : [callerUid];
    const safetyMembers = uniqueMembers.slice(0, MAX_GROUP_CALL_PARTICIPANTS + 1);
    if (!safetyMembers.includes(callerUid)) safetyMembers.push(callerUid);

    const [profileSnaps, userSnaps] = await Promise.all([
      Promise.all(safetyMembers.map((uid) => tx.get(db.collection("public_profiles").doc(uid)))),
      Promise.all(safetyMembers.map((uid) => tx.get(db.collection("users").doc(uid)))),
    ]);

    const safetyByUid = new Map<string, UserSafetySnapshot>();
    const profileMetaByUid = new Map<string, { displayName: string; avatarUrl: string }>();
    safetyMembers.forEach((uid, idx) => {
      const pSnap = profileSnaps[idx];
      const uSnap = userSnaps[idx];
      safetyByUid.set(uid, {
        uid,
        suspended: pSnap.exists && pSnap.get("suspended") === true,
        blockedUids: uSnap.exists ? toStringArray(uSnap.get("blockedUids")) : [],
        notifyCalls: uSnap.exists ? uSnap.get("notifyCalls") !== false : true,
      });
      profileMetaByUid.set(uid, {
        displayName: String(
          (pSnap.exists ? pSnap.get("displayName") : "") ||
            (uSnap.exists ? uSnap.get("displayName") : "") ||
            "VYBES User"
        ).slice(0, 80),
        avatarUrl: String(
          (pSnap.exists ? pSnap.get("avatarUrl") : "") ||
            (uSnap.exists ? uSnap.get("avatarUrl") : "") ||
            ""
        ).slice(0, 500),
      });
    });

    const authDecision = authorizeInitiateCall({
      callerUid,
      requestedCallType: callType,
      conversation,
      safetyByUid,
      existingActiveCall: existingCall
        ? { state: existingCall.state, ringExpiresAtMs: existingCall.ringExpiresAtMs }
        : null,
      ringTimeoutMs,
      nowMs,
    });
    if (!authDecision.ok) {
      throw new HttpsError(authDecision.httpCode, authDecision.message);
    }

    const plan = authDecision.value;
    const callerMeta = profileMetaByUid.get(callerUid) ?? { displayName: "VYBES User", avatarUrl: "" };

    // Cleanly retire any expired locked call before installing the new lock.
    let expiredCallToCancel: CallRecord | null = null;
    if (existingCall && existingCallRef && isCallRingExpired(existingCall, nowMs)) {
      applyTerminalTransitionInTx({
        tx,
        db,
        call: existingCall,
        callRef: existingCallRef,
        participants: existingParticipants,
        lockRef,
        lockSnap,
        existingEventSnaps: existingEvents,
        targetState: "MISSED",
        endReason: "RING_TIMEOUT",
        nowMs,
      });
      expiredCallToCancel = existingCall;
    }

    const callRef = db.collection("calls").doc();
    const callId = callRef.id;
    const roomName = `vybes_${crypto.randomUUID()}`;
    const ringExpiresAtMs = nowMs + plan.ringTimeoutMs;

    tx.set(callRef, {
      id: callId,
      conversationId,
      callType: plan.callType,
      mode: plan.mode,
      initiatorId: callerUid,
      initiatorName: callerMeta.displayName,
      initiatorAvatarUrl: callerMeta.avatarUrl,
      memberUids: plan.authoritativeMemberUids,
      invitedUids: plan.invitedUids,
      activeParticipantIds: [callerUid],
      state: "RINGING",
      endReason: "",
      roomName,
      ringExpiresAtMs,
      startedAtMs: nowMs,
      connectedAtMs: 0,
      endedAtMs: 0,
      durationSec: 0,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });

    tx.set(callRef.collection("participants").doc(callerUid), {
      callId,
      userId: callerUid,
      displayName: callerMeta.displayName,
      avatarUrl: callerMeta.avatarUrl,
      role: "HOST",
      status: "JOINED",
      muted: false,
      videoEnabled: plan.callType === "VIDEO",
      joinedAtMs: nowMs,
      leftAtMs: 0,
      updatedAtMs: nowMs,
    });

    for (const inviteeUid of plan.invitedUids) {
      const meta = profileMetaByUid.get(inviteeUid) ?? { displayName: "VYBES User", avatarUrl: "" };
      tx.set(callRef.collection("participants").doc(inviteeUid), {
        callId,
        userId: inviteeUid,
        displayName: meta.displayName,
        avatarUrl: meta.avatarUrl,
        role: "PARTICIPANT",
        status: "RINGING",
        muted: false,
        videoEnabled: plan.callType === "VIDEO",
        joinedAtMs: 0,
        leftAtMs: 0,
        updatedAtMs: nowMs,
      });
    }

    tx.set(lockRef, {
      conversationId,
      activeCallId: callId,
      state: "RINGING",
      ringExpiresAtMs,
      updatedAtMs: nowMs,
      updatedAt: FieldValue.serverTimestamp(),
    });

    tx.set(rateRef, {
      timestampsMs: rl.nextTimestampsMs,
      updatedAtMs: nowMs,
    });

    return {
      callId,
      conversationId,
      plan,
      callerMeta,
      ringExpiresAtMs,
      expiredCallToCancel,
    };
  });

  if (txResult.expiredCallToCancel) {
    const expired = txResult.expiredCallToCancel;
    await safeSendPostCommitFcm(
      db,
      expired.memberUids,
      {
        eventType: "CALL_CANCEL",
        callId: expired.id,
        conversationId: expired.conversationId,
        callType: expired.callType,
        mode: expired.mode,
        state: "MISSED",
        callerId: expired.initiatorId,
        callerName: expired.initiatorName,
        callerAvatarUrl: expired.initiatorAvatarUrl,
        endReason: "RING_TIMEOUT",
        ttlMs: DEFAULT_FCM_CALL_TTL_MS,
      },
      deps
    );
  }

  await safeSendPostCommitFcm(
    db,
    txResult.plan.invitedUids,
    {
      eventType: "CALL_INVITE",
      callId: txResult.callId,
      conversationId: txResult.conversationId,
      callType: txResult.plan.callType,
      mode: txResult.plan.mode,
      state: "RINGING",
      callerId: callerUid,
      callerName: txResult.callerMeta.displayName,
      callerAvatarUrl: txResult.callerMeta.avatarUrl,
      expiresAtMs: txResult.ringExpiresAtMs,
      ttlMs: DEFAULT_FCM_CALL_TTL_MS,
    },
    deps,
    { checkNotifyPref: true }
  );

  return {
    ok: true,
    callId: txResult.callId,
    conversationId: txResult.conversationId,
    callType: txResult.plan.callType,
    mode: txResult.plan.mode,
    state: "RINGING" as CallState,
    ringExpiresAtMs: txResult.ringExpiresAtMs,
    invitedUids: txResult.plan.invitedUids,
    excludedUids: txResult.plan.excludedBlockedOrSuspendedUids,
  };
}

export const initiateCall = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => initiateCallCore(request.auth?.uid, request.data)
);

// ---------------------------------------------------------------------------
// 2. respondToCall
// ---------------------------------------------------------------------------

export async function respondToCallCore(
  authUid: string | undefined,
  data: Record<string, unknown> | undefined,
  deps?: CallServiceDeps
) {
  const uid = requireAuthUid(authUid);
  const callId = requireDocId(data?.callId, "callId");
  const action = typeof data?.action === "string" ? data.action.trim().toUpperCase() : "";
  if (action !== "ACCEPT" && action !== "DECLINE") {
    throw new HttpsError("invalid-argument", "action must be ACCEPT or DECLINE.");
  }

  const db = deps?.db ?? getDb();
  const nowMs = getNow(deps);
  const callRef = db.collection("calls").doc(callId);

  const txResult = await db.runTransaction(async (tx) => {
    const callSnap = await tx.get(callRef);
    if (!callSnap.exists) {
      throw new HttpsError("not-found", "Call not found.");
    }
    const call = mapCallRecord(callSnap.id, callSnap.data() || {});
    if (!call.memberUids.includes(uid)) {
      throw new HttpsError("permission-denied", "Not authorized for this call.");
    }

    const lockRef = db.collection("call_locks").doc(call.conversationId);
    const [participantsSnap, lockSnap, callerProfileSnap, callerUserSnap] = await Promise.all([
      tx.get(callRef.collection("participants")),
      tx.get(lockRef),
      tx.get(db.collection("public_profiles").doc(uid)),
      tx.get(db.collection("users").doc(uid)),
    ]);

    const participants = participantsSnap.docs.map((d) => mapParticipantRecord(callId, d.id, d.data()));
    const me = participants.find((p) => p.userId === uid) ?? null;

    if (isTerminalCallState(call.state)) {
      if (action === "DECLINE") {
        return {
          kind: "IDEMPOTENT" as const,
          call,
          state: call.state,
          participantStatus: me?.status ?? "DECLINED",
        };
      }
      return { kind: "TERMINAL_ACCEPT" as const, call };
    }

    if (isCallRingExpired(call, nowMs)) {
      const evMap = await readEventSnapsInTx(tx, db, call.memberUids, call.id);
      applyTerminalTransitionInTx({
        tx,
        db,
        call,
        callRef,
        participants,
        lockRef,
        lockSnap,
        existingEventSnaps: evMap,
        targetState: "MISSED",
        endReason: "RING_TIMEOUT",
        nowMs,
      });
      return { kind: "EXPIRED" as const, call };
    }

    if (action === "ACCEPT") {
      if (me?.status === "KICKED") {
        throw new HttpsError("permission-denied", "Participant was removed from this call.");
      }
      if (me?.status === "DECLINED") {
        throw new HttpsError("failed-precondition", "Cannot accept after declining.");
      }
      if (callerProfileSnap.exists && callerProfileSnap.get("suspended") === true) {
        throw new HttpsError("permission-denied", "Suspended accounts cannot accept calls.");
      }
      if (call.mode === "DIRECT" && uid !== call.initiatorId) {
        const hostUserSnap = await tx.get(db.collection("users").doc(call.initiatorId));
        const myBlocked = callerUserSnap.exists ? toStringArray(callerUserSnap.get("blockedUids")) : [];
        const hostBlocked = hostUserSnap.exists ? toStringArray(hostUserSnap.get("blockedUids")) : [];
        if (myBlocked.includes(call.initiatorId) || hostBlocked.includes(uid)) {
          throw new HttpsError("permission-denied", "Cannot accept a call from a blocked user.");
        }
      }
      if (me?.status === "JOINED") {
        return {
          kind: "IDEMPOTENT" as const,
          call,
          state: call.state,
          participantStatus: "JOINED",
        };
      }

      const nextActive = [...new Set([...call.activeParticipantIds, uid])];
      const nextState: CallState = call.state === "RINGING" ? "CONNECTING" : call.state;

      tx.update(callRef, {
        state: nextState,
        activeParticipantIds: nextActive,
        updatedAt: FieldValue.serverTimestamp(),
      });
      tx.set(
        callRef.collection("participants").doc(uid),
        {
          status: "JOINED",
          joinedAtMs: me?.joinedAtMs && me.joinedAtMs > 0 ? me.joinedAtMs : nowMs,
          updatedAtMs: nowMs,
        },
        { merge: true }
      );
      if (lockSnap.exists && lockSnap.get("activeCallId") === call.id) {
        tx.update(lockRef, { state: nextState, updatedAtMs: nowMs });
      }
      return {
        kind: "ACCEPTED" as const,
        call,
        state: nextState,
        notifyUids: call.memberUids.filter((m) => m !== uid),
      };
    }

    // action === "DECLINE"
    if (uid === call.initiatorId) {
      throw new HttpsError("failed-precondition", "Call initiator should cancel using endCall.");
    }
    if (me?.status === "DECLINED") {
      return {
        kind: "IDEMPOTENT" as const,
        call,
        state: call.state,
        participantStatus: "DECLINED",
      };
    }
    if (me?.status === "JOINED") {
      throw new HttpsError("failed-precondition", "Use leaveCall after joining the call.");
    }

    const isPreConnect = call.state === "INITIATED" || call.state === "RINGING";
    if (!isPreConnect) {
      if (call.mode === "GROUP" && (me?.status === "INVITED" || me?.status === "RINGING")) {
        tx.set(
          callRef.collection("participants").doc(uid),
          { status: "DECLINED", updatedAtMs: nowMs },
          { merge: true }
        );
        return {
          kind: "DECLINED_PARTIAL" as const,
          call,
          state: call.state,
          notifyUids: call.memberUids.filter((m) => m !== uid),
        };
      }
      throw new HttpsError("failed-precondition", `Cannot decline a call in state ${call.state}.`);
    }

    const updatedParticipants = participants.map((p) =>
      p.userId === uid ? { ...p, status: "DECLINED" as const, updatedAtMs: nowMs } : p
    );
    const nonHostParticipants = updatedParticipants.filter((p) => p.userId !== call.initiatorId);
    const allNonHostDeclined =
      nonHostParticipants.length > 0 && nonHostParticipants.every((p) => p.status === "DECLINED");

    if (allNonHostDeclined && canTransitionCallState(call.state, "DECLINED")) {
      const evMap = await readEventSnapsInTx(tx, db, call.memberUids, call.id);
      applyTerminalTransitionInTx({
        tx,
        db,
        call,
        callRef,
        participants: updatedParticipants,
        lockRef,
        lockSnap,
        existingEventSnaps: evMap,
        targetState: "DECLINED",
        endReason: "CALLEE_DECLINED",
        nowMs,
      });
      return {
        kind: "DECLINED_ENDED" as const,
        call,
        state: "DECLINED" as CallState,
        notifyUids: call.memberUids.filter((m) => m !== uid),
      };
    }

    tx.set(
      callRef.collection("participants").doc(uid),
      { status: "DECLINED", updatedAtMs: nowMs },
      { merge: true }
    );
    return {
      kind: "DECLINED_PARTIAL" as const,
      call,
      state: call.state,
      notifyUids: call.memberUids.filter((m) => m !== uid),
    };
  });

  if (txResult.kind === "EXPIRED") {
    await safeSendPostCommitFcm(
      db,
      txResult.call.memberUids,
      {
        eventType: "CALL_CANCEL",
        callId: txResult.call.id,
        conversationId: txResult.call.conversationId,
        callType: txResult.call.callType,
        mode: txResult.call.mode,
        state: "MISSED",
        callerId: txResult.call.initiatorId,
        callerName: txResult.call.initiatorName,
        callerAvatarUrl: txResult.call.initiatorAvatarUrl,
        endReason: "RING_TIMEOUT",
      },
      deps
    );
    throw new HttpsError("failed-precondition", "This call has expired.");
  }

  if (txResult.kind === "TERMINAL_ACCEPT") {
    throw new HttpsError("failed-precondition", "This call has already ended.");
  }

  if (txResult.kind === "IDEMPOTENT") {
    return {
      ok: true,
      idempotent: true,
      callId,
      state: txResult.state,
      participantStatus: txResult.participantStatus,
    };
  }

  if (txResult.kind === "DECLINED_ENDED") {
    await safeSendPostCommitFcm(
      db,
      txResult.notifyUids,
      {
        eventType: "CALL_CANCEL",
        callId: txResult.call.id,
        conversationId: txResult.call.conversationId,
        callType: txResult.call.callType,
        mode: txResult.call.mode,
        state: "DECLINED",
        callerId: txResult.call.initiatorId,
        callerName: txResult.call.initiatorName,
        callerAvatarUrl: txResult.call.initiatorAvatarUrl,
        endReason: "CALLEE_DECLINED",
      },
      deps
    );
    return { ok: true, idempotent: false, callId, state: "DECLINED" as CallState, participantStatus: "DECLINED" };
  }

  await safeSendPostCommitFcm(
    db,
    txResult.notifyUids,
    {
      eventType: "CALL_STATE_CHANGED",
      callId: txResult.call.id,
      conversationId: txResult.call.conversationId,
      callType: txResult.call.callType,
      mode: txResult.call.mode,
      state: txResult.state,
      callerId: txResult.call.initiatorId,
      callerName: txResult.call.initiatorName,
      callerAvatarUrl: txResult.call.initiatorAvatarUrl,
    },
    deps
  );

  return {
    ok: true,
    idempotent: false,
    callId,
    state: txResult.state,
    participantStatus: txResult.kind === "ACCEPTED" ? "JOINED" : "DECLINED",
  };
}

export const respondToCall = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => respondToCallCore(request.auth?.uid, request.data)
);

// ---------------------------------------------------------------------------
// 3. joinCall (token-minting — requires LiveKit secrets)
// ---------------------------------------------------------------------------

export async function joinCallCore(
  authUid: string | undefined,
  data: Record<string, unknown> | undefined,
  deps?: CallServiceDeps
) {
  const uid = requireAuthUid(authUid);
  const callId = requireDocId(data?.callId, "callId");
  const db = deps?.db ?? getDb();
  const nowMs = getNow(deps);

  // Resolve media signer BEFORE mutating state so missing secrets fail cleanly closed.
  const signer = resolveTokenSigner(deps);
  const callRef = db.collection("calls").doc(callId);

  const txResult = await db.runTransaction(async (tx) => {
    const callSnap = await tx.get(callRef);
    if (!callSnap.exists) {
      throw new HttpsError("not-found", "Call not found.");
    }
    const call = mapCallRecord(callSnap.id, callSnap.data() || {});
    const lockRef = db.collection("call_locks").doc(call.conversationId);

    const [participantsSnap, lockSnap, callerProfileSnap, callerUserSnap] = await Promise.all([
      tx.get(callRef.collection("participants")),
      tx.get(lockRef),
      tx.get(db.collection("public_profiles").doc(uid)),
      tx.get(db.collection("users").doc(uid)),
    ]);

    const participants = participantsSnap.docs.map((d) => mapParticipantRecord(callId, d.id, d.data()));
    const me = participants.find((p) => p.userId === uid) ?? null;

    if (isCallRingExpired(call, nowMs)) {
      const evMap = await readEventSnapsInTx(tx, db, call.memberUids, call.id);
      applyTerminalTransitionInTx({
        tx,
        db,
        call,
        callRef,
        participants,
        lockRef,
        lockSnap,
        existingEventSnaps: evMap,
        targetState: "MISSED",
        endReason: "RING_TIMEOUT",
        nowMs,
      });
      return { kind: "EXPIRED" as const, call };
    }

    const safetyByUid = new Map<string, UserSafetySnapshot>();
    safetyByUid.set(uid, {
      uid,
      suspended: callerProfileSnap.exists && callerProfileSnap.get("suspended") === true,
      blockedUids: callerUserSnap.exists ? toStringArray(callerUserSnap.get("blockedUids")) : [],
    });

    if (call.mode === "DIRECT" && uid !== call.initiatorId) {
      const [hostProfileSnap, hostUserSnap] = await Promise.all([
        tx.get(db.collection("public_profiles").doc(call.initiatorId)),
        tx.get(db.collection("users").doc(call.initiatorId)),
      ]);
      safetyByUid.set(call.initiatorId, {
        uid: call.initiatorId,
        suspended: hostProfileSnap.exists && hostProfileSnap.get("suspended") === true,
        blockedUids: hostUserSnap.exists ? toStringArray(hostUserSnap.get("blockedUids")) : [],
      });
    }

    const authDecision = authorizeJoinCall({
      uid,
      call,
      participant: me,
      safetyByUid,
      nowMs,
    });
    if (!authDecision.ok) {
      throw new HttpsError(authDecision.httpCode, authDecision.message);
    }

    const role = authDecision.value;
    const isHostPreJoinWhileRinging = call.state === "RINGING" && uid === call.initiatorId;
    if (call.state === "RINGING" && !isHostPreJoinWhileRinging && me?.status !== "JOINED") {
      throw new HttpsError(
        "failed-precondition",
        "Accept the call via respondToCall before joining media."
      );
    }

    const nextActive = [...new Set([...call.activeParticipantIds, uid])];
    let nextState: CallState = call.state;
    if (!isHostPreJoinWhileRinging) {
      if (call.state === "RINGING") {
        // Never bypass CONNECTING when leaving RINGING.
        nextState = "CONNECTING";
      } else if (call.state === "CONNECTING" && nextActive.length >= 2) {
        nextState = "ACTIVE";
      }
    }
    if (nextState !== call.state && !canTransitionCallState(call.state, nextState)) {
      throw new HttpsError("failed-precondition", `Invalid call transition ${call.state} -> ${nextState}.`);
    }

    // Mint token BEFORE committing participant/call mutations so any token failure
    // aborts the transaction cleanly with zero partial JOINED state.
    let issued;
    try {
      issued = signer.mintParticipantToken({
        identity: uid,
        roomName: call.roomName,
        ttlSec: DEFAULT_CALL_TOKEN_TTL_SEC,
        nowEpochSec: Math.floor(nowMs / 1000),
      });
    } catch {
      throw new HttpsError("failed-precondition", "Call media provider is not configured.");
    }
    if (!issued || typeof issued.token !== "string" || !issued.token.trim()) {
      throw new HttpsError("failed-precondition", "Call media token generation failed.");
    }

    const nextConnectedAtMs =
      nextState === "ACTIVE" && call.connectedAtMs <= 0 ? nowMs : call.connectedAtMs;

    tx.update(callRef, {
      state: nextState,
      activeParticipantIds: nextActive,
      connectedAtMs: nextConnectedAtMs,
      updatedAt: FieldValue.serverTimestamp(),
    });
    tx.set(
      callRef.collection("participants").doc(uid),
      {
        status: "JOINED",
        role,
        joinedAtMs: me?.joinedAtMs && me.joinedAtMs > 0 ? me.joinedAtMs : nowMs,
        updatedAtMs: nowMs,
      },
      { merge: true }
    );
    if (lockSnap.exists && lockSnap.get("activeCallId") === call.id) {
      tx.update(lockRef, { state: nextState, updatedAtMs: nowMs });
    }

    return {
      kind: "JOINED" as const,
      call,
      role,
      previousState: call.state,
      nextState,
      issued,
    };
  });

  if (txResult.kind === "EXPIRED") {
    await safeSendPostCommitFcm(
      db,
      txResult.call.memberUids,
      {
        eventType: "CALL_CANCEL",
        callId: txResult.call.id,
        conversationId: txResult.call.conversationId,
        callType: txResult.call.callType,
        mode: txResult.call.mode,
        state: "MISSED",
        callerId: txResult.call.initiatorId,
        callerName: txResult.call.initiatorName,
        callerAvatarUrl: txResult.call.initiatorAvatarUrl,
        endReason: "RING_TIMEOUT",
      },
      deps
    );
    throw new HttpsError("failed-precondition", "This call has expired.");
  }

  if (txResult.previousState !== txResult.nextState) {
    await safeSendPostCommitFcm(
      db,
      txResult.call.memberUids.filter((m) => m !== uid),
      {
        eventType: "CALL_STATE_CHANGED",
        callId: txResult.call.id,
        conversationId: txResult.call.conversationId,
        callType: txResult.call.callType,
        mode: txResult.call.mode,
        state: txResult.nextState,
        callerId: txResult.call.initiatorId,
        callerName: txResult.call.initiatorName,
        callerAvatarUrl: txResult.call.initiatorAvatarUrl,
      },
      deps
    );
  }

  // Return token strictly to the authenticated caller over HTTPS callable response.
  // Never written to Firestore, FCM, or logs.
  return {
    ok: true,
    callId,
    state: txResult.nextState,
    role: txResult.role,
    media: txResult.issued,
  };
}

export const joinCall = onCall(
  {
    enforceAppCheck: ENFORCE_APP_CHECK,
    secrets: [LIVEKIT_URL, LIVEKIT_API_KEY, LIVEKIT_API_SECRET],
  },
  async (request) => joinCallCore(request.auth?.uid, request.data)
);

// ---------------------------------------------------------------------------
// 4. leaveCall
// ---------------------------------------------------------------------------

export async function leaveCallCore(
  authUid: string | undefined,
  data: Record<string, unknown> | undefined,
  deps?: CallServiceDeps
) {
  const uid = requireAuthUid(authUid);
  const callId = requireDocId(data?.callId, "callId");
  const db = deps?.db ?? getDb();
  const nowMs = getNow(deps);
  const callRef = db.collection("calls").doc(callId);

  const txResult = await db.runTransaction(async (tx) => {
    const callSnap = await tx.get(callRef);
    if (!callSnap.exists) {
      throw new HttpsError("not-found", "Call not found.");
    }
    const call = mapCallRecord(callSnap.id, callSnap.data() || {});
    if (!call.memberUids.includes(uid)) {
      throw new HttpsError("permission-denied", "Not authorized for this call.");
    }

    if (isTerminalCallState(call.state)) {
      return {
        kind: "IDEMPOTENT" as const,
        call,
        state: call.state,
        endReason: call.endReason,
      };
    }

    const lockRef = db.collection("call_locks").doc(call.conversationId);
    const [participantsSnap, lockSnap] = await Promise.all([
      tx.get(callRef.collection("participants")),
      tx.get(lockRef),
    ]);
    const participants = participantsSnap.docs.map((d) => mapParticipantRecord(callId, d.id, d.data()));
    const me = participants.find((p) => p.userId === uid) ?? null;

    if (me?.status === "LEFT") {
      return {
        kind: "IDEMPOTENT" as const,
        call,
        state: call.state,
        endReason: call.endReason,
      };
    }

    const updatedParticipants = participants.map((p) =>
      p.userId === uid
        ? { ...p, status: "LEFT" as const, leftAtMs: nowMs, updatedAtMs: nowMs }
        : p
    );
    const remainingJoined = updatedParticipants.filter((p) => p.status === "JOINED");

    const shouldTerminateDirect = call.mode === "DIRECT";
    const shouldTerminateGroupNoHostWhileRinging =
      call.mode === "GROUP" &&
      (call.state === "INITIATED" || call.state === "RINGING") &&
      uid === call.initiatorId;
    const shouldTerminateGroupEmpty = call.mode === "GROUP" && remainingJoined.length === 0;

    if (shouldTerminateDirect || shouldTerminateGroupNoHostWhileRinging || shouldTerminateGroupEmpty) {
      let targetState: CallState = "ENDED";
      let endReason: CallEndReason = call.mode === "GROUP" ? "ALL_PARTICIPANTS_LEFT" : "COMPLETED";
      if (call.state === "INITIATED" || call.state === "RINGING") {
        if (uid === call.initiatorId) {
          targetState = "CANCELLED";
          endReason = "CALLER_CANCELLED";
        } else {
          targetState = "DECLINED";
          endReason = "CALLEE_DECLINED";
        }
      }

      const evMap = await readEventSnapsInTx(tx, db, call.memberUids, call.id);
      const { durationSec } = applyTerminalTransitionInTx({
        tx,
        db,
        call,
        callRef,
        participants: updatedParticipants,
        lockRef,
        lockSnap,
        existingEventSnaps: evMap,
        targetState,
        endReason,
        nowMs,
      });

      return {
        kind: "TERMINATED" as const,
        call,
        state: targetState,
        endReason,
        durationSec,
        notifyUids: call.memberUids.filter((m) => m !== uid),
      };
    }

    tx.set(
      callRef.collection("participants").doc(uid),
      { status: "LEFT", leftAtMs: nowMs, updatedAtMs: nowMs },
      { merge: true }
    );
    tx.update(callRef, {
      activeParticipantIds: remainingJoined.map((p) => p.userId),
      updatedAt: FieldValue.serverTimestamp(),
    });

    return {
      kind: "LEFT_ACTIVE" as const,
      call,
      state: call.state,
      remainingActiveIds: remainingJoined.map((p) => p.userId),
      notifyUids: call.memberUids.filter((m) => m !== uid),
    };
  });

  if (txResult.kind === "IDEMPOTENT") {
    return {
      ok: true,
      idempotent: true,
      callId,
      state: txResult.state,
      endReason: txResult.endReason,
    };
  }

  if (txResult.kind === "TERMINATED") {
    await safeSendPostCommitFcm(
      db,
      txResult.notifyUids,
      {
        eventType: "CALL_CANCEL",
        callId: txResult.call.id,
        conversationId: txResult.call.conversationId,
        callType: txResult.call.callType,
        mode: txResult.call.mode,
        state: txResult.state,
        callerId: txResult.call.initiatorId,
        callerName: txResult.call.initiatorName,
        callerAvatarUrl: txResult.call.initiatorAvatarUrl,
        endReason: txResult.endReason,
      },
      deps
    );
    return {
      ok: true,
      idempotent: false,
      callId,
      state: txResult.state,
      endReason: txResult.endReason,
      durationSec: txResult.durationSec,
    };
  }

  await safeSendPostCommitFcm(
    db,
    txResult.notifyUids,
    {
      eventType: "CALL_STATE_CHANGED",
      callId: txResult.call.id,
      conversationId: txResult.call.conversationId,
      callType: txResult.call.callType,
      mode: txResult.call.mode,
      state: txResult.state,
      callerId: txResult.call.initiatorId,
      callerName: txResult.call.initiatorName,
      callerAvatarUrl: txResult.call.initiatorAvatarUrl,
    },
    deps
  );

  return {
    ok: true,
    idempotent: false,
    callId,
    state: txResult.state,
    activeParticipantIds: txResult.remainingActiveIds,
  };
}

export const leaveCall = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => leaveCallCore(request.auth?.uid, request.data)
);

// ---------------------------------------------------------------------------
// 5. endCall
// ---------------------------------------------------------------------------

export async function endCallCore(
  authUid: string | undefined,
  data: Record<string, unknown> | undefined,
  deps?: CallServiceDeps
) {
  const uid = requireAuthUid(authUid);
  const callId = requireDocId(data?.callId, "callId");
  const db = deps?.db ?? getDb();
  const nowMs = getNow(deps);
  const callRef = db.collection("calls").doc(callId);

  const txResult = await db.runTransaction(async (tx) => {
    const callSnap = await tx.get(callRef);
    if (!callSnap.exists) {
      throw new HttpsError("not-found", "Call not found.");
    }
    const call = mapCallRecord(callSnap.id, callSnap.data() || {});
    const decision = authorizeEndCall({ uid, call });
    if (!decision.ok) {
      throw new HttpsError(decision.httpCode, decision.message);
    }
    if (decision.value === "IDEMPOTENT") {
      return {
        kind: "IDEMPOTENT" as const,
        call,
        state: call.state,
        endReason: call.endReason,
      };
    }

    const lockRef = db.collection("call_locks").doc(call.conversationId);
    const [participantsSnap, lockSnap, evMap] = await Promise.all([
      tx.get(callRef.collection("participants")),
      tx.get(lockRef),
      readEventSnapsInTx(tx, db, call.memberUids, call.id),
    ]);
    const participants = participantsSnap.docs.map((d) => mapParticipantRecord(callId, d.id, d.data()));

    let targetState: CallState;
    let endReason: CallEndReason;
    if (call.state === "INITIATED" || call.state === "RINGING") {
      targetState = "CANCELLED";
      endReason = "CALLER_CANCELLED";
    } else {
      targetState = "ENDED";
      endReason = call.mode === "GROUP" ? "HOST_ENDED" : "COMPLETED";
    }

    const { durationSec } = applyTerminalTransitionInTx({
      tx,
      db,
      call,
      callRef,
      participants,
      lockRef,
      lockSnap,
      existingEventSnaps: evMap,
      targetState,
      endReason,
      nowMs,
    });

    return {
      kind: "ENDED" as const,
      call,
      state: targetState,
      endReason,
      durationSec,
      notifyUids: call.memberUids.filter((m) => m !== uid),
    };
  });

  if (txResult.kind === "IDEMPOTENT") {
    return {
      ok: true,
      idempotent: true,
      callId,
      state: txResult.state,
      endReason: txResult.endReason,
    };
  }

  await safeSendPostCommitFcm(
    db,
    txResult.notifyUids,
    {
      eventType: "CALL_CANCEL",
      callId: txResult.call.id,
      conversationId: txResult.call.conversationId,
      callType: txResult.call.callType,
      mode: txResult.call.mode,
      state: txResult.state,
      callerId: txResult.call.initiatorId,
      callerName: txResult.call.initiatorName,
      callerAvatarUrl: txResult.call.initiatorAvatarUrl,
      endReason: txResult.endReason,
    },
    deps
  );

  return {
    ok: true,
    idempotent: false,
    callId,
    state: txResult.state,
    endReason: txResult.endReason,
    durationSec: txResult.durationSec,
  };
}

export const endCall = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => endCallCore(request.auth?.uid, request.data)
);

// ---------------------------------------------------------------------------
// 6. refreshCallToken (token-minting — requires LiveKit secrets)
// ---------------------------------------------------------------------------

export async function refreshCallTokenCore(
  authUid: string | undefined,
  data: Record<string, unknown> | undefined,
  deps?: CallServiceDeps
) {
  const uid = requireAuthUid(authUid);
  const callId = requireDocId(data?.callId, "callId");
  const db = deps?.db ?? getDb();
  const nowMs = getNow(deps);

  // Fail closed immediately if media secrets are missing/invalid.
  const signer = resolveTokenSigner(deps);

  const callRef = db.collection("calls").doc(callId);
  const [callSnap, participantSnap, callerProfileSnap, callerUserSnap] = await Promise.all([
    callRef.get(),
    callRef.collection("participants").doc(uid).get(),
    db.collection("public_profiles").doc(uid).get(),
    db.collection("users").doc(uid).get(),
  ]);

  if (!callSnap.exists) {
    throw new HttpsError("not-found", "Call not found.");
  }
  const call = mapCallRecord(callSnap.id, callSnap.data() || {});
  const participant = participantSnap.exists
    ? mapParticipantRecord(callId, uid, participantSnap.data() || {})
    : null;

  if (!participant || participant.status !== "JOINED") {
    throw new HttpsError("permission-denied", "Only joined participants can refresh call tokens.");
  }

  const safetyByUid = new Map<string, UserSafetySnapshot>();
  safetyByUid.set(uid, {
    uid,
    suspended: callerProfileSnap.exists && callerProfileSnap.get("suspended") === true,
    blockedUids: callerUserSnap.exists ? toStringArray(callerUserSnap.get("blockedUids")) : [],
  });

  if (call.mode === "DIRECT" && uid !== call.initiatorId) {
    const [hostProfileSnap, hostUserSnap] = await Promise.all([
      db.collection("public_profiles").doc(call.initiatorId).get(),
      db.collection("users").doc(call.initiatorId).get(),
    ]);
    safetyByUid.set(call.initiatorId, {
      uid: call.initiatorId,
      suspended: hostProfileSnap.exists && hostProfileSnap.get("suspended") === true,
      blockedUids: hostUserSnap.exists ? toStringArray(hostUserSnap.get("blockedUids")) : [],
    });
  }

  const authDecision = authorizeJoinCall({
    uid,
    call,
    participant,
    safetyByUid,
    nowMs,
  });
  if (!authDecision.ok) {
    throw new HttpsError(authDecision.httpCode, authDecision.message);
  }

  let issued;
  try {
    issued = signer.mintParticipantToken({
      identity: uid,
      roomName: call.roomName,
      ttlSec: DEFAULT_CALL_TOKEN_TTL_SEC,
      nowEpochSec: Math.floor(nowMs / 1000),
    });
  } catch {
    throw new HttpsError("failed-precondition", "Call media provider is not configured.");
  }

  return {
    ok: true,
    callId,
    state: call.state,
    role: authDecision.value,
    media: issued,
  };
}

export const refreshCallToken = onCall(
  {
    enforceAppCheck: ENFORCE_APP_CHECK,
    secrets: [LIVEKIT_URL, LIVEKIT_API_KEY, LIVEKIT_API_SECRET],
  },
  async (request) => refreshCallTokenCore(request.auth?.uid, request.data)
);

// ---------------------------------------------------------------------------
// 7. cleanupStaleCalls (scheduled every 1 minute)
// ---------------------------------------------------------------------------

export async function cleanupStaleCallsCore(deps?: CallServiceDeps) {
  const db = deps?.db ?? getDb();
  const nowMs = getNow(deps);

  const staleSnap = await db
    .collection("calls")
    .where("state", "==", "RINGING")
    .where("ringExpiresAtMs", "<=", nowMs)
    .limit(50)
    .get();

  let transitioned = 0;
  let skipped = 0;
  let fcmSent = 0;

  for (const doc of staleSnap.docs) {
    const callRef = doc.ref;
    const outcome = await db.runTransaction(async (tx) => {
      const snap = await tx.get(callRef);
      if (!snap.exists) return null;
      const call = mapCallRecord(snap.id, snap.data() || {});
      if (isTerminalCallState(call.state) || !isCallRingExpired(call, nowMs)) {
        return null;
      }

      const lockRef = db.collection("call_locks").doc(call.conversationId);
      const [participantsSnap, lockSnap, evMap] = await Promise.all([
        tx.get(callRef.collection("participants")),
        tx.get(lockRef),
        readEventSnapsInTx(tx, db, call.memberUids, call.id),
      ]);
      const participants = participantsSnap.docs.map((d) =>
        mapParticipantRecord(call.id, d.id, d.data())
      );

      applyTerminalTransitionInTx({
        tx,
        db,
        call,
        callRef,
        participants,
        lockRef,
        lockSnap,
        existingEventSnaps: evMap,
        targetState: "MISSED",
        endReason: "RING_TIMEOUT",
        nowMs,
      });

      return call;
    });

    if (!outcome) {
      skipped += 1;
      continue;
    }

    transitioned += 1;
    const fcmRes = await safeSendPostCommitFcm(
      db,
      outcome.memberUids,
      {
        eventType: "CALL_CANCEL",
        callId: outcome.id,
        conversationId: outcome.conversationId,
        callType: outcome.callType,
        mode: outcome.mode,
        state: "MISSED",
        callerId: outcome.initiatorId,
        callerName: outcome.initiatorName,
        callerAvatarUrl: outcome.initiatorAvatarUrl,
        endReason: "RING_TIMEOUT",
      },
      deps
    );
    fcmSent += fcmRes.sent;
  }

  return {
    scanned: staleSnap.size,
    transitioned,
    skipped,
    fcmSent,
  };
}

export const cleanupStaleCalls = onSchedule(
  {
    schedule: "every 1 minutes",
  },
  async () => {
    await cleanupStaleCallsCore();
  }
);
