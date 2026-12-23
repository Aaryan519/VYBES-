import { onCall, HttpsError } from "firebase-functions/v2/https";
import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import * as crypto from "crypto";
import {
  ALL_PERMISSIONS,
  ASSIGNABLE_ROLES,
  filterAllowedPermissions,
  isValidInviteAcceptance,
} from "./guards";

const dbId = process.env.VYBES_FIRESTORE_DATABASE_ID || "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";

function getDb(): admin.firestore.Firestore {
  return getFirestore(admin.app(), dbId);
}

const SUPER_ADMIN_EMAIL = (process.env.VYBES_SUPER_ADMIN_EMAIL || "imaryan315@gmail.com").toLowerCase();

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
  const role = typeof token.role === "string" ? token.role : "";
  const isSuperAdmin = token.superAdmin === true || role === "SUPER_ADMIN";
  const email = typeof token.email === "string" ? token.email.toLowerCase() : "";
  const emailVerified = token.email_verified === true;
  return { uid: request.auth.uid, email, emailVerified, role, isSuperAdmin };
}

/**
 * One-time trusted server provisioning for the primary Super Admin account.
 * Verifies verified Firebase Auth email + optional pinned UID env var, inside a
 * Firestore transaction to prevent TOCTOU race conditions.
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

  await admin.auth().setCustomUserClaims(uid, {
    superAdmin: true,
    role: "SUPER_ADMIN",
    permissions: [...ALL_PERMISSIONS],
  });

  await writeAuditLog(
    db,
    uid,
    email,
    "SUPER_ADMIN",
    "SUPER_ADMIN_PROVISIONED",
    "admin_roles",
    uid,
    `Provisioned primary Super Admin for ${email}`
  );

  return { ok: true, uid, role: "SUPER_ADMIN", database: dbId };
});

/**
 * Super Admin creates a one-time expiring team invitation.
 * Plaintext token is returned ONLY once in this response; only SHA-256 hash is stored.
 */
export const createTeamInvite = onCall(async (request) => {
  const actor = assertAuthorized(request);
  if (!actor.isSuperAdmin) {
    throw new HttpsError("permission-denied", "Only the Super Admin can invite team members.");
  }
  const email = String(request.data?.email || "").trim().toLowerCase();
  const role = String(request.data?.role || "MODERATOR").trim().toUpperCase();
  const customRoleId = String(request.data?.customRoleId || "").trim().slice(0, 80);
  const permissions = filterAllowedPermissions(request.data?.permissions);
  const expiresHours = Math.min(Math.max(Number(request.data?.expiresHours || 72), 1), 336);

  if (!email || !email.includes("@") || !email.includes(".")) {
    throw new HttpsError("invalid-argument", "A valid email address is required.");
  }
  if (!ASSIGNABLE_ROLES.has(role)) {
    throw new HttpsError("invalid-argument", `Unsupported or disallowed role: ${role}`);
  }

  const rawToken = crypto.randomBytes(24).toString("base64url");
  const tokenHash = sha256(rawToken);
  const expiresAtMs = Date.now() + expiresHours * 3600 * 1000;

  const db = getDb();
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

  // Queue in-app + FCM notification if invited user already exists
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
 * Accepts a one-time invitation inside a Firestore transaction and sets custom claims.
 * Strictly requires email_verified === true to prevent unverified email takeover.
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

  await admin.auth().setCustomUserClaims(caller.uid, {
    superAdmin: false,
    role: granted.role,
    permissions: granted.permissions,
  });

  await writeAuditLog(
    db,
    caller.uid,
    caller.email,
    granted.role,
    "TEAM_INVITE_ACCEPTED",
    "admin_roles",
    caller.uid,
    `${caller.email} accepted invitation and received role ${granted.role}`
  );

  return { ok: true, role: granted.role, permissions: granted.permissions };
});

/**
 * Super Admin revokes a pending invitation.
 */
export const revokeTeamInvite = onCall(async (request) => {
  const actor = assertAuthorized(request);
  if (!actor.isSuperAdmin) {
    throw new HttpsError("permission-denied", "Only the Super Admin can revoke invitations.");
  }
  const inviteId = String(request.data?.inviteId || "").trim();
  if (!inviteId) throw new HttpsError("invalid-argument", "inviteId is required.");

  const db = getDb();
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
 * Strictly forbids removing/demoting protectedOwner / SUPER_ADMIN and revokes
 * refresh tokens on SUSPEND/REMOVE so old custom claims cannot linger.
 */
export const manageTeamMember = onCall(async (request) => {
  const actor = assertAuthorized(request);
  if (!actor.isSuperAdmin) {
    throw new HttpsError("permission-denied", "Only the Super Admin can manage team members.");
  }
  const targetUid = String(request.data?.targetUid || "").trim();
  const action = String(request.data?.action || "").trim().toUpperCase(); // UPDATE | SUSPEND | RESTORE | REMOVE
  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");

  const db = getDb();
  const ref = db.collection("admin_roles").doc(targetUid);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError("not-found", "Team member not found.");
  const target = snap.data()!;

  if (target.protectedOwner === true || target.role === "SUPER_ADMIN") {
    throw new HttpsError("permission-denied", "The primary Super Admin cannot be removed, suspended, or demoted.");
  }

  if (action === "REMOVE") {
    await ref.delete();
    await admin.auth().setCustomUserClaims(targetUid, null);
    await admin.auth().revokeRefreshTokens(targetUid);
  } else if (action === "SUSPEND") {
    await ref.update({ status: "SUSPENDED", updatedAt: admin.firestore.FieldValue.serverTimestamp() });
    await admin.auth().setCustomUserClaims(targetUid, null);
    await admin.auth().revokeRefreshTokens(targetUid);
  } else if (action === "RESTORE") {
    const safePerms = filterAllowedPermissions(target.permissions);
    await ref.update({ status: "ACTIVE", updatedAt: admin.firestore.FieldValue.serverTimestamp() });
    await admin.auth().setCustomUserClaims(targetUid, {
      superAdmin: false,
      role: target.role,
      permissions: safePerms,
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
      await admin.auth().setCustomUserClaims(targetUid, {
        superAdmin: false,
        role: newRole,
        permissions: newPermissions,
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
    `${action} applied to ${target.email || targetUid}`
  );
  return { ok: true };
});
