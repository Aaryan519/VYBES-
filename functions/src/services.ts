import { onDocumentCreated } from "firebase-functions/v2/firestore";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import {
  buildAccountDeletionAuditEntry,
  chunkArray,
  extractVybesAuthClaims,
  formatSafeStepErrorTag,
  resolveVybesFirestoreDatabaseId,
  resolveVybesStorageBucket,
  shouldDeletePublicProfileAfterUsernameStep,
  shouldDeliverNotification,
  shouldDeleteSharedAuthIdentity,
  validateMediaPrefix,
} from "./guards";

const dbId = resolveVybesFirestoreDatabaseId(process.env);
const getDb = () => getFirestore(admin.app(), dbId);

function getDedicatedVybesBucket() {
  const bucketName = resolveVybesStorageBucket(process.env);
  return admin.storage().bucket(bucketName);
}

async function deleteDocsInChunks(
  db: admin.firestore.Firestore,
  docs: admin.firestore.QueryDocumentSnapshot[]
): Promise<number> {
  const chunks = chunkArray(docs, 400);
  for (const chunk of chunks) {
    const batch = db.batch();
    chunk.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
  return docs.length;
}

/**
 * Triggers FCM push notification when an in-app notification document is created.
 * Respects per-category notification preferences in users/{userId}; security alerts
 * and team invitations always deliver.
 */
export const onNotificationCreated = onDocumentCreated(
  {
    document: "users/{userId}/notifications/{notificationId}",
    database: dbId,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const data = snap.data();
    const userId = event.params.userId;
    const type = String(data.type || "GENERAL").toUpperCase();
    const db = getDb();

    // Check recipient notification preferences
    const userDoc = await db.collection("users").doc(userId).get();
    const prefs = userDoc.exists ? userDoc.data() || {} : {};
    if (!shouldDeliverNotification(type, prefs)) {
      return;
    }

    const tokensSnap = await db.collection("users").doc(userId).collection("fcm_tokens").get();
    if (tokensSnap.empty) return;
    const tokens = tokensSnap.docs.map((d) => d.data().token as string).filter(Boolean);
    if (tokens.length === 0) return;

    const channelId =
      type === "SECURITY" || type === "TEAM_INVITE" ? "vybes_security" : "vybes_social";

    const payload: admin.messaging.MulticastMessage = {
      tokens,
      notification: {
        title: String(data.senderName || "VYBES").slice(0, 80),
        body: String(data.message || "You have a new update on VYBES").slice(0, 240),
      },
      data: {
        type,
        refId: String(data.refId || ""),
      },
      android: {
        priority: "high",
        notification: { channelId },
      },
    };

    const res = await admin.messaging().sendEachForMulticast(payload);
    // Clean up stale FCM tokens
    await Promise.all(
      res.responses.map(async (r, i) => {
        if (!r.success && r.error?.code === "messaging/registration-token-not-registered") {
          await tokensSnap.docs[i].ref.delete();
        }
      })
    );
  }
);

/**
 * Broadcasts an active announcement to topic `vybes_announcements` (and `vybes_admins` for admin-only).
 * Clients subscribe to FCM topics when FCM is enabled in Firebase Console.
 */
export const onAnnouncementCreated = onDocumentCreated(
  {
    document: "announcements/{announcementId}",
    database: dbId,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const data = snap.data();
    if (data.active === false) return;

    const audience = String(data.audience || "ALL").toUpperCase();
    const topic = audience === "ADMINS" ? "vybes_admins" : "vybes_announcements";

    await admin.messaging().send({
      topic,
      notification: {
        title: String(data.title || "VYBES Announcement").slice(0, 100),
        body: String(data.message || "").slice(0, 300),
      },
      data: {
        type: "ANNOUNCEMENT",
        audience,
        priority: String(data.priority || "NORMAL"),
      },
      android: {
        priority: data.priority === "HIGH" ? "high" : "normal",
        notification: { channelId: "vybes_announcements" },
      },
    });
  }
);

/**
 * Trusted server-side cascading VYBES account-data deletion.
 * - Scoped strictly to the named VYBES Firestore database.
 * - Cleans Storage prefixes ONLY when dedicated `VYBES_STORAGE_BUCKET` is configured;
 *   never touches the shared default bucket.
 * - Never deletes the shared Firebase Auth identity unless caller explicitly passes
 *   `{ deleteSharedAuthIdentity: true, confirmDeleteSharedIdentity: "DELETE_SHARED_AUTH_ACCOUNT" }`.
 */
export const deleteAccountCascade = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Authentication required.");
  const uid = request.auth.uid;
  const db = getDb();
  const partialFailures: string[] = [];

  async function runStep(stepName: string, fn: () => Promise<void>) {
    try {
      await fn();
    } catch (err) {
      console.warn(`[deleteAccountCascade] step failed: ${stepName} (${formatSafeStepErrorTag(err)})`);
      partialFailures.push(stepName);
    }
  }

  // Release reserved username if present
  await runStep("usernames", async () => {
    const pubSnap = await db.collection("public_profiles").doc(uid).get();
    const username = String(pubSnap.data()?.username || "").trim().toLowerCase();
    if (username) {
      const unameRef = db.collection("usernames").doc(username);
      const unameSnap = await unameRef.get();
      if (unameSnap.exists && unameSnap.data()?.userId === uid) {
        await unameRef.delete();
      }
    }
  });

  // Delete owned posts, reels, stories in safe batch chunks
  for (const col of ["posts", "reels", "stories"]) {
    await runStep(col, async () => {
      const snap = await db.collection(col).where("authorId", "==", uid).get();
      if (!snap.empty) await deleteDocsInChunks(db, snap.docs);
    });
  }

  // Delete owned highlights & playlists
  for (const col of ["highlights", "playlists"]) {
    await runStep(col, async () => {
      const snap = await db.collection(col).where("ownerId", "==", uid).get();
      if (!snap.empty) await deleteDocsInChunks(db, snap.docs);
    });
  }

  // Delete follow edges involving this user
  await runStep("follows_outgoing", async () => {
    const followingSnap = await db.collection("follows").where("followerId", "==", uid).get();
    if (!followingSnap.empty) await deleteDocsInChunks(db, followingSnap.docs);
  });
  await runStep("follows_incoming", async () => {
    const followersSnap = await db.collection("follows").where("targetId", "==", uid).get();
    if (!followersSnap.empty) await deleteDocsInChunks(db, followersSnap.docs);
  });

  // Delete active note, public profile, and private doc tree (including music_signals, music_prefs, fcm_tokens, notifications)
  await runStep("notes", async () => {
    await db.collection("notes").doc(uid).delete();
  });
  if (shouldDeletePublicProfileAfterUsernameStep(partialFailures)) {
    await runStep("public_profiles", async () => {
      await db.collection("public_profiles").doc(uid).delete();
    });
  } else {
    partialFailures.push("public_profiles_deferred");
  }
  await runStep("users_tree", async () => {
    await db.recursiveDelete(db.collection("users").doc(uid));
  });

  // Dedicated-bucket-only Storage prefix cleanup (never falls back to shared default bucket)
  let storageCleanup = "SKIPPED_BUCKET_NOT_CONFIGURED";
  if (process.env.VYBES_STORAGE_BUCKET) {
    try {
      const bucket = getDedicatedVybesBucket();
      for (const prefix of [`avatars/${uid}/`, `posts/${uid}/`, `reels/${uid}/`, `stories/${uid}/`]) {
        await bucket.deleteFiles({ prefix });
      }
      storageCleanup = "COMPLETED";
    } catch (err) {
      const errTag = formatSafeStepErrorTag(err);
      console.warn(`[deleteAccountCascade] storage cleanup failed (${errTag})`);
      storageCleanup = `FAILED: ${errTag}`;
      partialFailures.push("storage_prefix_cleanup");
    }
  }

  // Shared Firebase Auth identity deletion is strictly opt-in with explicit confirmation
  let authIdentityDeleted = false;
  if (shouldDeleteSharedAuthIdentity(request.data as Record<string, unknown> | undefined)) {
    try {
      await admin.auth().deleteUser(uid);
      authIdentityDeleted = true;
    } catch (err) {
      console.warn(`[deleteAccountCascade] shared_auth_delete failed (${formatSafeStepErrorTag(err)})`);
      partialFailures.push("shared_auth_delete");
    }
  }

  // Record non-PII immutable audit entry (best-effort; never masks deletion outcome)
  await runStep("audit_log", async () => {
    const entry = buildAccountDeletionAuditEntry({
      uid,
      storageCleanup,
      authIdentityDeleted,
      partialFailures,
    });
    await db.collection("audit_logs").add({
      ...entry,
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
    });
  });

  return {
    ok: partialFailures.length === 0,
    vybesDataDeleted: true,
    storageCleanup,
    authIdentityDeleted,
    partialFailures,
  };
});

/**
 * Server-side aggregation for personalized music taste profile.
 * Strictly honors users/{uid}/music_prefs/privacy flags.
 */
export const refreshMusicRecommendations = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Authentication required.");
  const uid = request.auth.uid;
  const db = getDb();

  const privacySnap = await db.collection("users").doc(uid).collection("music_prefs").doc("privacy").get();
  if (privacySnap.exists) {
    const p = privacySnap.data() || {};
    if (p.personalizationEnabled === false || p.collectListeningHistory === false) {
      return { ok: true, skipped: true, topArtists: [], topGenres: [] };
    }
  }

  const signalsSnap = await db
    .collection("users")
    .doc(uid)
    .collection("music_signals")
    .orderBy("playCount", "desc")
    .limit(50)
    .get();

  const artistScores = new Map<string, number>();
  const genreScores = new Map<string, number>();

  signalsSnap.docs.forEach((doc) => {
    const s = doc.data();
    const weight = (Number(s.playCount || 0) * 2) + (Number(s.completionCount || 0) * 3) - Number(s.skipCount || 0);
    if (weight <= 0) return;
    const artist = String(s.artist || "").trim();
    const genre = String(s.genre || "").trim();
    if (artist) artistScores.set(artist, (artistScores.get(artist) || 0) + weight);
    if (genre) genreScores.set(genre, (genreScores.get(genre) || 0) + weight);
  });

  const topArtists = [...artistScores.entries()].sort((a, b) => b[1] - a[1]).slice(0, 10).map((e) => e[0]);
  const topGenres = [...genreScores.entries()].sort((a, b) => b[1] - a[1]).slice(0, 8).map((e) => e[0]);

  await db.collection("users").doc(uid).collection("music_prefs").doc("taste_summary").set(
    {
      topArtists,
      topGenres,
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  return { ok: true, topArtists, topGenres };
});

/**
 * Admin-only orphan Storage media cleanup for a deleted post/reel/story path.
 * Uses strictly VYBES-namespaced custom claims and requires dedicated `VYBES_STORAGE_BUCKET`.
 */
export const deleteMediaPrefix = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Authentication required.");
  const token = request.auth.token || {};
  const claims = extractVybesAuthClaims(token);
  if (!claims.isModeratorOrAbove) {
    throw new HttpsError("permission-denied", "VYBES admin or moderator role required.");
  }
  const db = getDb();
  const roleSnap = await db.collection("admin_roles").doc(request.auth.uid).get();
  if (roleSnap.exists && roleSnap.data()?.status !== "ACTIVE") {
    throw new HttpsError("permission-denied", "VYBES admin role document is not active.");
  }

  const prefixCheck = validateMediaPrefix(request.data?.prefix);
  if (!prefixCheck.ok) {
    throw new HttpsError("invalid-argument", prefixCheck.reason);
  }
  const prefix = prefixCheck.prefix;

  let bucket: ReturnType<typeof admin.storage> extends { bucket: (...args: any[]) => infer B } ? B : never;
  try {
    bucket = getDedicatedVybesBucket();
  } catch (err) {
    throw new HttpsError(
      "failed-precondition",
      err instanceof Error ? err.message : "VYBES_STORAGE_BUCKET is not configured."
    );
  }

  await bucket.deleteFiles({ prefix });

  await db.collection("audit_logs").add({
    actorUid: request.auth.uid,
    actorName: String(token.email || request.auth.uid).slice(0, 80),
    actorRole: claims.vybesRole || "ADMIN",
    action: "STORAGE_MEDIA_DELETED",
    targetType: "storage",
    targetId: `${bucket.name}/${prefix}`.slice(0, 160),
    summary: `Deleted media prefix ${prefix} from dedicated bucket ${bucket.name}`,
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true, bucket: bucket.name, deletedPrefix: prefix };
});
