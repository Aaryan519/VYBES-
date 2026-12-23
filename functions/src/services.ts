import { onDocumentCreated } from "firebase-functions/v2/firestore";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import { chunkArray, shouldDeliverNotification } from "./guards";

const dbId = process.env.VYBES_FIRESTORE_DATABASE_ID || "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";
const getDb = () => getFirestore(admin.app(), dbId);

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
 * Trusted server-side cascading account deletion cleanup.
 * Releases reserved username, deletes owned content in chunked batches (<=400),
 * recursively deletes private user tree, cleans Storage prefixes best-effort,
 * and deletes the Firebase Auth account.
 */
export const deleteAccountCascade = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Authentication required.");
  const uid = request.auth.uid;
  const db = getDb();

  // Release reserved username if present
  const pubSnap = await db.collection("public_profiles").doc(uid).get();
  const username = String(pubSnap.data()?.username || "").trim().toLowerCase();
  if (username) {
    const unameRef = db.collection("usernames").doc(username);
    const unameSnap = await unameRef.get();
    if (unameSnap.exists && unameSnap.data()?.userId === uid) {
      await unameRef.delete();
    }
  }

  // Delete owned posts, reels, stories in safe batch chunks
  for (const col of ["posts", "reels", "stories"]) {
    const snap = await db.collection(col).where("authorId", "==", uid).get();
    if (!snap.empty) await deleteDocsInChunks(db, snap.docs);
  }

  // Delete owned highlights & playlists
  for (const col of ["highlights", "playlists"]) {
    const snap = await db.collection(col).where("ownerId", "==", uid).get();
    if (!snap.empty) await deleteDocsInChunks(db, snap.docs);
  }

  // Delete follow edges involving this user
  const followingSnap = await db.collection("follows").where("followerId", "==", uid).get();
  if (!followingSnap.empty) await deleteDocsInChunks(db, followingSnap.docs);
  const followersSnap = await db.collection("follows").where("targetId", "==", uid).get();
  if (!followersSnap.empty) await deleteDocsInChunks(db, followersSnap.docs);

  // Delete public profile and private doc tree (including music_signals, music_prefs, fcm_tokens, notifications)
  await db.collection("public_profiles").doc(uid).delete();
  await db.recursiveDelete(db.collection("users").doc(uid));

  // Best-effort Storage prefix cleanup
  try {
    const bucket = admin.storage().bucket();
    for (const prefix of [`avatars/${uid}/`, `posts/${uid}/`, `reels/${uid}/`, `stories/${uid}/`]) {
      await bucket.deleteFiles({ prefix });
    }
  } catch {
    // Storage bucket may not be provisioned yet
  }

  await admin.auth().deleteUser(uid);
  return { ok: true };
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
 */
export const deleteMediaPrefix = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Authentication required.");
  const token = request.auth.token || {};
  const isAllowed =
    token.superAdmin === true ||
    token.role === "SUPER_ADMIN" ||
    token.role === "ADMIN" ||
    token.role === "MODERATOR";
  if (!isAllowed) {
    throw new HttpsError("permission-denied", "Admin or moderator role required.");
  }
  const prefix = String(request.data?.prefix || "").trim();
  const validPrefix = /^(avatars|posts|reels|stories)\/[a-zA-Z0-9_-]+\//.test(prefix) && !prefix.includes("..");
  if (!validPrefix) {
    throw new HttpsError("invalid-argument", "Invalid media prefix.");
  }

  const bucket = admin.storage().bucket();
  await bucket.deleteFiles({ prefix });

  const db = getDb();
  await db.collection("audit_logs").add({
    actorUid: request.auth.uid,
    actorName: String(token.email || request.auth.uid).slice(0, 80),
    actorRole: String(token.role || "ADMIN"),
    action: "STORAGE_MEDIA_DELETED",
    targetType: "storage",
    targetId: prefix.slice(0, 160),
    summary: `Deleted media prefix ${prefix}`,
    createdAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true, deletedPrefix: prefix };
});
