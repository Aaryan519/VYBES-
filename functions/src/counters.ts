import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import { onDocumentCreated, onDocumentWritten } from "firebase-functions/v2/firestore";
import { resolveVybesFirestoreDatabaseId } from "./guards";
import {
  applyClampedDelta,
  computeCounterDelta,
  evaluateCounterEvent,
  sanitizeCounterEventId,
} from "./counterLogic";

const dbId = resolveVybesFirestoreDatabaseId(process.env);
const getDb = () => getFirestore(admin.app(), dbId);

const COUNTER_EVENTS_COL = "counter_events";

/**
 * Atomically applies a counter delta once per Cloud Functions event ID using
 * a Firestore transaction and `counter_events/{eventId}` idempotency marker.
 * Prevents double-counting under retries, duplicate deliveries, and deletes.
 */
export async function reconcileSingleCounter(
  eventId: string,
  scope: string,
  targetRef: admin.firestore.DocumentReference,
  field: string,
  beforeExists: boolean,
  afterExists: boolean,
  dbOverride?: admin.firestore.Firestore
): Promise<boolean> {
  const delta = computeCounterDelta(beforeExists, afterExists);
  if (delta === 0) return false;

  const db = dbOverride ?? getDb();
  const markerId = sanitizeCounterEventId(eventId, scope);
  const markerRef = db.collection(COUNTER_EVENTS_COL).doc(markerId);

  return db.runTransaction(async (tx) => {
    const markerSnap = await tx.get(markerRef);
    const decision = evaluateCounterEvent(markerSnap.exists, delta);
    if (!decision.shouldApply) return false;

    const targetSnap = await tx.get(targetRef);
    if (!targetSnap.exists) {
      // Parent content may have been deleted concurrently; still mark event processed.
      tx.set(markerRef, {
        scope,
        delta: 0,
        skippedMissingParent: true,
        processedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return false;
    }

    const nextValue = applyClampedDelta(targetSnap.get(field), delta);
    tx.update(targetRef, {
      [field]: nextValue,
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    tx.set(markerRef, {
      scope,
      targetPath: targetRef.path,
      field,
      delta,
      processedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    return true;
  });
}

export async function reconcileFollowEdge(
  eventId: string,
  followerId: string,
  targetId: string,
  beforeExists: boolean,
  afterExists: boolean,
  dbOverride?: admin.firestore.Firestore
): Promise<boolean> {
  const delta = computeCounterDelta(beforeExists, afterExists);
  if (delta === 0) return false;
  if (!followerId || !targetId || followerId === targetId) return false;

  const db = dbOverride ?? getDb();
  const markerId = sanitizeCounterEventId(eventId, "follows");
  const markerRef = db.collection(COUNTER_EVENTS_COL).doc(markerId);
  const followerRef = db.collection("public_profiles").doc(followerId);
  const targetRef = db.collection("public_profiles").doc(targetId);

  return db.runTransaction(async (tx) => {
    const markerSnap = await tx.get(markerRef);
    if (!evaluateCounterEvent(markerSnap.exists, delta).shouldApply) return false;

    const [followerSnap, targetSnap] = await Promise.all([
      tx.get(followerRef),
      tx.get(targetRef),
    ]);

    if (followerSnap.exists) {
      tx.update(followerRef, {
        followingCount: applyClampedDelta(followerSnap.get("followingCount"), delta),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }
    if (targetSnap.exists) {
      tx.update(targetRef, {
        followersCount: applyClampedDelta(targetSnap.get("followersCount"), delta),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    }
    tx.set(markerRef, {
      scope: "follows",
      followerId,
      targetId,
      delta,
      processedAt: admin.firestore.FieldValue.serverTimestamp(),
    });
    return true;
  });
}

/**
 * Server-authoritative, deduplicated Reel viewsCounter trigger.
 * Clients can only create-once `reels/{reelId}/views/{userId}` and CANNOT write `viewsCount`.
 */
export const onReelViewCreated = onDocumentCreated(
  {
    document: "reels/{reelId}/views/{userId}",
    database: dbId,
  },
  async (event) => {
    const { reelId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "reel_views",
      db.collection("reels").doc(reelId),
      "viewsCount",
      false,
      Boolean(event.data?.exists)
    );
  }
);

/**
 * Server-authoritative Reel likesCount reconciliation (idempotent on retries/deletes).
 */
export const onReelLikeWritten = onDocumentWritten(
  {
    document: "reels/{reelId}/likes/{userId}",
    database: dbId,
  },
  async (event) => {
    const { reelId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "reel_likes",
      db.collection("reels").doc(reelId),
      "likesCount",
      Boolean(event.data?.before.exists),
      Boolean(event.data?.after.exists)
    );
  }
);

/**
 * Server-authoritative Post likesCount reconciliation (idempotent on retries/deletes).
 */
export const onPostLikeWritten = onDocumentWritten(
  {
    document: "posts/{postId}/likes/{userId}",
    database: dbId,
  },
  async (event) => {
    const { postId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "post_likes",
      db.collection("posts").doc(postId),
      "likesCount",
      Boolean(event.data?.before.exists),
      Boolean(event.data?.after.exists)
    );
  }
);

/**
 * Server-authoritative Post commentsCount reconciliation.
 */
export const onPostCommentWritten = onDocumentWritten(
  {
    document: "posts/{postId}/comments/{commentId}",
    database: dbId,
  },
  async (event) => {
    const { postId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "post_comments",
      db.collection("posts").doc(postId),
      "commentsCount",
      Boolean(event.data?.before.exists),
      Boolean(event.data?.after.exists)
    );
  }
);

/**
 * Server-authoritative Reel commentsCount reconciliation.
 */
export const onReelCommentWritten = onDocumentWritten(
  {
    document: "reels/{reelId}/comments/{commentId}",
    database: dbId,
  },
  async (event) => {
    const { reelId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "reel_comments",
      db.collection("reels").doc(reelId),
      "commentsCount",
      Boolean(event.data?.before.exists),
      Boolean(event.data?.after.exists)
    );
  }
);

/**
 * Server-authoritative Post comment likesCount reconciliation.
 */
export const onPostCommentLikeWritten = onDocumentWritten(
  {
    document: "posts/{postId}/comments/{commentId}/likes/{userId}",
    database: dbId,
  },
  async (event) => {
    const { postId, commentId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "post_comment_likes",
      db.collection("posts").doc(postId).collection("comments").doc(commentId),
      "likesCount",
      Boolean(event.data?.before.exists),
      Boolean(event.data?.after.exists)
    );
  }
);

/**
 * Server-authoritative Reel comment likesCount reconciliation.
 */
export const onReelCommentLikeWritten = onDocumentWritten(
  {
    document: "reels/{reelId}/comments/{commentId}/likes/{userId}",
    database: dbId,
  },
  async (event) => {
    const { reelId, commentId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "reel_comment_likes",
      db.collection("reels").doc(reelId).collection("comments").doc(commentId),
      "likesCount",
      Boolean(event.data?.before.exists),
      Boolean(event.data?.after.exists)
    );
  }
);

/**
 * Server-authoritative Story viewersCount reconciliation (create-once).
 */
export const onStoryViewerCreated = onDocumentCreated(
  {
    document: "stories/{storyId}/viewers/{userId}",
    database: dbId,
  },
  async (event) => {
    const { storyId } = event.params;
    const db = getDb();
    await reconcileSingleCounter(
      event.id,
      "story_viewers",
      db.collection("stories").doc(storyId),
      "viewersCount",
      false,
      Boolean(event.data?.exists)
    );
  }
);

/**
 * Server-authoritative follower/following count reconciliation on follows/{followId}.
 * Updates both profiles inside a single transaction guarded by an event marker.
 */
export const onFollowEdgeWritten = onDocumentWritten(
  {
    document: "follows/{followId}",
    database: dbId,
  },
  async (event) => {
    const beforeExists = Boolean(event.data?.before.exists);
    const afterExists = Boolean(event.data?.after.exists);
    const source = (afterExists ? event.data?.after.data() : event.data?.before.data()) ?? {};
    const followerId = typeof source.followerId === "string" ? source.followerId : "";
    const targetId = typeof source.targetId === "string" ? source.targetId : "";
    await reconcileFollowEdge(event.id, followerId, targetId, beforeExists, afterExists);
  }
);
