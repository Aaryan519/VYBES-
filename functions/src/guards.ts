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

export const ALL_VYBES_ROLES = new Set<string>([
  "SUPER_ADMIN",
  ...ASSIGNABLE_ROLES,
]);

export const VYBES_CLAIM_KEYS = [
  "vybesSuperAdmin",
  "vybesRole",
  "vybesPermissions",
] as const;

export const SHARED_DEFAULT_STORAGE_BUCKET = "gen-lang-client-0495321550.firebasestorage.app";
export const SUGGESTED_VYBES_STORAGE_BUCKET = "vybes-kxzpmr-media";
export const NAMED_VYBES_FIRESTORE_DATABASE_ID =
  "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";
export const DEFAULT_SUPER_ADMIN_EMAIL = "imaryan315@gmail.com";
export const SHARED_AUTH_DELETE_CONFIRM_PHRASE = "DELETE_SHARED_AUTH_ACCOUNT";
const FUNCTIONS_REGION_REGEX = /^[a-z]+-[a-z]+\d+$/;
const EMAIL_BASIC_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const UID_SAFE_REGEX = /^[a-zA-Z0-9:_-]{6,128}$/;

export interface VybesClaimsPatch {
  vybesSuperAdmin: boolean;
  vybesRole: string;
  vybesPermissions: string[];
}

export interface ExtractedVybesClaims {
  vybesRole: string;
  vybesSuperAdmin: boolean;
  vybesPermissions: string[];
  isModeratorOrAbove: boolean;
}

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

/**
 * Extracts strictly VYBES-namespaced custom claims from a decoded Firebase ID token.
 * Deliberately ignores generic `role`, `superAdmin`, and `permissions` claims that
 * may belong to sibling applications sharing this Firebase project. Fails closed
 * on missing or malformed claim values.
 */
export function extractVybesAuthClaims(token: Record<string, unknown> | null | undefined): ExtractedVybesClaims {
  if (!token || typeof token !== "object") {
    return {
      vybesRole: "",
      vybesSuperAdmin: false,
      vybesPermissions: [],
      isModeratorOrAbove: false,
    };
  }
  const rawRole = typeof token.vybesRole === "string" ? token.vybesRole.trim().toUpperCase() : "";
  const validRole = ALL_VYBES_ROLES.has(rawRole) ? rawRole : "";
  const isSuperFlag = token.vybesSuperAdmin === true;
  const vybesSuperAdmin = isSuperFlag || validRole === "SUPER_ADMIN";
  const effectiveRole = vybesSuperAdmin ? "SUPER_ADMIN" : validRole;
  const vybesPermissions = vybesSuperAdmin
    ? [...ALL_PERMISSIONS]
    : filterAllowedPermissions(token.vybesPermissions);
  const isModeratorOrAbove =
    vybesSuperAdmin || effectiveRole === "ADMIN" || effectiveRole === "MODERATOR";

  return {
    vybesRole: effectiveRole,
    vybesSuperAdmin,
    vybesPermissions,
    isModeratorOrAbove,
  };
}

/**
 * Merges VYBES-owned claims into a user's existing Firebase Auth customClaims map
 * without overwriting or dropping unrelated claims owned by sibling apps.
 */
export function mergeVybesClaims(
  existingClaims: Record<string, unknown> | null | undefined,
  patch: VybesClaimsPatch
): Record<string, unknown> {
  const base: Record<string, unknown> =
    existingClaims && typeof existingClaims === "object" && !Array.isArray(existingClaims)
      ? { ...existingClaims }
      : {};
  const safeRole = typeof patch.vybesRole === "string" ? patch.vybesRole.trim().toUpperCase() : "";
  if (!ALL_VYBES_ROLES.has(safeRole)) {
    throw new Error(`Invalid VYBES role: ${safeRole}`);
  }
  const isSuper = patch.vybesSuperAdmin === true || safeRole === "SUPER_ADMIN";
  base.vybesSuperAdmin = isSuper;
  base.vybesRole = isSuper ? "SUPER_ADMIN" : safeRole;
  base.vybesPermissions = isSuper
    ? [...ALL_PERMISSIONS]
    : filterAllowedPermissions(patch.vybesPermissions);
  return base;
}

/**
 * Removes ONLY VYBES-owned custom claims while preserving every unrelated claim
 * belonging to sibling apps sharing the Firebase Auth project.
 * Returns null if no claims remain (Firebase Admin SDK semantics).
 */
export function stripVybesClaims(
  existingClaims: Record<string, unknown> | null | undefined
): Record<string, unknown> | null {
  if (!existingClaims || typeof existingClaims !== "object" || Array.isArray(existingClaims)) {
    return null;
  }
  const next: Record<string, unknown> = { ...existingClaims };
  for (const key of VYBES_CLAIM_KEYS) {
    delete next[key];
  }
  return Object.keys(next).length > 0 ? next : null;
}

/**
 * Resolves the dedicated VYBES Cloud Storage bucket from environment variables.
 * Fails safely instead of silently falling back to the shared default bucket.
 */
export function resolveVybesStorageBucket(
  env: Record<string, string | undefined>
): string {
  const raw = String(env.VYBES_STORAGE_BUCKET || "").trim();
  if (!raw) {
    throw new Error(
      `VYBES_STORAGE_BUCKET is not configured. Refusing to fall back to the shared default bucket (${SHARED_DEFAULT_STORAGE_BUCKET}).`
    );
  }
  if (raw.includes("..") || raw.includes("/") || !/^[a-z0-9][a-z0-9._-]{1,220}[a-z0-9]$/.test(raw)) {
    throw new Error(`Invalid VYBES_STORAGE_BUCKET name: ${raw}`);
  }
  if (
    raw === SHARED_DEFAULT_STORAGE_BUCKET &&
    env.VYBES_ALLOW_SHARED_DEFAULT_BUCKET !== "true"
  ) {
    throw new Error(
      `Refusing to target shared default bucket (${SHARED_DEFAULT_STORAGE_BUCKET}). Configure a dedicated VYBES bucket (e.g. ${SUGGESTED_VYBES_STORAGE_BUCKET}).`
    );
  }
  return raw;
}

/**
 * Evaluates whether deleting the shared Firebase Auth identity has been explicitly confirmed.
 * Defaults strictly to false so sibling apps are never silently impacted.
 */
export function shouldDeleteSharedAuthIdentity(payload: Record<string, unknown> | null | undefined): boolean {
  if (!payload || typeof payload !== "object") return false;
  return (
    payload.deleteSharedAuthIdentity === true &&
    payload.confirmDeleteSharedIdentity === SHARED_AUTH_DELETE_CONFIRM_PHRASE
  );
}

/**
 * Constructs a non-PII audit_logs entry for VYBES account deletion outcomes,
 * recording partial failures accurately without storing emails or secrets.
 */
export function buildAccountDeletionAuditEntry(params: {
  uid: string;
  storageCleanup: string;
  authIdentityDeleted: boolean;
  partialFailures: string[];
}): {
  actorUid: string;
  actorName: string;
  actorRole: string;
  action: string;
  targetType: string;
  targetId: string;
  summary: string;
} {
  const hasFailures = params.partialFailures.length > 0;
  return {
    actorUid: params.uid,
    actorName: "VYBES User",
    actorRole: "USER",
    action: hasFailures ? "ACCOUNT_DELETION_PARTIAL" : "ACCOUNT_DELETION_COMPLETED",
    targetType: "account",
    targetId: params.uid.slice(0, 160),
    summary: `vybesDataDeleted=true, storageCleanup=${params.storageCleanup}, authIdentityDeleted=${params.authIdentityDeleted}, failures=[${params.partialFailures.join(",")}]`.slice(0, 500),
  };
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
    case "CALL":
    case "CALL_INVITE":
      return prefs.notifyCalls !== false;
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

/**
 * Resolves the explicit Cloud Functions v2 deployment region from environment variables.
 * Never guesses or hardcodes an unverified production region.
 * When `required === true`, throws if VYBES_FUNCTIONS_REGION is blank.
 */
export function resolveVybesFunctionsRegion(
  env: Record<string, string | undefined>,
  options: { required?: boolean } = {}
): string | null {
  const raw = String(env.VYBES_FUNCTIONS_REGION || "").trim();
  if (!raw) {
    if (options.required) {
      throw new Error(
        "VYBES_FUNCTIONS_REGION is required before deployment. Verify the deployed region via `firebase functions:list --project gen-lang-client-0495321550`."
      );
    }
    return null;
  }
  if (!FUNCTIONS_REGION_REGEX.test(raw)) {
    throw new Error(`Invalid VYBES_FUNCTIONS_REGION format: ${raw}`);
  }
  return raw;
}

/**
 * Resolves and validates the named VYBES Firestore database ID.
 * Defaults to the known VYBES named database ID and explicitly rejects `(default)`.
 */
export function resolveVybesFirestoreDatabaseId(
  env: Record<string, string | undefined>
): string {
  const raw = String(env.VYBES_FIRESTORE_DATABASE_ID || NAMED_VYBES_FIRESTORE_DATABASE_ID).trim();
  if (!raw || raw === "(default)" || raw.toLowerCase() === "default") {
    throw new Error(
      `Refusing to target the default Firestore database. Configure VYBES_FIRESTORE_DATABASE_ID=${NAMED_VYBES_FIRESTORE_DATABASE_ID}.`
    );
  }
  if (raw !== NAMED_VYBES_FIRESTORE_DATABASE_ID) {
    throw new Error(
      `Unexpected VYBES_FIRESTORE_DATABASE_ID (${raw}). Expected ${NAMED_VYBES_FIRESTORE_DATABASE_ID}.`
    );
  }
  return raw;
}

/**
 * Validates Super Admin identity environment variables without exposing sensitive values.
 */
export function validateVybesSuperAdminEnv(
  env: Record<string, string | undefined>
): { superAdminEmail: string; superAdminUid: string } {
  const email = String(env.VYBES_SUPER_ADMIN_EMAIL || DEFAULT_SUPER_ADMIN_EMAIL)
    .trim()
    .toLowerCase();
  if (!EMAIL_BASIC_REGEX.test(email)) {
    throw new Error(`Invalid VYBES_SUPER_ADMIN_EMAIL: ${email}`);
  }
  const uid = String(env.VYBES_SUPER_ADMIN_UID || "").trim();
  if (uid && !UID_SAFE_REGEX.test(uid)) {
    throw new Error("Invalid VYBES_SUPER_ADMIN_UID format.");
  }
  return { superAdminEmail: email, superAdminUid: uid };
}

/**
 * Full fail-closed pre-deployment environment validation for VYBES Cloud Functions.
 */
export function validateDeploymentEnv(env: Record<string, string | undefined>): {
  databaseId: string;
  storageBucket: string;
  functionsRegion: string;
  superAdminEmail: string;
  superAdminUid: string;
} {
  const databaseId = resolveVybesFirestoreDatabaseId(env);
  const storageBucket = resolveVybesStorageBucket(env);
  const functionsRegion = resolveVybesFunctionsRegion(env, { required: true })!;
  const { superAdminEmail, superAdminUid } = validateVybesSuperAdminEnv(env);
  return { databaseId, storageBucket, functionsRegion, superAdminEmail, superAdminUid };
}

const STRICT_MEDIA_PREFIX_REGEX = /^(avatars|posts|reels|stories)\/[a-zA-Z0-9_-]+(?:\/[a-zA-Z0-9._-]+)*\/$/;

/**
 * Validates and clamps `createTeamInvite` expiration hours.
 * Rejects NaN, Infinity, non-numeric strings, and out-of-range garbage instead of
 * computing `expiresAtMs = NaN`.
 */
export function normalizeInviteExpiresHours(
  raw: unknown
): { ok: true; hours: number } | { ok: false; reason: string } {
  if (raw === undefined || raw === null || raw === "") {
    return { ok: true, hours: 72 };
  }
  const num = typeof raw === "number" ? raw : Number(raw);
  if (!Number.isFinite(num)) {
    return { ok: false, reason: "expiresHours must be a finite number." };
  }
  const rounded = Math.round(num);
  return { ok: true, hours: Math.min(Math.max(rounded, 1), 336) };
}

/**
 * Strict allowlist validator for admin `deleteMediaPrefix`.
 * Requires trailing `/` so deleting `posts/u1/p1/` can never accidentally match `posts/u1/p10/`.
 */
export function validateMediaPrefix(
  raw: unknown
): { ok: true; prefix: string } | { ok: false; reason: string } {
  if (typeof raw !== "string") {
    return { ok: false, reason: "Media prefix must be a string." };
  }
  const prefix = raw.trim();
  if (
    !prefix ||
    prefix.length > 240 ||
    prefix.includes("..") ||
    prefix.includes("//") ||
    !STRICT_MEDIA_PREFIX_REGEX.test(prefix)
  ) {
    return { ok: false, reason: "Invalid media prefix." };
  }
  return { ok: true, prefix };
}

/**
 * Preserves `public_profiles/{uid}` if releasing the reserved username failed so a retry
 * of `deleteAccountCascade` can still locate and release the username reservation.
 */
export function shouldDeletePublicProfileAfterUsernameStep(partialFailures: string[]): boolean {
  return !partialFailures.includes("usernames");
}

/**
 * Returns a non-PII, bounded error tag suitable for logs/status summaries without
 * leaking tokens, emails, or internal stack traces.
 */
export function formatSafeStepErrorTag(err: unknown): string {
  if (!err || typeof err !== "object") return "unknown";
  const rec = err as { code?: unknown; name?: unknown };
  const raw =
    typeof rec.code === "string" && rec.code.trim()
      ? rec.code.trim()
      : typeof rec.name === "string" && rec.name.trim()
        ? rec.name.trim()
        : "error";
  return raw.replace(/[^a-zA-Z0-9._:/-]/g, "_").slice(0, 40) || "error";
}
