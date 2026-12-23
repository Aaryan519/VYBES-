export const ALL_PERMISSIONS = [
  "view_overview",
  "manage_users",
  "moderate_content",
  "manage_reports",
  "manage_support",
  "manage_music",
  "manage_team",
  "manage_roles",
  "view_analytics",
  "manage_announcements",
  "manage_settings",
  "view_audit_logs",
] as const;

export const ALLOWED_PERMISSION_SET = new Set<string>(ALL_PERMISSIONS);

export const ASSIGNABLE_ROLES = new Set<string>([
  "ADMIN",
  "MODERATOR",
  "MUSIC_MANAGER",
  "SUPPORT",
  "ANALYTICS",
  "CUSTOM",
]);

export function filterAllowedPermissions(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  const unique = new Set<string>();
  for (const item of raw) {
    if (typeof item === "string" && ALLOWED_PERMISSION_SET.has(item)) {
      unique.add(item);
    }
  }
  return [...unique];
}

export function isValidInviteAcceptance(
  invite: { status: string; email: string; expiresAtMs: number; role: string },
  callerEmail: string,
  emailVerified: boolean,
  nowMs: number
): { ok: true } | { ok: false; reason: string } {
  if (!emailVerified) return { ok: false, reason: "EMAIL_NOT_VERIFIED" };
  if (invite.status !== "PENDING") return { ok: false, reason: `STATUS_${invite.status}` };
  if (invite.expiresAtMs > 0 && nowMs > invite.expiresAtMs) return { ok: false, reason: "EXPIRED" };
  if (invite.role === "SUPER_ADMIN" || !ASSIGNABLE_ROLES.has(invite.role)) {
    return { ok: false, reason: "DISALLOWED_ROLE" };
  }
  if (invite.email.trim().toLowerCase() !== callerEmail.trim().toLowerCase()) {
    return { ok: false, reason: "EMAIL_MISMATCH" };
  }
  return { ok: true };
}

export function shouldDeliverNotification(
  type: string,
  prefs: Record<string, unknown>
): boolean {
  const norm = type.trim().toUpperCase();
  // Always deliver critical security alerts and team invitations
  if (norm === "SECURITY" || norm === "TEAM_INVITE") return true;
  switch (norm) {
    case "LIKE":
      return prefs.notifyLikes !== false;
    case "COMMENT":
      return prefs.notifyComments !== false;
    case "MESSAGE":
      return prefs.notifyMessages !== false;
    case "FOLLOW":
      return prefs.notifyFollows !== false;
    case "MENTION":
      return prefs.notifyMentions !== false;
    case "STORY":
      return prefs.notifyStories !== false;
    case "REEL":
      return prefs.notifyReels !== false;
    case "REQUEST":
      return prefs.notifyRequests !== false;
    default:
      return true;
  }
}

export function chunkArray<T>(items: T[], size: number): T[][] {
  if (size <= 0) return [items];
  const out: T[][] = [];
  for (let i = 0; i < items.length; i += size) {
    out.push(items.slice(i, i + size));
  }
  return out;
}
