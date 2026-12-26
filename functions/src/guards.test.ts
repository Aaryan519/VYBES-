import test from "node:test";
import assert from "node:assert/strict";
import {
  ALL_PERMISSIONS,
  SHARED_DEFAULT_STORAGE_BUCKET,
  SHARED_AUTH_DELETE_CONFIRM_PHRASE,
  filterAllowedPermissions,
  extractVybesAuthClaims,
  mergeVybesClaims,
  stripVybesClaims,
  NAMED_VYBES_FIRESTORE_DATABASE_ID,
  resolveVybesStorageBucket,
  resolveVybesFunctionsRegion,
  resolveVybesFirestoreDatabaseId,
  validateVybesSuperAdminEnv,
  validateDeploymentEnv,
  shouldDeleteSharedAuthIdentity,
  isValidInviteAcceptance,
  shouldDeliverNotification,
  buildAccountDeletionAuditEntry,
  chunkArray,
  normalizeInviteExpiresHours,
  validateMediaPrefix,
  shouldDeletePublicProfileAfterUsernameStep,
  formatSafeStepErrorTag,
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

test("extractVybesAuthClaims ignores generic claims and fails closed on malformed values", () => {
  // Generic sibling-app claims must NEVER grant VYBES access
  const generic = extractVybesAuthClaims({
    superAdmin: true,
    role: "SUPER_ADMIN",
    permissions: ["manage_team", "manage_users"],
    betadropRole: "ADMIN",
  });
  assert.equal(generic.vybesSuperAdmin, false);
  assert.equal(generic.vybesRole, "");
  assert.deepEqual(generic.vybesPermissions, []);
  assert.equal(generic.isModeratorOrAbove, false);

  // Malformed claim types fail closed
  const malformed = extractVybesAuthClaims({
    vybesSuperAdmin: "true",
    vybesRole: 1234,
    vybesPermissions: "manage_team",
  });
  assert.equal(malformed.vybesSuperAdmin, false);
  assert.equal(malformed.vybesRole, "");
  assert.deepEqual(malformed.vybesPermissions, []);
  assert.equal(malformed.isModeratorOrAbove, false);

  // Valid VYBES Super Admin gets full permissions
  const superClaims = extractVybesAuthClaims({
    vybesSuperAdmin: true,
    vybesRole: "SUPER_ADMIN",
  });
  assert.equal(superClaims.vybesSuperAdmin, true);
  assert.equal(superClaims.vybesRole, "SUPER_ADMIN");
  assert.equal(superClaims.isModeratorOrAbove, true);
  assert.ok(superClaims.vybesPermissions.includes("manage_team"));

  // Valid MUSIC_MANAGER is not moderator-or-above and filters permissions
  const musicMgr = extractVybesAuthClaims({
    vybesRole: "MUSIC_MANAGER",
    vybesPermissions: ["manage_music", "fake_perm"],
  });
  assert.equal(musicMgr.vybesRole, "MUSIC_MANAGER");
  assert.equal(musicMgr.vybesSuperAdmin, false);
  assert.equal(musicMgr.isModeratorOrAbove, false);
  assert.deepEqual(musicMgr.vybesPermissions, ["manage_music"]);
});

test("mergeVybesClaims preserves unrelated sibling-app claims without overwriting", () => {
  const existing = {
    betadropRole: "OWNER",
    studentHubTier: "pro",
    role: "EXTERNAL_APP_ADMIN",
  };
  const merged = mergeVybesClaims(existing, {
    vybesSuperAdmin: false,
    vybesRole: "MODERATOR",
    vybesPermissions: ["moderate_content", "invalid_perm"],
  });
  assert.equal(merged.betadropRole, "OWNER");
  assert.equal(merged.studentHubTier, "pro");
  assert.equal(merged.role, "EXTERNAL_APP_ADMIN");
  assert.equal(merged.vybesSuperAdmin, false);
  assert.equal(merged.vybesRole, "MODERATOR");
  assert.deepEqual(merged.vybesPermissions, ["moderate_content"]);
  assert.throws(() =>
    mergeVybesClaims(existing, { vybesSuperAdmin: false, vybesRole: "ROOT_GOD", vybesPermissions: [] })
  );
});

test("stripVybesClaims removes ONLY VYBES claims and preserves unrelated claims", () => {
  const withSiblings = stripVybesClaims({
    vybesSuperAdmin: true,
    vybesRole: "SUPER_ADMIN",
    vybesPermissions: ["manage_team"],
    betadropRole: "BETA_TESTER",
    studentHubTier: "gold",
  });
  assert.deepEqual(withSiblings, {
    betadropRole: "BETA_TESTER",
    studentHubTier: "gold",
  });

  const onlyVybes = stripVybesClaims({
    vybesSuperAdmin: false,
    vybesRole: "MODERATOR",
    vybesPermissions: ["moderate_content"],
  });
  assert.equal(onlyVybes, null);
});

test("resolveVybesStorageBucket enforces dedicated bucket and rejects default/missing/invalid", () => {
  assert.throws(() => resolveVybesStorageBucket({}));
  assert.throws(() => resolveVybesStorageBucket({ VYBES_STORAGE_BUCKET: "   " }));
  assert.throws(() => resolveVybesStorageBucket({ VYBES_STORAGE_BUCKET: "../bad" }));
  assert.throws(() => resolveVybesStorageBucket({ VYBES_STORAGE_BUCKET: SHARED_DEFAULT_STORAGE_BUCKET }));
  assert.equal(
    resolveVybesStorageBucket({ VYBES_STORAGE_BUCKET: "vybes-kxzpmr-media" }),
    "vybes-kxzpmr-media"
  );
});

test("shouldDeleteSharedAuthIdentity defaults false and requires exact confirmation phrase", () => {
  assert.equal(shouldDeleteSharedAuthIdentity(undefined), false);
  assert.equal(shouldDeleteSharedAuthIdentity({}), false);
  assert.equal(shouldDeleteSharedAuthIdentity({ deleteSharedAuthIdentity: true }), false);
  assert.equal(
    shouldDeleteSharedAuthIdentity({ deleteSharedAuthIdentity: true, confirmDeleteSharedIdentity: "DELETE" }),
    false
  );
  assert.equal(
    shouldDeleteSharedAuthIdentity({
      deleteSharedAuthIdentity: true,
      confirmDeleteSharedIdentity: SHARED_AUTH_DELETE_CONFIRM_PHRASE,
    }),
    true
  );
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

test("buildAccountDeletionAuditEntry produces non-PII completed and partial entries", () => {
  const okEntry = buildAccountDeletionAuditEntry({
    uid: "uid_user_123",
    storageCleanup: "deleted:4",
    authIdentityDeleted: false,
    partialFailures: [],
  });
  assert.equal(okEntry.action, "ACCOUNT_DELETION_COMPLETED");
  assert.equal(okEntry.actorUid, "uid_user_123");
  assert.equal(okEntry.actorName, "VYBES User");
  assert.equal(okEntry.actorRole, "USER");
  assert.equal(okEntry.targetType, "account");
  assert.equal(okEntry.targetId, "uid_user_123");
  assert.ok(!okEntry.summary.includes("@"));
  assert.ok(okEntry.summary.includes("authIdentityDeleted=false"));
  assert.ok(okEntry.summary.includes("failures=[]"));

  const manyFailures = Array.from({ length: 60 }, (_, i) => `step_${i}_failed_cleanup`);
  const partialEntry = buildAccountDeletionAuditEntry({
    uid: "u".repeat(200),
    storageCleanup: "failed",
    authIdentityDeleted: false,
    partialFailures: manyFailures,
  });
  assert.equal(partialEntry.action, "ACCOUNT_DELETION_PARTIAL");
  assert.equal(partialEntry.targetId.length, 160);
  assert.ok(partialEntry.summary.length <= 500);
  assert.ok(partialEntry.summary.includes("storageCleanup=failed"));
});

test("resolveVybesFunctionsRegion never guesses a region and fails closed when required", () => {
  assert.equal(resolveVybesFunctionsRegion({}), null);
  assert.equal(resolveVybesFunctionsRegion({ VYBES_FUNCTIONS_REGION: "   " }), null);
  assert.throws(() => resolveVybesFunctionsRegion({}, { required: true }));
  assert.throws(() => resolveVybesFunctionsRegion({ VYBES_FUNCTIONS_REGION: "bad_region!" }));
  assert.equal(resolveVybesFunctionsRegion({ VYBES_FUNCTIONS_REGION: "us-central1" }, { required: true }), "us-central1");
  assert.equal(resolveVybesFunctionsRegion({ VYBES_FUNCTIONS_REGION: "asia-northeast1" }), "asia-northeast1");
});

test("resolveVybesFirestoreDatabaseId rejects default and mismatched database IDs", () => {
  assert.equal(resolveVybesFirestoreDatabaseId({}), NAMED_VYBES_FIRESTORE_DATABASE_ID);
  assert.throws(() => resolveVybesFirestoreDatabaseId({ VYBES_FIRESTORE_DATABASE_ID: "(default)" }));
  assert.throws(() => resolveVybesFirestoreDatabaseId({ VYBES_FIRESTORE_DATABASE_ID: "default" }));
  assert.throws(() => resolveVybesFirestoreDatabaseId({ VYBES_FIRESTORE_DATABASE_ID: "other-db" }));
  assert.equal(
    resolveVybesFirestoreDatabaseId({ VYBES_FIRESTORE_DATABASE_ID: NAMED_VYBES_FIRESTORE_DATABASE_ID }),
    NAMED_VYBES_FIRESTORE_DATABASE_ID
  );
});

test("validateVybesSuperAdminEnv and validateDeploymentEnv enforce strict pre-deploy checks", () => {
  assert.throws(() => validateVybesSuperAdminEnv({ VYBES_SUPER_ADMIN_EMAIL: "not-an-email" }));
  assert.throws(() => validateVybesSuperAdminEnv({ VYBES_SUPER_ADMIN_UID: "a b" }));
  assert.deepEqual(
    validateVybesSuperAdminEnv({
      VYBES_SUPER_ADMIN_EMAIL: "Owner@VYBES.app",
      VYBES_SUPER_ADMIN_UID: "uid_owner_123456",
    }),
    { superAdminEmail: "owner@vybes.app", superAdminUid: "uid_owner_123456" }
  );

  // Missing region or shared default bucket must fail deployment validation
  assert.throws(() =>
    validateDeploymentEnv({
      VYBES_FIRESTORE_DATABASE_ID: NAMED_VYBES_FIRESTORE_DATABASE_ID,
      VYBES_STORAGE_BUCKET: "vybes-kxzpmr-media",
    })
  );
  assert.throws(() =>
    validateDeploymentEnv({
      VYBES_FIRESTORE_DATABASE_ID: NAMED_VYBES_FIRESTORE_DATABASE_ID,
      VYBES_STORAGE_BUCKET: SHARED_DEFAULT_STORAGE_BUCKET,
      VYBES_FUNCTIONS_REGION: "us-central1",
    })
  );

  const ok = validateDeploymentEnv({
    VYBES_FIRESTORE_DATABASE_ID: NAMED_VYBES_FIRESTORE_DATABASE_ID,
    VYBES_STORAGE_BUCKET: "vybes-kxzpmr-media",
    VYBES_FUNCTIONS_REGION: "us-central1",
    VYBES_SUPER_ADMIN_EMAIL: "imaryan315@gmail.com",
    VYBES_SUPER_ADMIN_UID: "uid_owner_123456",
  });
  assert.equal(ok.databaseId, NAMED_VYBES_FIRESTORE_DATABASE_ID);
  assert.equal(ok.storageBucket, "vybes-kxzpmr-media");
  assert.equal(ok.functionsRegion, "us-central1");
  assert.equal(ok.superAdminEmail, "imaryan315@gmail.com");
});

test("normalizeInviteExpiresHours rejects non-finite values and clamps valid bounds", () => {
  assert.deepEqual(normalizeInviteExpiresHours(undefined), { ok: true, hours: 72 });
  assert.deepEqual(normalizeInviteExpiresHours(null), { ok: true, hours: 72 });
  assert.deepEqual(normalizeInviteExpiresHours(""), { ok: true, hours: 72 });
  assert.deepEqual(normalizeInviteExpiresHours(48), { ok: true, hours: 48 });
  assert.deepEqual(normalizeInviteExpiresHours("24"), { ok: true, hours: 24 });
  assert.deepEqual(normalizeInviteExpiresHours(0), { ok: true, hours: 1 });
  assert.deepEqual(normalizeInviteExpiresHours(-10), { ok: true, hours: 1 });
  assert.deepEqual(normalizeInviteExpiresHours(9999), { ok: true, hours: 336 });
  assert.equal(normalizeInviteExpiresHours("abc").ok, false);
  assert.equal(normalizeInviteExpiresHours(NaN).ok, false);
  assert.equal(normalizeInviteExpiresHours(Infinity).ok, false);
  assert.equal(normalizeInviteExpiresHours(-Infinity).ok, false);
});

test("validateMediaPrefix enforces trailing slash, safe chars, and allowlisted roots", () => {
  assert.deepEqual(validateMediaPrefix("posts/u1/p1/"), { ok: true, prefix: "posts/u1/p1/" });
  assert.deepEqual(validateMediaPrefix("avatars/user_1/"), { ok: true, prefix: "avatars/user_1/" });
  assert.deepEqual(validateMediaPrefix("reels/u1/r-2/"), { ok: true, prefix: "reels/u1/r-2/" });
  assert.deepEqual(validateMediaPrefix("stories/u1/s.3/"), { ok: true, prefix: "stories/u1/s.3/" });

  // Missing trailing slash could delete sibling prefix `posts/u1/p10/`
  assert.equal(validateMediaPrefix("posts/u1/p1").ok, false);
  assert.equal(validateMediaPrefix("posts/u1/p1/../other/").ok, false);
  assert.equal(validateMediaPrefix("posts/u1//p1/").ok, false);
  assert.equal(validateMediaPrefix("messages/c1/u1/").ok, false);
  assert.equal(validateMediaPrefix("music_curation/cover/").ok, false);
  assert.equal(validateMediaPrefix("posts/u1/bad space/").ok, false);
  assert.equal(validateMediaPrefix(`posts/u1/${"a".repeat(240)}/`).ok, false);
  assert.equal(validateMediaPrefix(123).ok, false);
});

test("shouldDeletePublicProfileAfterUsernameStep preserves recovery link on username failure", () => {
  assert.equal(shouldDeletePublicProfileAfterUsernameStep([]), true);
  assert.equal(shouldDeletePublicProfileAfterUsernameStep(["posts", "storage_prefix_cleanup"]), true);
  assert.equal(shouldDeletePublicProfileAfterUsernameStep(["usernames"]), false);
  assert.equal(shouldDeletePublicProfileAfterUsernameStep(["posts", "usernames"]), false);
});

test("formatSafeStepErrorTag emits non-PII bounded error tags", () => {
  assert.equal(formatSafeStepErrorTag({ code: "permission-denied", message: "secret@mail.com" }), "permission-denied");
  assert.equal(formatSafeStepErrorTag(new TypeError("boom")), "TypeError");
  assert.equal(formatSafeStepErrorTag("plain string"), "unknown");
  assert.equal(formatSafeStepErrorTag({ code: "x".repeat(80) }).length, 40);
  assert.equal(formatSafeStepErrorTag({ code: "bad code@email" }), "bad_code_email");
});
