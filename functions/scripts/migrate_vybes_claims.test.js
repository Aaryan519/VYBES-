const test = require("node:test");
const assert = require("node:assert/strict");
const {
  planUserClaimMigration,
  runClaimsMigrationWithDeps,
  rollbackClaimsFromSnapshotWithDeps,
} = require("./migrate_vybes_claims.js");

function createFakeEnv(roleDocs, usersClaimsMap) {
  const setCalls = [];
  const store = new Map(Object.entries(usersClaimsMap).map(([uid, c]) => [uid, c ? { ...c } : null]));
  const db = {
    collection(name) {
      assert.equal(name, "admin_roles");
      return {
        async get() {
          return {
            docs: roleDocs.map((d) => ({ id: d.userId, data: () => ({ ...d }) })),
          };
        },
      };
    },
  };
  const auth = {
    async getUser(uid) {
      if (!store.has(uid)) throw new Error("user-not-found");
      return { uid, customClaims: store.get(uid) ? { ...store.get(uid) } : undefined };
    },
    async setCustomUserClaims(uid, claims) {
      setCalls.push({ uid, claims });
      store.set(uid, claims ? { ...claims } : null);
    },
  };
  return { db, auth, store, setCalls };
}

const silentLogger = { log() {} };

test("planUserClaimMigration preserves sibling claims and ignores generic role/superAdmin", () => {
  const res = planUserClaimMigration(
    { userId: "mod_1", role: "MODERATOR", status: "ACTIVE", permissions: ["moderate_content", "bad_perm"] },
    { betadropRole: "OWNER", studentHubTier: "pro", role: "EXTERNAL_ADMIN", superAdmin: true }
  );
  assert.equal(res.action, "MIGRATE_ACTIVE");
  assert.equal(res.nextClaims.betadropRole, "OWNER");
  assert.equal(res.nextClaims.studentHubTier, "pro");
  assert.equal(res.nextClaims.role, "EXTERNAL_ADMIN");
  assert.equal(res.nextClaims.superAdmin, true);
  assert.equal(res.nextClaims.vybesSuperAdmin, false);
  assert.equal(res.nextClaims.vybesRole, "MODERATOR");
  assert.deepEqual(res.nextClaims.vybesPermissions, ["moderate_content"]);
});

test("protectedOwner is never downgraded or stripped even if status is SUSPENDED", () => {
  const res = planUserClaimMigration(
    { userId: "owner_1", role: "MODERATOR", status: "SUSPENDED", protectedOwner: true },
    { studentHubTier: "gold" }
  );
  assert.equal(res.action, "PROTECTED_OWNER_MIGRATE");
  assert.equal(res.nextClaims.vybesSuperAdmin, true);
  assert.equal(res.nextClaims.vybesRole, "SUPER_ADMIN");
  assert.equal(res.nextClaims.studentHubTier, "gold");
});

test("suspended admin has ONLY VYBES claims stripped while preserving sibling claims", () => {
  const res = planUserClaimMigration(
    { userId: "sus_1", role: "MODERATOR", status: "SUSPENDED", protectedOwner: false },
    {
      vybesSuperAdmin: false,
      vybesRole: "MODERATOR",
      vybesPermissions: ["moderate_content"],
      betadropRole: "TESTER",
    }
  );
  assert.equal(res.action, "STRIP_SUSPENDED");
  assert.deepEqual(res.nextClaims, { betadropRole: "TESTER" });
});

test("dry-run produces plan and snapshot without modifying claims", async () => {
  const { db, auth, setCalls } = createFakeEnv(
    [
      { userId: "owner_1", role: "SUPER_ADMIN", status: "ACTIVE", protectedOwner: true },
      { userId: "mod_1", role: "MODERATOR", status: "ACTIVE", permissions: ["moderate_content"] },
      { userId: "sus_1", role: "ADMIN", status: "SUSPENDED", protectedOwner: false },
      { userId: "bad_1", role: "HACKER", status: "ACTIVE", protectedOwner: false },
    ],
    {
      owner_1: { role: "SUPER_ADMIN", superAdmin: true, betadropRole: "OWNER" },
      mod_1: { studentHubTier: "pro" },
      sus_1: { vybesRole: "ADMIN", vybesSuperAdmin: false, vybesPermissions: ["manage_users"], betadropRole: "MEMBER" },
      bad_1: {},
    }
  );

  const res = await runClaimsMigrationWithDeps({ db, auth, apply: false, logger: silentLogger });
  assert.equal(setCalls.length, 0);
  assert.equal(res.counts.PROTECTED_OWNER_MIGRATE, 1);
  assert.equal(res.counts.MIGRATE_ACTIVE, 1);
  assert.equal(res.counts.STRIP_SUSPENDED, 1);
  assert.equal(res.counts.SKIP_INVALID_ROLE, 1);
  assert.equal(res.snapshot.entries.length, 3);
});

test("apply mode migrates idempotently and rollback restores prior VYBES state without clobbering post-migration sibling claims", async () => {
  const { db, auth, store, setCalls } = createFakeEnv(
    [
      { userId: "owner_1", role: "SUPER_ADMIN", status: "ACTIVE", protectedOwner: true },
      { userId: "mod_1", role: "MUSIC_MANAGER", status: "ACTIVE", permissions: ["manage_music"] },
    ],
    {
      owner_1: { betadropRole: "OWNER", role: "SUPER_ADMIN" },
      mod_1: { studentHubTier: "pro" },
    }
  );

  const first = await runClaimsMigrationWithDeps({ db, auth, apply: true, logger: silentLogger });
  assert.equal(setCalls.length, 2);
  assert.equal(store.get("owner_1").vybesSuperAdmin, true);
  assert.equal(store.get("owner_1").betadropRole, "OWNER");
  assert.equal(store.get("mod_1").vybesRole, "MUSIC_MANAGER");
  assert.equal(store.get("mod_1").studentHubTier, "pro");

  // Second run must be a no-op (ALREADY_ALIGNED)
  const second = await runClaimsMigrationWithDeps({ db, auth, apply: true, logger: silentLogger });
  assert.equal(setCalls.length, 2);
  assert.equal(second.counts.ALREADY_ALIGNED, 2);

  // Simulate sibling app adding a new claim AFTER VYBES migration
  store.set("mod_1", { ...store.get("mod_1"), krmvpxFlag: true });

  // Rollback must restore VYBES claims to pre-migration state while KEEPING krmvpxFlag & studentHubTier
  const rb = await rollbackClaimsFromSnapshotWithDeps({
    auth,
    snapshot: first.snapshot,
    logger: silentLogger,
  });
  assert.equal(rb.restored, 2);
  assert.deepEqual(store.get("owner_1"), { betadropRole: "OWNER", role: "SUPER_ADMIN" });
  assert.deepEqual(store.get("mod_1"), { studentHubTier: "pro", krmvpxFlag: true });
});
