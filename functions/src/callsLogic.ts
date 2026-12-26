/**
 * Pure, framework-free domain logic for VYBES Phase 3.2 real-time calling:
 * - State machine matching Phase 3.1 CallStateMachine.kt byte-for-byte
 * - Server-side authorization matching CallAuthorization.kt byte-for-byte
 * - Sliding/fixed-window rate limiting helper
 * - Provider-agnostic LiveKit HS256 JWT token signer abstraction (no secrets stored)
 * - High-priority data-only FCM payload builder (no notification block, short TTL)
 */
import * as crypto from "crypto";

export type CallType = "AUDIO" | "VIDEO";
export type CallMode = "DIRECT" | "GROUP";
export type CallState =
  | "INITIATED"
  | "RINGING"
  | "CONNECTING"
  | "ACTIVE"
  | "ENDED"
  | "MISSED"
  | "DECLINED"
  | "CANCELLED"
  | "FAILED";

export type CallParticipantStatus =
  | "INVITED"
  | "RINGING"
  | "JOINED"
  | "DECLINED"
  | "LEFT"
  | "MISSED"
  | "KICKED";

export type CallParticipantRole = "HOST" | "PARTICIPANT";

export type CallEndReason =
  | "COMPLETED"
  | "CALLER_CANCELLED"
  | "CALLEE_DECLINED"
  | "RING_TIMEOUT"
  | "HOST_ENDED"
  | "ALL_PARTICIPANTS_LEFT"
  | "USER_BLOCKED"
  | "USER_SUSPENDED"
  | "MEDIA_ERROR"
  | "TOKEN_ERROR"
  | "NETWORK_LOST"
  | "SERVER_CLEANUP";

export type CallFcmEventType = "CALL_INVITE" | "CALL_CANCEL" | "CALL_STATE_CHANGED";

export const TERMINAL_CALL_STATES = new Set<CallState>([
  "ENDED",
  "MISSED",
  "DECLINED",
  "CANCELLED",
  "FAILED",
]);

export const TERMINAL_PARTICIPANT_STATUSES = new Set<CallParticipantStatus>([
  "DECLINED",
  "LEFT",
  "MISSED",
  "KICKED",
]);

export const MAX_GROUP_CALL_PARTICIPANTS = 16;
export const DEFAULT_RING_TIMEOUT_MS = 45_000;
export const MIN_RING_TIMEOUT_MS = 10_000;
export const MAX_RING_TIMEOUT_MS = 90_000;
export const DEFAULT_CALL_TOKEN_TTL_SEC = 900; // 15 minutes
export const MAX_CALL_TOKEN_TTL_SEC = 900;
export const MIN_CALL_TOKEN_TTL_SEC = 60;
export const DEFAULT_FCM_CALL_TTL_MS = 40_000; // 40 seconds (within 30-45s requirement)
export const INITIATE_RATE_LIMIT_MAX = 6;
export const INITIATE_RATE_LIMIT_WINDOW_MS = 60_000;

export const PERMITTED_TRANSITIONS: Record<CallState, ReadonlySet<CallState>> = {
  INITIATED: new Set<CallState>(["RINGING", "CANCELLED", "DECLINED", "MISSED", "FAILED"]),
  RINGING: new Set<CallState>(["CONNECTING", "CANCELLED", "DECLINED", "MISSED", "FAILED"]),
  CONNECTING: new Set<CallState>(["ACTIVE", "ENDED", "FAILED"]),
  ACTIVE: new Set<CallState>(["ENDED", "FAILED"]),
  ENDED: new Set<CallState>(),
  MISSED: new Set<CallState>(),
  DECLINED: new Set<CallState>(),
  CANCELLED: new Set<CallState>(),
  FAILED: new Set<CallState>(),
};

export interface CallRecord {
  id: string;
  conversationId: string;
  callType: CallType;
  mode: CallMode;
  initiatorId: string;
  initiatorName: string;
  initiatorAvatarUrl: string;
  memberUids: string[];
  invitedUids: string[];
  activeParticipantIds: string[];
  state: CallState;
  endReason: string;
  roomName: string;
  ringExpiresAtMs: number;
  startedAtMs: number;
  connectedAtMs: number;
  endedAtMs: number;
  durationSec: number;
}

export interface CallParticipantRecord {
  callId: string;
  userId: string;
  displayName: string;
  avatarUrl: string;
  role: CallParticipantRole;
  status: CallParticipantStatus;
  muted: boolean;
  videoEnabled: boolean;
  joinedAtMs: number;
  leftAtMs: number;
  updatedAtMs: number;
}

export interface ConversationSnapshot {
  id: string;
  memberUids: string[];
  groupChat: boolean;
  isRequest?: boolean;
  requestStatus?: string;
}

export interface UserSafetySnapshot {
  uid: string;
  suspended: boolean;
  blockedUids: string[];
  notifyCalls?: boolean;
}

export type AuthDecision<T> =
  | { ok: true; value: T }
  | { ok: false; code: string; httpCode: "unauthenticated" | "permission-denied" | "invalid-argument" | "failed-precondition" | "already-exists" | "resource-exhausted"; message: string };

export interface AuthorizedCallPlan {
  mode: CallMode;
  callType: CallType;
  initiatorId: string;
  authoritativeMemberUids: string[];
  invitedUids: string[];
  excludedBlockedOrSuspendedUids: string[];
  ringTimeoutMs: number;
}

export function isTerminalCallState(state: CallState): boolean {
  return TERMINAL_CALL_STATES.has(state);
}

export function isCallRingExpired(call: Pick<CallRecord, "state" | "ringExpiresAtMs">, nowMs: number): boolean {
  return (
    (call.state === "INITIATED" || call.state === "RINGING") &&
    call.ringExpiresAtMs > 0 &&
    nowMs >= call.ringExpiresAtMs
  );
}

export function parseCallType(raw: unknown): CallType | null {
  const norm = typeof raw === "string" ? raw.trim().toUpperCase() : "";
  if (norm === "AUDIO" || norm === "VIDEO") return norm;
  return null;
}

export function isSafeDocId(raw: unknown): raw is string {
  return typeof raw === "string" && /^[a-zA-Z0-9_-]{1,160}$/.test(raw.trim());
}

export function canTransitionCallState(from: CallState, to: CallState): boolean {
  return PERMITTED_TRANSITIONS[from]?.has(to) ?? false;
}

export function deriveParticipantRole(
  call: Pick<CallRecord, "initiatorId" | "memberUids">,
  uid: string
): CallParticipantRole | null {
  if (!uid || !call.memberUids.includes(uid)) return null;
  return uid === call.initiatorId ? "HOST" : "PARTICIPANT";
}

export function authorizeInitiateCall(params: {
  callerUid: string;
  requestedCallType: unknown;
  conversation: ConversationSnapshot | null;
  safetyByUid: Map<string, UserSafetySnapshot>;
  existingActiveCall: Pick<CallRecord, "state" | "ringExpiresAtMs"> | null;
  ringTimeoutMs?: unknown;
  nowMs: number;
}): AuthDecision<AuthorizedCallPlan> {
  if (!params.callerUid) {
    return { ok: false, code: "UNAUTHENTICATED", httpCode: "unauthenticated", message: "Authentication required." };
  }
  const callType = parseCallType(params.requestedCallType);
  if (!callType) {
    return { ok: false, code: "INVALID_CALL_TYPE", httpCode: "invalid-argument", message: "callType must be AUDIO or VIDEO." };
  }
  const rawTimeout = params.ringTimeoutMs === undefined || params.ringTimeoutMs === null
    ? DEFAULT_RING_TIMEOUT_MS
    : Number(params.ringTimeoutMs);
  if (!Number.isFinite(rawTimeout) || rawTimeout < MIN_RING_TIMEOUT_MS || rawTimeout > MAX_RING_TIMEOUT_MS) {
    return {
      ok: false,
      code: "INVALID_RING_TIMEOUT",
      httpCode: "invalid-argument",
      message: "Ring timeout must be between 10s and 90s.",
    };
  }
  const conv = params.conversation;
  if (!conv || !conv.id) {
    return { ok: false, code: "INVALID_CONVERSATION", httpCode: "invalid-argument", message: "Conversation not found." };
  }
  const cleanMembers = [...new Set(conv.memberUids.map((u) => String(u).trim()).filter(Boolean))];
  if (!cleanMembers.includes(params.callerUid)) {
    return { ok: false, code: "NOT_CONVERSATION_MEMBER", httpCode: "permission-denied", message: "Caller is not a member of this conversation." };
  }
  const reqStatus = String(conv.requestStatus || "ACCEPTED").trim().toUpperCase();
  if (reqStatus === "DECLINED") {
    return { ok: false, code: "CONVERSATION_DECLINED", httpCode: "permission-denied", message: "Calls are blocked in a declined message request." };
  }
  if (conv.isRequest === true || reqStatus === "PENDING") {
    return { ok: false, code: "CONVERSATION_REQUEST_PENDING", httpCode: "failed-precondition", message: "Accept the message request before calling." };
  }

  const callerSafety = params.safetyByUid.get(params.callerUid) ?? { uid: params.callerUid, suspended: false, blockedUids: [] };
  if (callerSafety.suspended) {
    return { ok: false, code: "CALLER_SUSPENDED", httpCode: "permission-denied", message: "Suspended accounts cannot place calls." };
  }

  if (
    params.existingActiveCall &&
    !isTerminalCallState(params.existingActiveCall.state) &&
    !isCallRingExpired(params.existingActiveCall, params.nowMs)
  ) {
    return {
      ok: false,
      code: "CALL_ALREADY_ACTIVE",
      httpCode: "already-exists",
      message: "A call is already active or ringing in this conversation.",
    };
  }

  const mode: CallMode = conv.groupChat ? "GROUP" : "DIRECT";
  const otherMembers = cleanMembers.filter((u) => u !== params.callerUid).sort();
  if (mode === "DIRECT" && otherMembers.length !== 1) {
    return { ok: false, code: "INVALID_CALL_MODE", httpCode: "failed-precondition", message: "Direct calls require exactly two distinct members." };
  }
  if (mode === "GROUP" && cleanMembers.length > MAX_GROUP_CALL_PARTICIPANTS) {
    return {
      ok: false,
      code: "CALL_SIZE_EXCEEDED",
      httpCode: "failed-precondition",
      message: `Group calls support up to ${MAX_GROUP_CALL_PARTICIPANTS} participants.`,
    };
  }
  if (otherMembers.length === 0) {
    return { ok: false, code: "NO_ELIGIBLE_RECIPIENTS", httpCode: "failed-precondition", message: "No eligible recipients available." };
  }

  const eligibleCallees: string[] = [];
  const excluded: string[] = [];
  for (const calleeUid of otherMembers) {
    const calleeSafety = params.safetyByUid.get(calleeUid) ?? { uid: calleeUid, suspended: false, blockedUids: [] };
    const blocked =
      callerSafety.blockedUids.includes(calleeUid) ||
      calleeSafety.blockedUids.includes(params.callerUid);
    if (blocked) {
      if (mode === "DIRECT") {
        return { ok: false, code: "USER_BLOCKED", httpCode: "permission-denied", message: "Cannot call a blocked user." };
      }
      excluded.push(calleeUid);
      continue;
    }
    if (calleeSafety.suspended) {
      if (mode === "DIRECT") {
        return { ok: false, code: "PEER_SUSPENDED", httpCode: "permission-denied", message: "Account is currently unavailable for calls." };
      }
      excluded.push(calleeUid);
      continue;
    }
    eligibleCallees.push(calleeUid);
  }

  if (eligibleCallees.length === 0) {
    return { ok: false, code: "NO_ELIGIBLE_RECIPIENTS", httpCode: "failed-precondition", message: "No eligible recipients remain." };
  }

  return {
    ok: true,
    value: {
      mode,
      callType,
      initiatorId: params.callerUid,
      authoritativeMemberUids: [params.callerUid, ...eligibleCallees].sort(),
      invitedUids: eligibleCallees,
      excludedBlockedOrSuspendedUids: excluded,
      ringTimeoutMs: Math.round(rawTimeout),
    },
  };
}

export function authorizeJoinCall(params: {
  uid: string;
  call: CallRecord;
  participant: CallParticipantRecord | null;
  safetyByUid: Map<string, UserSafetySnapshot>;
  nowMs: number;
}): AuthDecision<CallParticipantRole> {
  if (!params.uid) {
    return { ok: false, code: "UNAUTHENTICATED", httpCode: "unauthenticated", message: "Authentication required." };
  }
  if (isTerminalCallState(params.call.state)) {
    return { ok: false, code: "CALL_TERMINAL", httpCode: "failed-precondition", message: "This call has already ended." };
  }
  if (isCallRingExpired(params.call, params.nowMs)) {
    return { ok: false, code: "RING_EXPIRED", httpCode: "failed-precondition", message: "This call has expired." };
  }
  const role = deriveParticipantRole(params.call, params.uid);
  if (!role) {
    return { ok: false, code: "NOT_CALL_MEMBER", httpCode: "permission-denied", message: "Not authorized for this call." };
  }
  if (params.participant?.status === "KICKED") {
    return { ok: false, code: "PARTICIPANT_KICKED", httpCode: "permission-denied", message: "Participant was removed from this call." };
  }
  const callerSafety = params.safetyByUid.get(params.uid) ?? { uid: params.uid, suspended: false, blockedUids: [] };
  if (callerSafety.suspended) {
    return { ok: false, code: "CALLER_SUSPENDED", httpCode: "permission-denied", message: "Suspended accounts cannot join calls." };
  }
  if (params.call.mode === "DIRECT" && params.uid !== params.call.initiatorId) {
    const hostSafety = params.safetyByUid.get(params.call.initiatorId) ?? { uid: params.call.initiatorId, suspended: false, blockedUids: [] };
    if (
      callerSafety.blockedUids.includes(params.call.initiatorId) ||
      hostSafety.blockedUids.includes(params.uid)
    ) {
      return { ok: false, code: "USER_BLOCKED", httpCode: "permission-denied", message: "Cannot join a call with a blocked user." };
    }
  }
  return { ok: true, value: role };
}

export function authorizeEndCall(params: {
  uid: string;
  call: CallRecord;
}): AuthDecision<"TERMINATE" | "IDEMPOTENT"> {
  if (!params.uid) {
    return { ok: false, code: "UNAUTHENTICATED", httpCode: "unauthenticated", message: "Authentication required." };
  }
  const role = deriveParticipantRole(params.call, params.uid);
  if (!role) {
    return { ok: false, code: "NOT_CALL_MEMBER", httpCode: "permission-denied", message: "Not a member of this call." };
  }
  if (isTerminalCallState(params.call.state)) {
    return { ok: true, value: "IDEMPOTENT" };
  }
  if ((params.call.state === "INITIATED" || params.call.state === "RINGING") && role !== "HOST") {
    return {
      ok: false,
      code: "HOST_REQUIRED",
      httpCode: "permission-denied",
      message: "Only the caller can cancel a ringing call; use respondToCall with DECLINE instead.",
    };
  }
  if (params.call.mode === "GROUP" && role !== "HOST") {
    return { ok: false, code: "HOST_REQUIRED", httpCode: "permission-denied", message: "Only the host can end a group call for everyone." };
  }
  return { ok: true, value: "TERMINATE" };
}

export interface RateLimitWindowState {
  timestampsMs: number[];
}

export function evaluateRateLimit(
  existing: RateLimitWindowState | null | undefined,
  nowMs: number,
  maxRequests = INITIATE_RATE_LIMIT_MAX,
  windowMs = INITIATE_RATE_LIMIT_WINDOW_MS
): { allowed: boolean; nextTimestampsMs: number[]; retryAfterSec: number } {
  const cutoff = nowMs - windowMs;
  const recent = Array.isArray(existing?.timestampsMs)
    ? existing!.timestampsMs.filter((t) => typeof t === "number" && Number.isFinite(t) && t > cutoff)
    : [];
  if (recent.length >= maxRequests) {
    const oldest = Math.min(...recent);
    const retryAfterSec = Math.max(1, Math.ceil((oldest + windowMs - nowMs) / 1000));
    return { allowed: false, nextTimestampsMs: recent, retryAfterSec };
  }
  return { allowed: true, nextTimestampsMs: [...recent, nowMs], retryAfterSec: 0 };
}

export function computeDurationSec(connectedAtMs: number, endedAtMs: number): number {
  if (!Number.isFinite(connectedAtMs) || connectedAtMs <= 0 || endedAtMs <= connectedAtMs) {
    return 0;
  }
  return Math.floor((endedAtMs - connectedAtMs) / 1000);
}

export function finalizeParticipantsMap(
  participants: CallParticipantRecord[],
  targetState: CallState,
  nowMs: number
): CallParticipantRecord[] {
  const waitStatus: CallParticipantStatus = targetState === "MISSED" ? "MISSED" : "LEFT";
  return participants.map((p) => {
    if (TERMINAL_PARTICIPANT_STATUSES.has(p.status)) return p;
    if (p.status === "JOINED") {
      return {
        ...p,
        status: "LEFT",
        leftAtMs: p.leftAtMs > 0 ? p.leftAtMs : nowMs,
        updatedAtMs: nowMs,
      };
    }
    return {
      ...p,
      status: waitStatus,
      updatedAtMs: nowMs,
    };
  });
}

// --- LiveKit Token-Signing Abstraction ---

export interface CallTokenRequest {
  identity: string; // Authenticated Firebase UID
  roomName: string; // Opaque server-generated room UUID
  ttlSec: number;
  nowEpochSec?: number;
}

export interface IssuedCallToken {
  provider: "LIVEKIT";
  url: string;
  token: string;
  roomName: string;
  identity: string;
  expiresAtEpochSec: number;
}

export interface CallTokenSigner {
  mintParticipantToken(req: CallTokenRequest): IssuedCallToken;
}

export interface LiveKitCredentials {
  url: string;
  apiKey: string;
  apiSecret: string;
}

function base64UrlEncode(input: Buffer | string): string {
  return Buffer.from(input)
    .toString("base64")
    .replace(/=/g, "")
    .replace(/\+/g, "-")
    .replace(/\//g, "_");
}

/**
 * Production LiveKit HS256 JWT token signer using Node's built-in crypto module.
 * Enforces:
 * - Fail-closed when URL / API key / API secret are missing or malformed.
 * - Authenticated UID bound to `sub`.
 * - Room-scoped grants with roomCreate, roomAdmin, roomList, roomRecord ALL disabled.
 * - Bounded short TTL (60s..900s).
 */
export function createLiveKitTokenSigner(creds: LiveKitCredentials): CallTokenSigner {
  const url = String(creds.url || "").trim();
  const apiKey = String(creds.apiKey || "").trim();
  const apiSecret = String(creds.apiSecret || "").trim();

  if (!url || !apiKey || !apiSecret) {
    throw new Error("CALL_PROVIDER_NOT_CONFIGURED: LiveKit credentials are not configured.");
  }
  if (!/^wss?:\/\/[^\s/]+/i.test(url)) {
    throw new Error("CALL_PROVIDER_NOT_CONFIGURED: LiveKit URL must use wss:// or ws://.");
  }

  return {
    mintParticipantToken(req: CallTokenRequest): IssuedCallToken {
      const identity = String(req.identity || "").trim();
      const roomName = String(req.roomName || "").trim();
      if (!identity || !roomName) {
        throw new Error("INVALID_TOKEN_REQUEST: identity and roomName are required.");
      }
      const clampedTtl = Math.min(
        Math.max(Math.floor(req.ttlSec || DEFAULT_CALL_TOKEN_TTL_SEC), MIN_CALL_TOKEN_TTL_SEC),
        MAX_CALL_TOKEN_TTL_SEC
      );
      const nowSec = Math.floor(req.nowEpochSec ?? Date.now() / 1000);
      const expSec = nowSec + clampedTtl;

      const header = base64UrlEncode(JSON.stringify({ alg: "HS256", typ: "JWT" }));
      const payload = base64UrlEncode(
        JSON.stringify({
          iss: apiKey,
          sub: identity,
          jti: crypto.randomUUID(),
          nbf: nowSec - 5,
          exp: expSec,
          video: {
            room: roomName,
            roomJoin: true,
            roomCreate: false,
            roomAdmin: false,
            roomList: false,
            roomRecord: false,
            canPublish: true,
            canSubscribe: true,
            canPublishData: true,
          },
        })
      );
      const signingInput = `${header}.${payload}`;
      const signature = base64UrlEncode(
        crypto.createHmac("sha256", apiSecret).update(signingInput).digest()
      );
      return {
        provider: "LIVEKIT",
        url,
        token: `${signingInput}.${signature}`,
        roomName,
        identity,
        expiresAtEpochSec: expSec,
      };
    },
  };
}

// --- High-Priority Data-Only FCM Payload Builder ---

export interface CallFcmPayloadParams {
  eventType: CallFcmEventType;
  callId: string;
  conversationId: string;
  callType: CallType;
  mode: CallMode;
  state: CallState;
  callerId: string;
  callerName: string;
  callerAvatarUrl?: string;
  expiresAtMs?: number;
  endReason?: string;
  ttlMs?: number;
}

export interface DataOnlyFcmMessageSpec {
  data: Record<string, string>;
  android: {
    priority: "high";
    ttl: number;
  };
}

const FORBIDDEN_FCM_KEY_PATTERN = /(token|secret|jwt|sdp|ice|candidate|password|apikey|api_key)/i;

/**
 * Builds a strictly data-only, high-priority Android FCM message for call signalling.
 * Deliberately omits any `notification` block so backgrounded/killed Android clients
 * always execute `onMessageReceived()`, and enforces short TTL (30–45s).
 */
export function buildCallDataOnlyFcmSpec(params: CallFcmPayloadParams): DataOnlyFcmMessageSpec {
  const safeTtlMs = Math.min(Math.max(Math.floor(params.ttlMs ?? DEFAULT_FCM_CALL_TTL_MS), 30_000), 45_000);
  const data: Record<string, string> = {
    type: params.eventType,
    callId: String(params.callId).slice(0, 120),
    conversationId: String(params.conversationId).slice(0, 120),
    callType: params.callType,
    mode: params.mode,
    state: params.state,
    callerId: String(params.callerId).slice(0, 128),
    callerName: String(params.callerName || "VYBES User").slice(0, 80),
    callerAvatarUrl: String(params.callerAvatarUrl || "").slice(0, 500),
  };
  if (params.expiresAtMs && params.expiresAtMs > 0) {
    data.expiresAtMs = String(Math.floor(params.expiresAtMs));
  }
  if (params.endReason) {
    data.endReason = String(params.endReason).slice(0, 48);
  }

  for (const key of Object.keys(data)) {
    if (FORBIDDEN_FCM_KEY_PATTERN.test(key)) {
      throw new Error(`Unsafe FCM call payload key rejected: ${key}`);
    }
  }

  return {
    data,
    android: {
      priority: "high",
      ttl: safeTtlMs,
    },
  };
}

export function shouldSendCallPush(prefs: Record<string, unknown> | null | undefined): boolean {
  if (!prefs || typeof prefs !== "object") return true;
  return prefs.notifyCalls !== false;
}
