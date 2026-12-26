package com.example

import com.example.data.model.NotificationItem
import com.example.data.model.Story
import com.example.util.NotificationDestination
import com.example.util.ReelNotificationPolicy
import com.example.util.SingleActiveVideoState
import com.example.util.SingleActiveVoiceNoteState
import com.example.util.StoryViewerDeck
import com.example.util.resolveNotificationDestination
import com.example.util.toggleSafetyUidList
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase22SocialExperienceTest {

    @Test
    fun singleActiveVideo_switchesExclusivelyAndReleasesOffscreen() {
        var state = SingleActiveVideoState()
        assertNull(state.activePostId)
        assertTrue(state.isMuted)

        state = state.activate("post_1")
        assertEquals("post_1", state.activePostId)
        assertTrue(state.isPlaying)
        assertTrue(state.isBuffering)

        // Toggle same post pauses it
        state = state.activate("post_1")
        assertEquals("post_1", state.activePostId)
        assertFalse(state.isPlaying)

        // Unmuting preserves state across switching to another video
        state = state.toggleMute()
        assertFalse(state.isMuted)
        state = state.activate("post_2")
        assertEquals("post_2", state.activePostId)
        assertTrue(state.isPlaying)
        assertFalse(state.isMuted)

        // Offscreen scroll releases active player cleanly
        state = state.releaseIfNotVisible(setOf("post_3", "post_4"))
        assertNull(state.activePostId)
        assertFalse(state.isPlaying)

        // Error stops playback and surfaces message
        state = state.activate("post_2").onError("Network error")
        assertFalse(state.isPlaying)
        assertEquals("Network error", state.errorMessage)
    }

    @Test
    fun singleActiveVoiceNote_stopsPreviousAndTracksProgress() {
        var state = SingleActiveVoiceNoteState()
        state = state.toggle("msg_1", knownDurationMs = 10_000L)
        assertEquals("msg_1", state.activeMessageId)
        assertTrue(state.isPlaying)

        state = state.onProgress(5_000L, 10_000L)
        assertEquals(0.5f, state.progress, 0.001f)

        // Starting another voice note replaces previous one and resets position
        state = state.toggle("msg_2", knownDurationMs = 8_000L)
        assertEquals("msg_2", state.activeMessageId)
        assertEquals(0L, state.positionMs)
        assertEquals(0f, state.progress, 0.001f)
        assertTrue(state.isPlaying)

        // Toggling same voice note pauses it
        state = state.toggle("msg_2")
        assertFalse(state.isPlaying)

        // Completion resets progress
        state = state.onProgress(8_000L, 8_000L).onCompleted()
        assertFalse(state.isPlaying)
        assertEquals(0L, state.positionMs)
    }

    @Test
    fun storyViewerDeck_filtersExpiredGroupsByAuthorAndNavigates() {
        val now = 100_000L
        val stories = listOf(
            Story(id = "s_expired", authorId = "alice", authorName = "Alice", expiresAtMs = now - 1000L, createdAt = Timestamp(10, 0)),
            Story(id = "s_a1", authorId = "alice", authorName = "Alice", expiresAtMs = now + 10_000L, createdAt = Timestamp(20, 0)),
            Story(id = "s_a2", authorId = "alice", authorName = "Alice", expiresAtMs = now + 20_000L, createdAt = Timestamp(30, 0)),
            Story(id = "s_b1", authorId = "bob", authorName = "Bob", expiresAtMs = now + 20_000L, createdAt = Timestamp(40, 0)),
            Story(id = "s_me_exp", authorId = "me", authorName = "Me", expiresAtMs = now - 5_000L, createdAt = Timestamp(50, 0))
        )

        var deck = StoryViewerDeck.build(stories, initialStoryId = "s_a1", currentUid = "me", nowMs = now)
        assertEquals(3, deck.groups.size)
        // Alice's expired story is excluded for non-owner, while owner's own expired story stays visible
        assertEquals(listOf("s_a1", "s_a2"), deck.groups[0].stories.map { it.id })
        assertEquals("s_a1", deck.currentStory?.id)

        // Next within author
        deck = deck.next()!!
        assertEquals("s_a2", deck.currentStory?.id)

        // Next across author
        deck = deck.next()!!
        assertEquals("s_b1", deck.currentStory?.id)

        // Previous back across author goes to previous author's last story
        deck = deck.previous()
        assertEquals("s_a2", deck.currentStory?.id)

        // Jump directly to last author and verify next() signals dismissal (null)
        deck = deck.goToAuthor(2)
        assertEquals("s_me_exp", deck.currentStory?.id)
        assertTrue(deck.isLastStoryOverall)
        assertNull(deck.next())
    }

    @Test
    fun resolveNotificationDestination_routesValidTargetsAndHandlesDeletedContent() {
        val postIds = setOf("p1")
        val reelIds = setOf("r1")
        val storyIds = setOf("st1")
        val profileIds = setOf("u2")
        val convIds = setOf("dm_1")

        assertEquals(
            NotificationDestination.PostDetail("p1"),
            resolveNotificationDestination(
                NotificationItem(type = "LIKE", refId = "p1", message = "Sam liked your post"),
                postIds, reelIds, storyIds, profileIds, convIds
            )
        )
        assertEquals(
            NotificationDestination.ReelDetail("r1"),
            resolveNotificationDestination(
                NotificationItem(type = "COMMENT", refId = "r1", message = "Sam commented on your Reel"),
                postIds, reelIds, storyIds, profileIds, convIds
            )
        )
        assertTrue(
            resolveNotificationDestination(
                NotificationItem(type = "LIKE", refId = "deleted_post", message = "Sam liked your post"),
                postIds, reelIds, storyIds, profileIds, convIds
            ) is NotificationDestination.Unavailable
        )
        assertEquals(
            NotificationDestination.StoryDetail("st1"),
            resolveNotificationDestination(
                NotificationItem(type = "STORY", refId = "st1"),
                postIds, reelIds, storyIds, profileIds, convIds
            )
        )
        assertTrue(
            resolveNotificationDestination(
                NotificationItem(type = "STORY", refId = "expired_st"),
                postIds, reelIds, storyIds, profileIds, convIds
            ) is NotificationDestination.Unavailable
        )
        assertEquals(
            NotificationDestination.UserProfile("u2"),
            resolveNotificationDestination(
                NotificationItem(type = "FOLLOW", senderId = "u2"),
                postIds, reelIds, storyIds, profileIds, convIds
            )
        )
        assertEquals(
            NotificationDestination.FollowRequests,
            resolveNotificationDestination(
                NotificationItem(type = "REQUEST", senderId = "u2"),
                postIds, reelIds, storyIds, profileIds, convIds
            )
        )
        assertEquals(
            NotificationDestination.ConversationThread("dm_1"),
            resolveNotificationDestination(
                NotificationItem(type = "MESSAGE", refId = "dm_1"),
                postIds, reelIds, storyIds, profileIds, convIds
            )
        )
        assertEquals(
            NotificationDestination.PlaylistDetail("pl_9"),
            resolveNotificationDestination(
                NotificationItem(type = "PLAYLIST", refId = "pl_9"),
                postIds, reelIds, storyIds, profileIds, convIds
            )
        )
    }

    @Test
    fun reelNotificationPolicy_preventsSelfBlockedDuplicatesAndPrivateLeaks() {
        assertFalse(ReelNotificationPolicy.shouldNotify("u1", "u1"))
        assertFalse(ReelNotificationPolicy.shouldNotify("u1", "u2", blockedUids = setOf("u2")))
        assertFalse(ReelNotificationPolicy.shouldNotify("u1", "u2", blockedUids = setOf("u1")))
        assertTrue(ReelNotificationPolicy.shouldNotify("u1", "u2", blockedUids = setOf("u3")))

        // Deterministic ID guarantees deduplication across repeated like/unlike cycles
        val id1 = ReelNotificationPolicy.likeNotificationId("reel-abc", "user_1")
        val id2 = ReelNotificationPolicy.likeNotificationId("reel-abc", "user_1")
        val id3 = ReelNotificationPolicy.likeNotificationId("reel-abc", "user_2")
        assertEquals(id1, id2)
        assertNotEquals(id1, id3)

        // Private Reel notification omits comment preview text
        val privateMsg = ReelNotificationPolicy.commentMessage("Alex", isPrivateReel = true, commentPreview = "secret details")
        assertFalse(privateMsg.contains("secret details"))
        assertEquals("Alex commented on your Reel", privateMsg)

        // Public Reel notification includes trimmed preview text
        val publicMsg = ReelNotificationPolicy.commentMessage("Alex", isPrivateReel = false, commentPreview = "Fire track!")
        assertEquals("Alex commented on your Reel: Fire track!", publicMsg)
    }

    @Test
    fun toggleSafetyUidList_restrictsAndUnrestrictsWithoutSelf() {
        assertEquals(listOf("u2"), toggleSafetyUidList(emptyList(), "u2", "me"))
        assertEquals(emptyList<String>(), toggleSafetyUidList(listOf("u2"), "u2", "me"))
        assertEquals(listOf("u2"), toggleSafetyUidList(listOf("u2"), "me", "me"))
        assertEquals(listOf("u2"), toggleSafetyUidList(listOf("u2", "u2", ""), "", "me"))
    }
}
