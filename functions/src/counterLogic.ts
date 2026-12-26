/**
 * Pure, deterministic counter delta and idempotency helpers for VYBES.
 * Keeps counter reconciliation safe under duplicate trigger deliveries,
 * retries, deletions, and concurrent updates.
 */

export type WriteTransition = "CREATE" | "DELETE" | "UPDATE" | "NOOP";

export function classifyWriteTransition(
  beforeExists: boolean,
  afterExists: boolean
): WriteTransition {
  if (!beforeExists && afterExists) return "CREATE";
  if (beforeExists && !afterExists) return "DELETE";
  if (beforeExists && afterExists) return "UPDATE";
  return "NOOP";
}

export function computeCounterDelta(
  beforeExists: boolean,
  afterExists: boolean
): number {
  const transition = classifyWriteTransition(beforeExists, afterExists);
  if (transition === "CREATE") return 1;
  if (transition === "DELETE") return -1;
  return 0;
}

export function applyClampedDelta(currentValue: unknown, delta: number): number {
  const base =
    typeof currentValue === "number" && Number.isFinite(currentValue)
      ? Math.max(0, Math.floor(currentValue))
      : 0;
  return Math.max(0, base + delta);
}

export interface IdempotencyDecision {
  shouldApply: boolean;
  reason: "APPLY" | "DUPLICATE_EVENT" | "NO_DELTA";
}

export function evaluateCounterEvent(
  alreadyProcessed: boolean,
  delta: number
): IdempotencyDecision {
  if (alreadyProcessed) {
    return { shouldApply: false, reason: "DUPLICATE_EVENT" };
  }
  if (delta === 0) {
    return { shouldApply: false, reason: "NO_DELTA" };
  }
  return { shouldApply: true, reason: "APPLY" };
}

export function sanitizeCounterEventId(eventId: string, scope: string): string {
  const raw = `${scope}_${eventId}`.replace(/[^a-zA-Z0-9_-]/g, "_");
  return raw.slice(0, 180);
}
