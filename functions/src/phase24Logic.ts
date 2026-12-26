export type ScheduledStatus = "SCHEDULED" | "PUBLISHING" | "PUBLISHED" | "CANCELLED" | "FAILED";

export const MAX_SCHEDULE_RETRIES = 3;

export interface ScheduledPostDecision {
  action: "SKIP_NOT_DUE" | "SKIP_TERMINAL" | "SKIP_MAX_RETRIES" | "PUBLISH";
  targetPostId: string;
  reason?: string;
}

/**
 * Pure state-transition guard for scheduled posts.
 * Prevents early publishing, duplicate publishing, retries on terminal docs,
 * and runaway retries. Uses scheduleId as the deterministic target post ID.
 */
export function evaluateScheduledPostTransition(params: {
  scheduleId: string;
  status: string;
  scheduledForMs: number;
  nowMs: number;
  attemptCount: number;
  targetPostExists: boolean;
}): ScheduledPostDecision {
  const targetPostId = params.scheduleId.trim();
  const status = (params.status || "").toUpperCase();

  if (status === "PUBLISHED" || status === "CANCELLED" || status === "PUBLISHING") {
    return { action: "SKIP_TERMINAL", targetPostId, reason: `status=${status}` };
  }
  if (params.targetPostExists) {
    return { action: "SKIP_TERMINAL", targetPostId, reason: "target_post_already_exists" };
  }
  if (status !== "SCHEDULED" && status !== "FAILED") {
    return { action: "SKIP_TERMINAL", targetPostId, reason: `unknown_status=${status}` };
  }
  if (!Number.isFinite(params.scheduledForMs) || params.scheduledForMs > params.nowMs) {
    return { action: "SKIP_NOT_DUE", targetPostId, reason: "not_due_yet" };
  }
  if ((params.attemptCount || 0) >= MAX_SCHEDULE_RETRIES) {
    return { action: "SKIP_MAX_RETRIES", targetPostId, reason: "max_retries_exceeded" };
  }
  return { action: "PUBLISH", targetPostId };
}

export interface StickerStatUpdate {
  totalResponses: number;
  optionCounts: number[];
}

/**
 * Computes next aggregate counts for a story sticker response (idempotent per response doc).
 */
export function computeStickerStatDelta(
  existingTotal: unknown,
  existingOptions: unknown,
  stickerType: string,
  selectedOptionIndex: number
): StickerStatUpdate {
  const baseTotal = typeof existingTotal === "number" && Number.isFinite(existingTotal) && existingTotal >= 0
    ? Math.floor(existingTotal)
    : 0;
  const counts: number[] = Array.isArray(existingOptions)
    ? existingOptions.slice(0, 4).map((v) => (typeof v === "number" && Number.isFinite(v) && v >= 0 ? Math.floor(v) : 0))
    : [0, 0, 0, 0];
  while (counts.length < 4) counts.push(0);

  if ((stickerType === "POLL" || stickerType === "QUIZ") && selectedOptionIndex >= 0 && selectedOptionIndex < 4) {
    counts[selectedOptionIndex] += 1;
  }

  return {
    totalResponses: baseTotal + 1,
    optionCounts: counts,
  };
}

export function formatUtcDateId(nowMs: number): string {
  const d = new Date(nowMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, "0");
  const day = String(d.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

export interface DailyInsightSnapshot {
  dateId: string;
  followersCount: number;
  postsCount: number;
  reelsCount: number;
  totalLikes: number;
  totalComments: number;
  totalViews: number;
}

/**
 * Builds an honest daily insight snapshot using only real stored counters.
 */
export function buildDailyInsightSnapshotDoc(params: {
  dateId: string;
  followersCount: number;
  postsCount: number;
  reelsCount: number;
  totalLikes: number;
  totalComments: number;
  totalViews: number;
}): DailyInsightSnapshot {
  const clamp = (n: number) => (Number.isFinite(n) && n >= 0 ? Math.floor(n) : 0);
  return {
    dateId: params.dateId,
    followersCount: clamp(params.followersCount),
    postsCount: clamp(params.postsCount),
    reelsCount: clamp(params.reelsCount),
    totalLikes: clamp(params.totalLikes),
    totalComments: clamp(params.totalComments),
    totalViews: clamp(params.totalViews),
  };
}

export function sanitizeChannelTopic(channelId: string): string {
  const clean = channelId.replace(/[^a-zA-Z0-9_\-]/g, "_").slice(0, 120);
  return `vybes_channel_${clean}`;
}

/**
 * Verifies a broadcast channel message may update channel preview metadata and trigger FCM topic fanout.
 */
export function shouldSendBroadcastFanout(params: {
  channelDeleted: boolean;
  ownerId: string;
  moderatorUids: string[];
  senderId: string;
}): boolean {
  if (params.channelDeleted) return false;
  if (!params.senderId) return false;
  if (params.senderId === params.ownerId) return true;
  return Array.isArray(params.moderatorUids) && params.moderatorUids.includes(params.senderId);
}
