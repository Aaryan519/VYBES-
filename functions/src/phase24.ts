import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import { onDocumentCreated, onDocumentWritten } from "firebase-functions/v2/firestore";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { resolveVybesFirestoreDatabaseId } from "./guards";
import {
  applyClampedDelta,
  computeCounterDelta,
  evaluateCounterEvent,
  sanitizeCounterEventId,
} from "./counterLogic";
import {
  buildDailyInsightSnapshotDoc,
  computeStickerStatDelta,
  evaluateScheduledPostTransition,
  formatUtcDateId,
  sanitizeChannelTopic,
  shouldSendBroadcastFanout,
} from "./phase24Logic";

const dbId = resolveVybesFirestoreDatabaseId(process.env);
const getDb = () => getFirestore(admin.app(), dbId);
const COUNTER_EVENTS_COL = "counter_events";

/**
 * Aggregates interactive Story sticker responses into stories/{storyId}/sticker_stats/{stickerId}
 * atomically and idempotently per event ID.
 */
export const onStoryStickerResponseCreated = onDocumentCreated(
  {
    document: "stories/{storyId}/sticker_responses/{responseId}",
    database: dbId,
  },
  async (event) => {
    const snap = event.data;
    if (!snap || !snap.exists) return;
    const data = snap.data() ?? {};
    const stickerId = typeof data.stickerId === "string" ? data.stickerId.trim() : "";
    const stickerType = typeof data.stickerType === "string" ? data.stickerType.trim().toUpperCase() : "";
    const selectedOptionIndex = typeof data.selectedOptionIndex === "number" ? data.selectedOptionIndex : -1;
    if (!stickerId) return;

    const { storyId } = event.params;
    const db = getDb();
    const markerRef = db.collection(COUNTER_EVENTS_COL).doc(sanitizeCounterEventId(event.id, "sticker_resp"));
    const statsRef = db.collection("stories").doc(storyId).collection("sticker_stats").doc(stickerId);

    await db.runTransaction(async (tx) => {
      const markerSnap = await tx.get(markerRef);
      if (markerSnap.exists) return;

      const statsSnap = await tx.get(statsRef);
      const next = computeStickerStatDelta(
        statsSnap.exists ? statsSnap.get("totalResponses") : 0,
        statsSnap.exists ? statsSnap.get("optionCounts") : [0, 0, 0, 0],
        stickerType,
        selectedOptionIndex
      );

      tx.set(
        statsRef,
        {
          stickerId,
          totalResponses: next.totalResponses,
          optionCounts: next.optionCounts,
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      tx.set(markerRef, {
        scope: "sticker_resp",
        storyId,
        stickerId,
        processedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    });
  }
);

/**
 * Idempotent scheduled post publisher.
 * Runs every 5 minutes, locks each due doc in a transaction, writes posts/{scheduleId}
 * once, and transitions scheduled_posts/{scheduleId} to PUBLISHED (or FAILED).
 *
 * NOTE: Not deployed live until after 26 December 2026 infrastructure cutover.
 */
export const publishScheduledPosts = onSchedule(
  {
    schedule: "every 5 minutes",
    timeoutSeconds: 120,
  },
  async () => {
    const db = getDb();
    const nowMs = Date.now();
    const dueSnap = await db
      .collectionGroup("scheduled_posts")
      .where("status", "==", "SCHEDULED")
      .where("scheduledForMs", "<=", nowMs)
      .limit(25)
      .get();

    for (const doc of dueSnap.docs) {
      const scheduleId = doc.id;
      const postRef = db.collection("posts").doc(scheduleId);

      try {
        await db.runTransaction(async (tx) => {
          const fresh = await tx.get(doc.ref);
          if (!fresh.exists) return;
          const data = fresh.data() ?? {};
          const existingPost = await tx.get(postRef);

          const decision = evaluateScheduledPostTransition({
            scheduleId,
            status: String(data.status ?? ""),
            scheduledForMs: Number(data.scheduledForMs ?? 0),
            nowMs,
            attemptCount: Number(data.attemptCount ?? 0),
            targetPostExists: existingPost.exists,
          });

          if (decision.action === "SKIP_MAX_RETRIES") {
            tx.update(doc.ref, {
              status: "FAILED",
              failureReason: "Maximum publish retries exceeded.",
              updatedAt: admin.firestore.FieldValue.serverTimestamp(),
            });
            return;
          }
          if (decision.action !== "PUBLISH") {
            if (existingPost.exists && data.status !== "PUBLISHED") {
              tx.update(doc.ref, {
                status: "PUBLISHED",
                publishedPostId: scheduleId,
                updatedAt: admin.firestore.FieldValue.serverTimestamp(),
              });
            }
            return;
          }

          const mediaUrls = Array.isArray(data.mediaUrls)
            ? data.mediaUrls.filter((u: unknown) => typeof u === "string" && u.length > 0).slice(0, 5)
            : [];
          if (mediaUrls.length === 0) {
            tx.update(doc.ref, {
              status: "FAILED",
              failureReason: "Scheduled post has no valid media URLs.",
              attemptCount: Number(data.attemptCount ?? 0) + 1,
              updatedAt: admin.firestore.FieldValue.serverTimestamp(),
            });
            return;
          }

          const nowTs = admin.firestore.FieldValue.serverTimestamp();
          tx.set(postRef, {
            id: scheduleId,
            authorId: String(data.ownerId ?? ""),
            authorName: String(data.authorName ?? "VYBES Creator"),
            authorUsername: String(data.authorUsername ?? "creator"),
            authorAvatarUrl: String(data.authorAvatarUrl ?? ""),
            authorPrivate: Boolean(data.authorPrivate ?? false),
            mediaUrl: mediaUrls[0],
            mediaUrls,
            mediaType: data.mediaType === "VIDEO" ? "VIDEO" : "PHOTO",
            caption: String(data.caption ?? ""),
            hashtags: Array.isArray(data.hashtags) ? data.hashtags.slice(0, 20) : [],
            mentions: Array.isArray(data.mentions) ? data.mentions.slice(0, 20) : [],
            taggedUsernames: Array.isArray(data.taggedUsernames) ? data.taggedUsernames.slice(0, 20) : [],
            attachedTrackId: String(data.attachedTrackId ?? ""),
            attachedTrackTitle: String(data.attachedTrackTitle ?? ""),
            attachedTrackArtist: String(data.attachedTrackArtist ?? ""),
            attachedTrackArtUrl: String(data.attachedTrackArtUrl ?? ""),
            attachedTrackStreamUrl: String(data.attachedTrackStreamUrl ?? ""),
            attachedTrackDurationMs: Number(data.attachedTrackDurationMs ?? 0),
            likesCount: 0,
            commentsCount: 0,
            savesCount: 0,
            viewsCount: 0,
            edited: false,
            createdAt: nowTs,
            updatedAt: nowTs,
          });

          tx.update(doc.ref, {
            status: "PUBLISHED",
            publishedPostId: scheduleId,
            failureReason: "",
            attemptCount: Number(data.attemptCount ?? 0) + 1,
            updatedAt: nowTs,
          });
        });
      } catch (err) {
        const message = err instanceof Error ? err.message.slice(0, 240) : "Unknown publish error";
        await doc.ref.set(
          {
            status: "FAILED",
            failureReason: message,
            attemptCount: admin.firestore.FieldValue.increment(1),
            updatedAt: admin.firestore.FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }
    }
  }
);

/**
 * Daily Creator Insights snapshot aggregator.
 * Records only real stored metrics (followers, posts, reels, likes, comments, views)
 * under users/{uid}/insight_snapshots/{yyyy-MM-dd}.
 * Does NOT fabricate reach, impressions, shares, or historical backfill.
 */
export const aggregateCreatorInsights = onSchedule(
  {
    schedule: "every 24 hours",
    timeoutSeconds: 300,
  },
  async () => {
    const db = getDb();
    const dateId = formatUtcDateId(Date.now());
    const profilesSnap = await db.collection("public_profiles").limit(200).get();

    for (const profileDoc of profilesSnap.docs) {
      const uid = profileDoc.id;
      const profile = profileDoc.data() ?? {};

      const [postsSnap, reelsSnap] = await Promise.all([
        db.collection("posts").where("authorId", "==", uid).get(),
        db.collection("reels").where("authorId", "==", uid).get(),
      ]);

      let totalLikes = 0;
      let totalComments = 0;
      let totalViews = 0;

      for (const p of postsSnap.docs) {
        const d = p.data();
        totalLikes += Number(d.likesCount ?? 0);
        totalComments += Number(d.commentsCount ?? 0);
      }
      for (const r of reelsSnap.docs) {
        const d = r.data();
        totalLikes += Number(d.likesCount ?? 0);
        totalComments += Number(d.commentsCount ?? 0);
        totalViews += Number(d.viewsCount ?? 0);
      }

      const snapshot = buildDailyInsightSnapshotDoc({
        dateId,
        followersCount: Number(profile.followersCount ?? 0),
        postsCount: postsSnap.size,
        reelsCount: reelsSnap.size,
        totalLikes,
        totalComments,
        totalViews,
      });

      await db
        .collection("users")
        .doc(uid)
        .collection("insight_snapshots")
        .doc(dateId)
        .set(
          {
            ...snapshot,
            recordedAt: admin.firestore.FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
    }
  }
);

/**
 * Reconciles broadcast_channels/{channelId}.memberCount idempotently via counter_events.
 */
export const onChannelMemberWritten = onDocumentWritten(
  {
    document: "broadcast_channels/{channelId}/members/{memberId}",
    database: dbId,
  },
  async (event) => {
    const beforeExists = Boolean(event.data?.before.exists);
    const afterExists = Boolean(event.data?.after.exists);
    const delta = computeCounterDelta(beforeExists, afterExists);
    if (delta === 0) return;

    const { channelId } = event.params;
    const db = getDb();
    const markerRef = db.collection(COUNTER_EVENTS_COL).doc(sanitizeCounterEventId(event.id, "channel_members"));
    const channelRef = db.collection("broadcast_channels").doc(channelId);

    await db.runTransaction(async (tx) => {
      const markerSnap = await tx.get(markerRef);
      if (!evaluateCounterEvent(markerSnap.exists, delta).shouldApply) return;

      const chSnap = await tx.get(channelRef);
      if (!chSnap.exists || chSnap.get("deleted") === true) {
        tx.set(markerRef, {
          scope: "channel_members",
          delta: 0,
          skippedMissingOrDeleted: true,
          processedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        return;
      }

      tx.update(channelRef, {
        memberCount: applyClampedDelta(chSnap.get("memberCount"), delta),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      tx.set(markerRef, {
        scope: "channel_members",
        channelId,
        delta,
        processedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    });
  }
);

/**
 * Updates Broadcast Channel preview metadata and sends a scoped FCM topic notification
 * ONLY when the channel is not deleted and sender is the owner or an authorized moderator.
 */
export const onBroadcastMessageCreated = onDocumentCreated(
  {
    document: "broadcast_channels/{channelId}/messages/{messageId}",
    database: dbId,
  },
  async (event) => {
    const msgSnap = event.data;
    if (!msgSnap || !msgSnap.exists) return;
    const msg = msgSnap.data() ?? {};
    const { channelId } = event.params;
    const db = getDb();

    const channelRef = db.collection("broadcast_channels").doc(channelId);
    const chSnap = await channelRef.get();
    if (!chSnap.exists) return;
    const ch = chSnap.data() ?? {};

    const allowed = shouldSendBroadcastFanout({
      channelDeleted: Boolean(ch.deleted ?? false),
      ownerId: String(ch.ownerId ?? ""),
      moderatorUids: Array.isArray(ch.moderatorUids) ? ch.moderatorUids : [],
      senderId: String(msg.senderId ?? ""),
    });
    if (!allowed) return;

    const previewText = String(msg.text ?? "").trim() ||
      (msg.messageType === "TRACK" ? "Shared a track" : msg.messageType === "VIDEO" ? "Shared a video" : "Shared an image");

    await channelRef.update({
      lastMessage: previewText.slice(0, 200),
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    });

    const topic = sanitizeChannelTopic(channelId);
    try {
      await admin.messaging().send({
        topic,
        notification: {
          title: String(ch.name ?? "VYBES Channel").slice(0, 80),
          body: previewText.slice(0, 140),
        },
        data: {
          vybes_notification_type: "CHANNEL",
          vybes_notification_ref_id: channelId,
        },
      });
    } catch {
      // Non-fatal: topic delivery requires live FCM registration; message & preview stay persisted.
    }
  }
);
