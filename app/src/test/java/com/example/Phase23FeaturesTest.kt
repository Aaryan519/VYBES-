package com.example

import com.example.data.model.ChatMessage
import com.example.data.model.Comment
import com.example.data.model.Conversation
import com.example.data.model.PaginationLogic
import com.example.data.model.Post
import com.example.data.model.Reel
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class Phase23FeaturesTest {

    private fun post(
        id: String,
        authorId: String,
        ageHours: Long = 1L,
        likes: Long = 0L,
        comments: Long = 0L,
        isPrivate: Boolean = false,
        trackId: String = ""
    ): Post {
        val nowMs = 1_700_000_000_000L
        return Post(
            id = id,
            authorId = authorId,
            authorName = "User $authorId",
            authorUsername = authorId,
            authorPrivate = isPrivate,
            mediaUrl = "https://example.com/$id.jpg",
            likesCount = likes,
            commentsCount = comments,
            attachedTrackId = trackId,
            createdAt = Timestamp(Date(nowMs - ageHours * 3_600_000L))
        )
    }

    @Test
    fun mergeUniquePage_deduplicatesAndPreservesOrder() {
        val p1 = post("p1", "a")
        val p2 = post("p2", "b")
        val p3 = post("p3", "c")
        val merged = PaginationLogic.mergeUniquePage(
            existing = listOf(p1, p2),
            incoming = listOf(p2, p3, p1),
            replaceExisting = false,
            keySelector = { it.id }
        )
        assertEquals(listOf("p1", "p2", "p3"), merged.map { it.id })
    }

    @Test
    fun mergeUniquePage_replaceExistingResetsOnRefresh() {
        val refreshed = PaginationLogic.mergeUniquePage(
            existing = listOf(post("old1", "a")),
            incoming = listOf(post("new1", "b"), post("new1", "b")),
            replaceExisting = true,
            keySelector = { it.id }
        )
        assertEquals(listOf("new1"), refreshed.map { it.id })
    }

    @Test
    fun rankForYouPosts_excludesBlockedAndUnfollowedPrivatePosts() {
        val nowMs = 1_700_000_000_000L
        val ranked = PaginationLogic.rankForYouPosts(
            posts = listOf(
                post("pub", "alice", ageHours = 2, likes = 10),
                post("blocked", "eve", ageHours = 1, likes = 999),
                post("priv_unfollowed", "mallory", ageHours = 1, isPrivate = true),
                post("priv_followed", "bob", ageHours = 1, isPrivate = true),
                post("priv_mine", "me", ageHours = 1, isPrivate = true)
            ),
            currentUid = "me",
            followingIds = setOf("bob"),
            blockedUids = setOf("eve"),
            likedTrackIds = emptySet(),
            nowMs = nowMs
        )
        val ids = ranked.map { it.id }.toSet()
        assertTrue("pub" in ids)
        assertTrue("priv_followed" in ids)
        assertTrue("priv_mine" in ids)
        assertFalse("blocked" in ids)
        assertFalse("priv_unfollowed" in ids)
    }

    @Test
    fun rankForYouPosts_boostsMusicTasteAndEngagementDeterministically() {
        val nowMs = 1_700_000_000_000L
        val plain = post("plain", "a", ageHours = 4, likes = 1)
        val matched = post("matched", "b", ageHours = 4, likes = 1, trackId = "track_fav")
        val popular = post("popular", "c", ageHours = 4, likes = 100, comments = 40)

        val ranked = PaginationLogic.rankForYouPosts(
            posts = listOf(plain, matched, popular),
            currentUid = "me",
            followingIds = emptySet(),
            blockedUids = emptySet(),
            likedTrackIds = setOf("track_fav"),
            nowMs = nowMs
        )
        assertEquals("popular", ranked.first().id)
        assertEquals("plain", ranked.last().id)
    }

    @Test
    fun filterFollowingPosts_keepsOnlySelfAndFollowedNonBlocked() {
        val result = PaginationLogic.filterFollowingPosts(
            posts = listOf(
                post("mine", "me", ageHours = 3),
                post("f1", "bob", ageHours = 1),
                post("blocked_follow", "eve", ageHours = 0),
                post("stranger", "zoe", ageHours = 0)
            ),
            currentUid = "me",
            followingIds = setOf("bob", "eve"),
            blockedUids = setOf("eve")
        )
        assertEquals(listOf("f1", "mine"), result.map { it.id })
    }

    @Test
    fun postPinning_enforcesOwnershipAndMaxThreePins() {
        val ownPost = post("p4", "me")
        val foreignPost = post("p9", "bob")

        val denied = PaginationLogic.computeUpdatedPinnedIds(emptyList(), foreignPost, "me")
        assertTrue(denied.isFailure)

        val maxExceeded = PaginationLogic.computeUpdatedPinnedIds(
            listOf("p1", "p2", "p3"),
            ownPost,
            "me"
        )
        assertTrue(maxExceeded.isFailure)

        val added = PaginationLogic.computeUpdatedPinnedIds(listOf("p1", "p2"), ownPost, "me")
        assertEquals(listOf("p4", "p1", "p2"), added.getOrThrow())

        val unpinned = PaginationLogic.computeUpdatedPinnedIds(
            listOf("p4", "p1", "p2"),
            ownPost,
            "me"
        )
        assertEquals(listOf("p1", "p2"), unpinned.getOrThrow())

        val ordered = PaginationLogic.orderPinnedFirst(
            listOf(post("p1", "me", ageHours = 1), post("p2", "me", ageHours = 2)),
            listOf("p2")
        )
        assertEquals(listOf("p2", "p1"), ordered.map { it.id })
    }

    @Test
    fun reelViewTracking_respectsThresholdAndDeduplicates() {
        assertFalse(PaginationLogic.shouldRecordReelView("r1", 1999L, emptySet()))
        assertTrue(PaginationLogic.shouldRecordReelView("r1", 2000L, emptySet()))
        assertFalse(PaginationLogic.shouldRecordReelView("r1", 5000L, setOf("r1")))
        assertFalse(PaginationLogic.shouldRecordReelView("", 5000L, emptySet()))
    }

    @Test
    fun buildReelSoundSummary_handlesAttachedAndOriginalAudio() {
        val withTrack = Reel(
            id = "r1",
            attachedTrackId = "t1",
            attachedTrackTitle = "Midnight Echo",
            attachedTrackArtist = "DJ Pulse",
            attachedTrackStreamUrl = "https://example.com/t1.mp3"
        )
        val summary = PaginationLogic.buildReelSoundSummary(withTrack)
        assertNotNull(summary)
        assertEquals("t1", summary?.trackId)
        assertFalse(summary?.originalAudio ?: true)

        val orig = Reel(id = "r2", originalAudio = true, audioLabel = "Studio Beat", authorName = "Aryan")
        val origSummary = PaginationLogic.buildReelSoundSummary(orig)
        assertNotNull(origSummary)
        assertTrue(origSummary?.originalAudio == true)

        assertNull(PaginationLogic.buildReelSoundSummary(Reel(id = "r3")))
    }

    @Test
    fun groupCommentsByThread_groupsRepliesUnderParent() {
        val c1 = Comment(id = "c1", authorName = "Alice", text = "Fire!", createdAt = Timestamp(Date(1000)))
        val r1 = Comment(id = "r1", authorName = "Bob", text = "Facts", parentCommentId = "c1", createdAt = Timestamp(Date(2000)))
        val orphan = Comment(id = "r2", authorName = "Carol", text = "Orphan", parentCommentId = "deleted", createdAt = Timestamp(Date(3000)))

        val threads = PaginationLogic.groupCommentsByThread(listOf(c1, r1, orphan))
        assertEquals(2, threads.size)
        assertEquals("c1", threads[0].first.id)
        assertEquals(listOf("r1"), threads[0].second.map { it.id })
        assertEquals("r2", threads[1].first.id)
    }

    @Test
    fun messageForwarding_blocksDeletedVoiceAndNonMemberTargets() {
        assertTrue(PaginationLogic.isForwardableMessage(ChatMessage(id = "m1", messageType = "TEXT", text = "Hello")))
        assertFalse(PaginationLogic.isForwardableMessage(ChatMessage(id = "m2", messageType = "TEXT", text = "Hi", deleted = true)))
        assertFalse(PaginationLogic.isForwardableMessage(ChatMessage(id = "m3", messageType = "VOICE", mediaUrl = "https://x.m4a")))

        val memberConv = Conversation(id = "c1", memberUids = listOf("me", "bob"), requestStatus = "ACCEPTED")
        val declinedConv = Conversation(id = "c2", memberUids = listOf("me", "bob"), requestStatus = "DECLINED")
        val outsiderConv = Conversation(id = "c3", memberUids = listOf("bob", "carol"), requestStatus = "ACCEPTED")

        assertTrue(PaginationLogic.canForwardToConversation("me", memberConv))
        assertFalse(PaginationLogic.canForwardToConversation("me", declinedConv))
        assertFalse(PaginationLogic.canForwardToConversation("me", outsiderConv))
    }
}
