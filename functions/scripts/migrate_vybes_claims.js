/**
 * Safe, DRY-RUN-BY-DEFAULT custom claims migration & rollback utility for VYBES.
 *
 * Migrates active VYBES admin_roles/{uid} documents into strictly namespaced
 * Firebase Auth custom claims (`vybesSuperAdmin`, `vybesRole`, `vybesPermissions`)
 * while preserving EVERY unrelated sibling-app claim, stripping VYBES claims from
 * suspended admins, and preserving protected owner guarantees.
 *
 * USAGE (run locally ONLY after verifying live project & taking backup):
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/adc.json node functions/scripts/migrate_vybes_claims.js --dry-run
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/adc.json node functions/scripts/migrate_vybes_claims.js --apply --snapshot claims-backup.json
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/adc.json node functions/scripts/migrate_vybes_claims.js --rollback claims-backup.json
 */
const fs = require("fs");
const path = require("path");

const DEFAULT_DB_ID = "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";

const VYBES_CLAIM_KEYS = ["vybesSuperAdmin", "vybesRole", "vybesPermissions"];
const ALL_PERMISSIONS = [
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
];
const ALLOWED_PERMISSIONS = new Set(ALL_PERMISSIONS);
const ALL_VYBES_ROLES = new Set([
  "SUPER_ADMIN",
  "ADMIN",
  "MODERATOR",
  "MUSIC_MANAGER",
  "SUPPORT",
  "ANALYTICS",
  "CUSTOM",
]);

function filterPermissions(raw) {
  if (!Array.isArray(raw)) return [];
  return [...new Set(raw.filter((p) => typeof p === "string" && ALLOWED_PERMISSIONS.has(p)))];
}

function shallowCloneClaims(claims) {
  if (!claims || typeof claims !== "object" || Array.isArray(claims)) return {};
  return { ...claims };
}

function arraysEqual(a, b) {
  if (!Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false;
  const sa = [...a].sort();
  const sb = [...b].sort();
  return sa.every((v, i) => v === sb[i]);
}

function vybesClaimsMatch(currentClaims, targetVybes) {
  const c = shallowCloneClaims(currentClaims);
  return (
    c.vybesSuperAdmin === targetVybes.vybesSuperAdmin &&
    c.vybesRole === targetVybes.vybesRole &&
    arraysEqual(c.vybesPermissions, targetVybes.vybesPermissions)
  );
}

function stripOnlyVybesClaims(currentClaims) {
  const next = shallowCloneClaims(currentClaims);
  let removedAny = false;
  for (const key of VYBES_CLAIM_KEYS) {
    if (key in next) {
      delete next[key];
      removedAny = true;
    }
  }
  return {
    removedAny,
    nextClaims: Object.keys(next).length > 0 ? next : null,
  };
}

/**
 * Pure planner producing a dry-run migration action for one admin_roles/{uid} doc.
 * Preserves every unrelated sibling-app claim, including generic `role`/`superAdmin`
 * owned by other apps.
 */
function planUserClaimMigration(roleDoc, existingClaims) {
  const uid = String(roleDoc.userId || roleDoc.id || "").trim();
  const status = String(roleDoc.status || "").trim().toUpperCase();
  const rawRole = String(roleDoc.role || "").trim().toUpperCase();
  const isProtectedOwner = roleDoc.protectedOwner === true;
  const baseClaims = shallowCloneClaims(existingClaims);

  if (!uid) {
    return { uid: "", action: "SKIP_INVALID_UID", previousClaims: baseClaims, nextClaims: baseClaims };
  }

  // Protected owner must never be stripped or downgraded
  if (isProtectedOwner) {
    const targetVybes = {
      vybesSuperAdmin: true,
      vybesRole: "SUPER_ADMIN",
      vybesPermissions: [...ALL_PERMISSIONS],
    };
    if (vybesClaimsMatch(baseClaims, targetVybes)) {
      return {
        uid,
        action: "ALREADY_ALIGNED",
        protectedOwner: true,
        previousClaims: baseClaims,
        nextClaims: baseClaims,
      };
    }
    return {
      uid,
      action: "PROTECTED_OWNER_MIGRATE",
      protectedOwner: true,
      preservedSiblingKeys: Object.keys(baseClaims).filter((k) => !VYBES_CLAIM_KEYS.includes(k)),
      previousClaims: baseClaims,
      nextClaims: { ...baseClaims, ...targetVybes },
    };
  }

  // Non-ACTIVE (SUSPENDED / REVOKED) admins must not retain effective VYBES claims
  if (status !== "ACTIVE") {
    const { removedAny, nextClaims } = stripOnlyVybesClaims(baseClaims);
    return {
      uid,
      action: removedAny ? "STRIP_SUSPENDED" : "ALREADY_ALIGNED",
      protectedOwner: false,
      preservedSiblingKeys: nextClaims ? Object.keys(nextClaims) : [],
      previousClaims: baseClaims,
      nextClaims,
    };
  }

  if (!ALL_VYBES_ROLES.has(rawRole)) {
    return {
      uid,
      action: "SKIP_INVALID_ROLE",
      protectedOwner: false,
      previousClaims: baseClaims,
      nextClaims: baseClaims,
    };
  }

  const isSuper = rawRole === "SUPER_ADMIN";
  const targetVybes = {
    vybesSuperAdmin: isSuper,
    vybesRole: rawRole,
    vybesPermissions: isSuper ? [...ALL_PERMISSIONS] : filterPermissions(roleDoc.permissions),
  };

  if (vybesClaimsMatch(baseClaims, targetVybes)) {
    return {
      uid,
      action: "ALREADY_ALIGNED",
      protectedOwner: false,
      previousClaims: baseClaims,
      nextClaims: baseClaims,
    };
  }

  return {
    uid,
    action: "MIGRATE_ACTIVE",
    protectedOwner: false,
    preservedSiblingKeys: Object.keys(baseClaims).filter((k) => !VYBES_CLAIM_KEYS.includes(k)),
    previousClaims: baseClaims,
    nextClaims: { ...baseClaims, ...targetVybes },
  };
}

/**
 * Rehearses or applies custom claims migration using injected Firestore & Auth deps.
 * Always produces a reversible snapshot array containing previousClaims + nextClaims.
 */
async function runClaimsMigrationWithDeps({
  db,
  auth,
  apply = false,
  logger = console,
}) {
  const snap = await db.collection("admin_roles").get();
  const plan = [];
  const snapshotEntries = [];
  const counts = {
    MIGRATE_ACTIVE: 0,
    PROTECTED_OWNER_MIGRATE: 0,
    STRIP_SUSPENDED: 0,
    ALREADY_ALIGNED: 0,
    SKIP_INVALID_ROLE: 0,
    SKIP_INVALID_UID: 0,
    AUTH_USER_NOT_FOUND: 0,
  };

  for (const doc of snap.docs) {
    const roleDoc = { id: doc.id, ...doc.data() };
    const uid = String(roleDoc.userId || doc.id || "").trim();
    let userRecord;
    try {
      userRecord = await auth.getUser(uid);
    } catch {
      counts.AUTH_USER_NOT_FOUND++;
      plan.push({ uid, action: "AUTH_USER_NOT_FOUND" });
      continue;
    }

    const entry = planUserClaimMigration(roleDoc, userRecord.customClaims || {});
    counts[entry.action] = (counts[entry.action] || 0) + 1;
    plan.push(entry);

    if (
      entry.action === "MIGRATE_ACTIVE" ||
      entry.action === "PROTECTED_OWNER_MIGRATE" ||
      entry.action === "STRIP_SUSPENDED"
    ) {
      snapshotEntries.push({
        uid: entry.uid,
        action: entry.action,
        previousVybesClaims: Object.fromEntries(
          VYBES_CLAIM_KEYS.filter((k) => k in entry.previousClaims).map((k) => [k, entry.previousClaims[k]])
        ),
        previousHadVybesKeys: VYBES_CLAIM_KEYS.filter((k) => k in entry.previousClaims),
        appliedVybesKeys: VYBES_CLAIM_KEYS.filter((k) => entry.nextClaims && k in entry.nextClaims),
      });
      if (apply) {
        await auth.setCustomUserClaims(entry.uid, entry.nextClaims);
      }
    }
  }

  logger.log(
    `[${apply ? "APPLY" : "DRY-RUN"}] VYBES claims migration: ${JSON.stringify(counts)}`
  );
  return { apply, counts, plan, snapshot: { createdAt: new Date().toISOString(), entries: snapshotEntries } };
}

/**
 * Safely rolls back ONLY VYBES-owned claims from a migration snapshot while
 * preserving any unrelated sibling-app claims added before or after migration.
 */
async function rollbackClaimsFromSnapshotWithDeps({ auth, snapshot, logger = console }) {
  const entries = Array.isArray(snapshot?.entries) ? snapshot.entries : [];
  let restored = 0;

  for (const item of entries) {
    if (!item || typeof item.uid !== "string" || !item.uid.trim()) continue;
    const userRecord = await auth.getUser(item.uid);
    const current = shallowCloneClaims(userRecord.customClaims);
    for (const key of VYBES_CLAIM_KEYS) {
      delete current[key];
    }
    const prevVybes = shallowCloneClaims(item.previousVybesClaims);
    for (const key of VYBES_CLAIM_KEYS) {
      if (key in prevVybes) {
        current[key] = prevVybes[key];
      }
    }
    const finalClaims = Object.keys(current).length > 0 ? current : null;
    await auth.setCustomUserClaims(item.uid, finalClaims);
    restored++;
  }

  logger.log(`[ROLLBACK] Restored VYBES claims for ${restored} account(s) (sibling claims preserved).`);
  return { restored };
}

async function main() {
  const admin = require("firebase-admin");
  const { getFirestore } = require("firebase-admin/firestore");

  const args = process.argv.slice(2);
  const apply = args.includes("--apply");
  const rollbackIdx = args.indexOf("--rollback");
  const snapshotIdx = args.indexOf("--snapshot");
  const dbId = process.env.VYBES_FIRESTORE_DATABASE_ID || DEFAULT_DB_ID;

  if (!admin.apps.length) admin.initializeApp();

  if (rollbackIdx !== -1) {
    const filePath = args[rollbackIdx + 1];
    if (!filePath) throw new Error("--rollback requires a snapshot JSON file path.");
    const resolved = path.resolve(filePath);
    const snapshot = JSON.parse(fs.readFileSync(resolved, "utf8"));
    await rollbackClaimsFromSnapshotWithDeps({ auth: admin.auth(), snapshot });
    return;
  }

  const db = getFirestore(admin.app(), dbId);
  const res = await runClaimsMigrationWithDeps({
    db,
    auth: admin.auth(),
    apply,
  });

  if (snapshotIdx !== -1 && args[snapshotIdx + 1]) {
    const outPath = path.resolve(args[snapshotIdx + 1]);
    fs.writeFileSync(outPath, JSON.stringify(res.snapshot, null, 2), "utf8");
    console.log(`Snapshot written to ${outPath}`);
  }
}

if (require.main === module) {
  main().catch((err) => {
    console.error("Claims migration failed:", err.message);
    process.exit(1);
  });
}

module.exports = {
  DEFAULT_DB_ID,
  VYBES_CLAIM_KEYS,
  planUserClaimMigration,
  runClaimsMigrationWithDeps,
  rollbackClaimsFromSnapshotWithDeps,
};
