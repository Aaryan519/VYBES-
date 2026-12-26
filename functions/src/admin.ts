import { onCall, HttpsError } from "firebase-functions/v2/https";
import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import * as crypto from "crypto";
import {
  ALL_PERMISSIONS,
  ASSIGNABLE_ROLES,
  DEFAULT_SUPER_ADMIN_EMAIL,
  extractVybesAuthClaims,
  filterAllowedPermissions,
  isValidInviteAcceptance,
  mergeVybesClaims,
  normalizeInviteExpiresHours,
  resolveVybesFirestoreDatabaseId,
  stripVybesClaims,
  VybesClaimsPatch,
} from "./guards";

const dbId = resolveVybesFirestoreDatabaseId(process.env);

function getDb(): admin.firestore.Firestore {
  return getFirestore(admin.app(), dbId);
}

const SUPER_ADMIN_EMAIL = (process.env.VYBES_SUPER_ADMIN_EMAIL || DEFAULT_SUPER_ADMIN_EMAIL).trim().toLowerCase();

function sha256(val: string): string {
  return crypto.createHash("sha256").update(val).digest("hex");
}

async function writeAuditLog(
  db: admin.firestore.Firestore,
  actorUid: string,
  actorName: string,
  actorRole: string,
  action: string,
  targetType: string,
  targetId: string,
  summary: string
): Promise<void> {
  await db.collection("audit_logs").add({
    actorUid,
    actorName: actorName.slice(0, 80),
    actorRole: actorRole.slice(0, 40),
    action: action.slice(0, 80),
    targetType: targetType.slice(0, 40),
    targetId: targetId.slice(0, 160),
    summary: summary.slice(0, 500),
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
  });
}

/**
 * Merges or strips ONLY VYBES-owned custom claims (`vybesSuperAdmin`, `vybesRole`,
 * `vybesPermissions`) after reading existing claims from Firebase Auth so sibling
 * apps' claims are never overwritten or erased.
 */
async function applyVybesClaims(uid: string, patch: VybesClaimsPatch | null): Promise<void> {
  const userRecord = await admin.auth().getUser(uid);
  const existing = (userRecord.customClaims || {}) as Record<string, unknown>;
  const next = patch === null ? stripVybesClaims(existing) : mergeVybesClaims(existing, patch);
  await admin.auth().setCustomUserClaims(uid, next);
}

function assertAuthorized(request: { auth?: { uid: string; token: Record<string, unknown> } }): {
  uid: string;
  email: string;
  emailVerified: boolean;
  role: string;
  isSuperAdmin: boolean;
} {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const token = request.auth.token || {};
  const claims = extractVybesAuthClaims(token);
  const email = typeof token.email === "string" ? token.email.toLowerCase() : "";
  const emailVerified = token.email_verified === true;
  return {
    uid: request.auth.uid,
    email,
    emailVerified,
    role: claims.vybesRole,
    isSuperAdmin: claims.vybesSuperAdmin,
  };
}

/**
 * Verifies the caller has an active Super Admin status backed by both namespaced
 * VYBES claims and non-suspended admin_roles/{uid} state (if the role doc exists).
 */
async function assertActiveSuperAdmin(
  db: admin.firestore.Firestore,
  request: { auth?: { uid: string; token: Record<string, unknown> } }
) {
  const actor = assertAuthorized(request);
  if (!actor.isSuperAdmin) {
    throw new HttpsError("permission-denied", "Only the VYBES Super Admin can perform this action.");
  }
  const roleSnap = await db.collection("admin_roles").doc(actor.uid).get();
  if (roleSnap.exists && roleSnap.data()?.status !== "ACTIVE") {
    throw new HttpsError("permission-denied", "VYBES Super Admin role document is not active.");
  }
  return actor;
}

/**
 * One-time trusted server provisioning for the primary Super Admin account.
 * Verifies verified Firebase Auth email + optional pinned UID env var, inside a
 * Firestore transaction to prevent TOCTOU race conditions, and merges strictly
 * VYBES-namespaced custom claims without touching sibling app claims.
 */
export const provisionSuperAdmin = onCall(async (request) => {
  const { uid, email, emailVerified } = assertAuthorized(request);
  const pinnedUid = process.env.VYBES_SUPER_ADMIN_UID || "";

  if (!emailVerified || email !== SUPER_ADMIN_EMAIL) {
    throw new HttpsError("permission-denied", "Only the verified primary owner account can be provisioned.");
  }
  if (pinnedUid && uid !== pinnedUid) {
    throw new HttpsError("permission-denied", "Caller UID does not match configured Super Admin UID.");
  }

  const db = getDb();
  const lockRef = db.collection("platform_locks").doc("super_admin_owner");

  await db.runTransaction(async (tx) => {
    const lockSnap = await tx.get(lockRef);
    if (lockSnap.exists && lockSnap.data()?.ownerUid && lockSnap.data()?.ownerUid !== uid) {
      throw new HttpsError("already-exists", "Super Admin has already been provisioned.");
    }

    const now = admin.firestore.FieldValue.serverTimestamp();
    tx.set(lockRef, { ownerUid: uid, email, lockedAt: now }, { merge: true });
    tx.set(
      db.collection("admin_roles").doc(uid),
      {
        userId: uid,
        email,
        displayName: (request.auth?.token?.name as string) || "VYBES Owner",
        role: "SUPER_ADMIN",
        customRoleId: "",
        permissions: [...ALL_PERMISSIONS],
        status: "ACTIVE",
        protectedOwner: true,
        mfaRequired: false,
        assignedBy: "SERVER_BOOTSTRAP",
        assignedAt: now,
        updatedAt: now,
      },
      { merge: true }
    );
  });

  await applyVybesClaims(uid, {
    vybesSuperAdmin: true,
    vybesRole: "SUPER_ADMIN",
    vybesPermissions: [...ALL_PERMISSIONS],
  });

  await writeAuditLog(
    db,
    uid,
    email,
    "SUPER_ADMIN",
    "SUPER_ADMIN_PROVISIONED",
    "admin_roles",
    uid,
    `Provisioned primary VYBES Super Admin for ${email} (namespaced claims merged)`
  );

  return { ok: true, uid, vybesRole: "SUPER_ADMIN", database: dbId };
});

/**
 * Super Admin creates a one-time expiring team invitation.
 * Plaintext token is returned ONLY once in this response; only SHA-256 hash is stored.
 */
export const createTeamInvite = onCall(async (request) => {
  const db = getDb();
  const actor = await assertActiveSuperAdmin(db, request);

  const email = String(request.data?.email || "").trim().toLowerCase();
  const role = String(request.data?.role || "MODERATOR").trim().toUpperCase();
  const customRoleId = String(request.data?.customRoleId || "").trim().slice(0, 80);
  const permissions = filterAllowedPermissions(request.data?.permissions);
  const expiresCheck = normalizeInviteExpiresHours(request.data?.expiresHours);

  if (!expiresCheck.ok) {
    throw new HttpsError("invalid-argument", expiresCheck.reason);
  }
  const expiresHours = expiresCheck.hours;

  if (!email || !email.includes("@") || !email.includes(".")) {
    throw new HttpsError("invalid-argument", "A valid email address is required.");
  }
  if (!ASSIGNABLE_ROLES.has(role)) {
    throw new HttpsError("invalid-argument", `Unsupported or disallowed role: ${role}`);
  }

  const rawToken = crypto.randomBytes(24).toString("base64url");
  const tokenHash = sha256(rawToken);
  const expiresAtMs = Date.now() + expiresHours * 3600 * 1000;

  const ref = await db.collection("admin_invites").add({
    email,
    role,
    customRoleId,
    permissions,
    tokenHash,
    tokenPreview: `${rawToken.slice(0, 6)}…`,
    status: "PENDING",
    invitedByUid: actor.uid,
    invitedByEmail: actor.email,
    expiresAtMs,
    acceptedByUid: "",
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
  });

  await writeAuditLog(
    db,
    actor.uid,
    actor.email,
    "SUPER_ADMIN",
    "TEAM_INVITE_CREATED",
    "admin_invites",
    ref.id,
    `Invited ${email} as ${role} (expires in ${expiresHours}h)`
  );

  // Queue in-app + FCM notification if invited user already exists in VYBES
  const usersSnap = await db.collection("users").where("email", "==", email).limit(1).get();
  if (!usersSnap.empty) {
    const invitedUid = usersSnap.docs[0].id;
    await db.collection("users").doc(invitedUid).collection("notifications").add({
      targetUserId: invitedUid,
      senderId: actor.uid,
      senderName: "VYBES Admin",
      type: "TEAM_INVITE",
      message: `You were invited to join the VYBES team as ${role}. Use your one-time invite code to accept.`,
      refId: ref.id,
      readFlag: false,
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
    });
  }

  return { ok: true, inviteId: ref.id, token: rawToken, expiresAtMs };
});

/**
 * Accepts a one-time invitation inside a Firestore transaction and merges strictly
 * VYBES-namespaced custom claims. Requires email_verified === true.
 */
export const acceptTeamInvite = onCall(async (request) => {
  const caller = assertAuthorized(request);
  if (!caller.emailVerified) {
    throw new HttpsError("permission-denied", "Verified email address is required to accept a team invitation.");
  }
  const rawToken = String(request.data?.token || "").trim();
  if (!rawToken || rawToken.length < 16 || rawToken.length > 128) {
    throw new HttpsError("invalid-argument", "Invalid invitation token.");
  }
  const tokenHash = sha256(rawToken);
  const db = getDb();

  const matches = await db.collection("admin_invites").where("tokenHash", "==", tokenHash).limit(1).get();
  if (matches.empty) {
    throw new HttpsError("not-found", "Invitation not found.");
  }
  const inviteRef = matches.docs[0].ref;

  const granted = await db.runTransaction(async (tx) => {
    const snap = await tx.get(inviteRef);
    const data = snap.data();
    if (!data) throw new HttpsError("not-found", "Invitation no longer exists.");

    const check = isValidInviteAcceptance(
      {
        status: String(data.status || ""),
        email: String(data.email || ""),
        expiresAtMs: Number(data.expiresAtMs || 0),
        role: String(data.role || ""),
      },
      caller.email,
      caller.emailVerified,
      Date.now()
    );
    if (!check.ok) {
      if (check.reason === "EXPIRED") {
        tx.update(inviteRef, { status: "EXPIRED" });
        throw new HttpsError("deadline-exceeded", "Invitation has expired.");
      }
      throw new HttpsError("permission-denied", `Invitation rejected: ${check.reason}`);
    }

    const safePermissions = filterAllowedPermissions(data.permissions);
    tx.update(inviteRef, {
      status: "ACCEPTED",
      acceptedByUid: caller.uid,
      acceptedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    const now = admin.firestore.FieldValue.serverTimestamp();
    tx.set(db.collection("admin_roles").doc(caller.uid), {
      userId: caller.uid,
      email: caller.email,
      displayName: (request.auth?.token?.name as string) || caller.email.split("@")[0],
      role: String(data.role),
      customRoleId: String(data.customRoleId || ""),
      permissions: safePermissions,
      status: "ACTIVE",
      protectedOwner: false,
      mfaRequired: false,
      assignedBy: String(data.invitedByUid || ""),
      assignedAt: now,
      updatedAt: now,
    });

    return { role: String(data.role), permissions: safePermissions };
  });

  await applyVybesClaims(caller.uid, {
    vybesSuperAdmin: false,
    vybesRole: granted.role,
    vybesPermissions: granted.permissions,
  });

  await writeAuditLog(
    db,
    caller.uid,
    caller.email,
    granted.role,
    "TEAM_INVITE_ACCEPTED",
    "admin_roles",
    caller.uid,
    `${caller.email} accepted invitation and received VYBES role ${granted.role}`
  );

  return { ok: true, vybesRole: granted.role, vybesPermissions: granted.permissions };
});

/**
 * Super Admin revokes a pending invitation.
 */
export const revokeTeamInvite = onCall(async (request) => {
  const db = getDb();
  const actor = await assertActiveSuperAdmin(db, request);

  const inviteId = String(request.data?.inviteId || "").trim();
  if (!inviteId) throw new HttpsError("invalid-argument", "inviteId is required.");

  const ref = db.collection("admin_invites").doc(inviteId);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError("not-found", "Invitation not found.");
  if (snap.data()?.status !== "PENDING") {
    throw new HttpsError("failed-precondition", "Only pending invitations can be revoked.");
  }

  await ref.update({
    status: "REVOKED",
    revokedAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  await writeAuditLog(
    db,
    actor.uid,
    actor.email,
    "SUPER_ADMIN",
    "TEAM_INVITE_REVOKED",
    "admin_invites",
    inviteId,
    `Revoked invitation ${inviteId}`
  );
  return { ok: true };
});

/**
 * Super Admin updates, suspends, restores, or removes a team member.
 * Strictly forbids removing/demoting protectedOwner / SUPER_ADMIN.
 * Strips ONLY VYBES-owned claims on SUSPEND/REMOVE so sibling apps' claims are preserved.
 * Does NOT silently revoke shared Firebase Auth refresh tokens (which would log the
 * user out of sibling apps); callers must pass `revokeSharedAuthSessions: true` explicitly.
 */
export const manageTeamMember = onCall(async (request) => {
  const db = getDb();
  const actor = await assertActiveSuperAdmin(db, request);

  const targetUid = String(request.data?.targetUid || "").trim();
  const action = String(request.data?.action || "").trim().toUpperCase(); // UPDATE | SUSPEND | RESTORE | REMOVE
  const revokeSharedAuthSessions = request.data?.revokeSharedAuthSessions === true;
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");

  const ref = db.collection("admin_roles").doc(targetUid);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError("not-found", "Team member not found.");
  const target = snap.data()!;

  if (target.protectedOwner === true || target.role === "SUPER_ADMIN") {
    throw new HttpsError("permission-denied", "The primary Super Admin cannot be removed, suspended, or demoted.");
  }

  let sharedAuthSessionsRevoked = false;

  if (action === "REMOVE") {
    await ref.delete();
    await applyVybesClaims(targetUid, null);
    if (revokeSharedAuthSessions) {
      await admin.auth().revokeRefreshTokens(targetUid);
      sharedAuthSessionsRevoked = true;
    }
  } else if (action === "SUSPEND") {
    await ref.update({ status: "SUSPENDED", updatedAt: admin.firestore.FieldValue.serverTimestamp() });
    await applyVybesClaims(targetUid, null);
    if (revokeSharedAuthSessions) {
      await admin.auth().revokeRefreshTokens(targetUid);
      sharedAuthSessionsRevoked = true;
    }
  } else if (action === "RESTORE") {
    const safePerms = filterAllowedPermissions(target.permissions);
    await ref.update({ status: "ACTIVE", updatedAt: admin.firestore.FieldValue.serverTimestamp() });
    await applyVybesClaims(targetUid, {
      vybesSuperAdmin: false,
      vybesRole: String(target.role),
      vybesPermissions: safePerms,
    });
  } else if (action === "UPDATE") {
    const newRole = String(request.data?.role || target.role).toUpperCase();
    if (!ASSIGNABLE_ROLES.has(newRole)) {
      throw new HttpsError("permission-denied", "Cannot assign Super Admin or unknown role.");
    }
    const newPermissions = filterAllowedPermissions(
      Array.isArray(request.data?.permissions) ? request.data.permissions : target.permissions
    );
    await ref.update({
      role: newRole,
      permissions: newPermissions,
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    if (target.status === "ACTIVE") {
      await applyVybesClaims(targetUid, {
        vybesSuperAdmin: false,
        vybesRole: newRole,
        vybesPermissions: newPermissions,
      });
    }
  } else {
    throw new HttpsError("invalid-argument", "Unsupported action.");
  }

  await writeAuditLog(
    db,
    actor.uid,
    actor.email,
    "SUPER_ADMIN",
    `TEAM_MEMBER_${action}`,
    "admin_roles",
    targetUid,
    `${action} applied to ${target.email || targetUid} (vybesClaimsOnly=true, sharedAuthSessionsRevoked=${sharedAuthSessionsRevoked})`
  );
  return { ok: true, sharedAuthSessionsRevoked };
});
