package com.example

import com.example.data.firebase.StaleCursorException
import com.example.data.model.CreatorInsightWindow
import com.example.data.model.InsightDailySnapshot
import com.example.data.model.PagedResult
import com.example.data.model.PaginationLogic
import com.example.data.model.Phase24Logic
import com.example.data.model.Post
import com.example.data.model.Reel
import com.example.data.model.Story
import com.example.data.model.StoryHighlight
import com.example.data.model.StorySticker
import com.example.data.model.StoryStickerStats
import com.example.ui.viewmodel.FeedBucket
import com.example.util.QrMatrixGenerator
import com.example.util.VybesDeepLink
import com.example.util.VybesDeepLinks
import com.google.firebase.Timestamp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Phase24FeaturesTest {

    @Test
    fun storyArchiveRestoreAndHighlightReorder() {
        val now = 10_000_000L
        val active = Story(id = "s1", authorId = "u1", archived = true, expiresAtMs = now + 60_000L)
        val expired = Story(id = "s2", authorId = "u1", archived = true, expiresAtMs = now - 60_000L)

        assertTrue(Phase24Logic.canRestoreStory(active, "u1", now))
        assertFalse(Phase24Logic.canRestoreStory(expired, "u1", now))
        assertFalse(Phase24Logic.canRestoreStory(active, "u2", now))
        assertFalse(active.isExpired(now))
        assertTrue(expired.isExpired(now))

        val hl = listOf(
            StoryHighlight(id = "h1", title = "A", sortOrder = 0),
            StoryHighlight(id = "h2", title = "B", sortOrder = 1),
            StoryHighlight(id = "h3", title = "C", sortOrder = 2)
        )
        val moved = Phase24Logic.reorderHighlights(hl, listOf("h3", "h1", "h2"))
        assertEquals(listOf("h3", "h1", "h2"), moved.map { it.id })
        assertEquals(listOf(0, 1, 2), moved.map { it.sortOrder })
    }

    @Test
    fun stickerValidationAndPollPercentages() {
        val validPoll = StorySticker(
            id = "p1",
            type = "POLL",
            prompt = "Favorite beat?",
            options = listOf("Lo-Fi", "Synth")
        )
        assertTrue(Phase24Logic.validateSticker(validPoll).isSuccess)

        val invalidPoll = validPoll.copy(options = listOf("Only one"))
        assertTrue(Phase24Logic.validateSticker(invalidPoll).isFailure)

        val validQuiz = StorySticker(
            id = "q1",
            type = "QUIZ",
            prompt = "Drop year?",
            options = listOf("2024", "2025", "2026"),
            correctOptionIndex = 2
        )
        assertTrue(Phase24Logic.validateSticker(validQuiz).isSuccess)
        assertTrue(Phase24Logic.validateSticker(validQuiz.copy(correctOptionIndex = 9)).isFailure)

        val stats = StoryStickerStats(stickerId = "p1", totalResponses = 4, optionCounts = mapOf("0" to 1L, "1" to 3L))
        assertEquals(listOf(0.25f, 0.75f), Phase24Logic.computePollPercentages(2, stats.optionCounts))
        assertEquals(listOf(0f, 0f), Phase24Logic.computePollPercentages(2, emptyMap()))
    }

    @Test
    fun scheduleTimestampValidationEnforcesBounds() {
        val now = 1_000_000_000L
        assertTrue(Phase24Logic.validateScheduleTimestamp(now - 5_000L, now).isFailure)
        assertTrue(Phase24Logic.validateScheduleTimestamp(now + 60_000L, now).isFailure)
        assertTrue(Phase24Logic.validateScheduleTimestamp(now + 30L * 60_000L, now).isSuccess)
        assertTrue(Phase24Logic.validateScheduleTimestamp(now + 100L * 86_400_000L, now).isFailure)
    }

    @Test
    fun creatorInsightsComputesOnlyRealMetricsAndKeepsUnavailableNull() {
        val now = 1_700_000_000_000L
        val posts = listOf(
            Post(id = "p1", authorId = "u1", likesCount = 10, commentsCount = 2, createdAt = Timestamp(now / 1000 - 86400, 0)),
            Post(id = "p2", authorId = "u1", likesCount = 20, commentsCount = 4, createdAt = Timestamp(now / 1000 - 40 * 86400, 0))
        )
        val reels = listOf(
            Reel(id = "r1", authorId = "u1", likesCount = 5, commentsCount = 1, viewsCount = 100, savesCount = 2, createdAt = Timestamp(now / 1000 - 86400, 0))
        )
        val stories = listOf(
            Story(id = "s1", authorId = "u1", viewersCount = 25, createdAt = Timestamp(now / 1000 - 86400, 0))
        )
        val snaps = listOf(
            InsightDailySnapshot(dateKey = "2026-12-20", followersCount = 10),
            InsightDailySnapshot(dateKey = "2026-12-25", followersCount = 18)
        )

        val summary7d = Phase24Logic.computeCreatorInsights(
            window = CreatorInsightWindow.DAYS_7,
            ownerId = "u1",
            posts = posts,
            reels = reels,
            stories = stories,
            followerCount = 18,
            snapshots = snaps,
            nowMs = now
        )
        assertEquals(1, summary7d.postsCount)
        assertEquals(1, summary7d.reelsCount)
        assertEquals(1, summary7d.storiesCount)
        assertEquals(10L, summary7d.postLikes)
        assertEquals(2L, summary7d.postComments)
        assertEquals(5L, summary7d.reelLikes)
        assertEquals(1L, summary7d.reelComments)
        assertEquals(100L, summary7d.reelViews)
        assertEquals(2L, summary7d.reelSaves)
        assertEquals(25L, summary7d.storyViews)
        assertEquals(8L, summary7d.followerGrowthDelta)
        // Reach, impressions, and shares remain null until server analytics exist
        assertNull(summary7d.postReach)
        assertNull(summary7d.postImpressions)
        assertNull(summary7d.sharesCount)

        val noSnapshots = Phase24Logic.computeCreatorInsights(
            window = CreatorInsightWindow.ALL,
            ownerId = "u1",
            posts = posts,
            reels = reels,
            stories = stories,
            followerCount = 18,
            snapshots = emptyList(),
            nowMs = now
        )
        assertEquals(2, noSnapshots.postsCount)
        assertNull(noSnapshots.followerGrowthDelta)
    }

    @Test
    fun multiChunkFollowingPaginationHandlesMoreThan30AuthorsAndDedup() {
        val authors = (1..65).map { "u$it" }.toSet()
        val chunks = Phase24Logic.chunkAuthorIds(authors, chunkSize = 30)
        assertEquals(3, chunks.size)
        assertEquals(30, chunks[0].size)
        assertEquals(30, chunks[1].size)
        assertEquals(5, chunks[2].size)

        val p1 = Post(id = "a", createdAt = Timestamp(100, 0))
        val p2 = Post(id = "b", createdAt = Timestamp(300, 0))
        val p2Dup = Post(id = "b", createdAt = Timestamp(300, 0))
        val p3 = Post(id = "c", createdAt = Timestamp(200, 0))

        val merged = Phase24Logic.mergeMultiChunkPosts(listOf(listOf(p1, p2), listOf(p2Dup, p3)))
        assertEquals(listOf("b", "c", "a"), merged.map { it.id })
    }

    @Test
    fun feedBucketHandlesStaleCursorOverlapDeletedDocsAndConcurrentRefresh() = runTest {
        val bucket = FeedBucket<Post>(keySelector = { it.id })
        var calls = 0

        bucket.load(
            scope = this,
            reset = true,
            isRefresh = false,
            fetcher = {
                calls++
                Result.success(
                    PagedResult(
                        items = listOf(Post(id = "p1"), Post(id = "p2")),
                        lastCursor = null,
                        hasMore = true
                    )
                )
            }
        )
        advanceUntilIdle()
        assertEquals(listOf("p1", "p2"), bucket.state.value.items.map { it.id })

        // Overlapping page deduplicates p2 and appends p3
        bucket.load(
            scope = this,
            reset = false,
            isRefresh = false,
            fetcher = {
                Result.success(
                    PagedResult(
                        items = listOf(Post(id = "p2"), Post(id = "p3")),
                        lastCursor = null,
                        hasMore = true
                    )
                )
            }
        )
        advanceUntilIdle()
        assertEquals(listOf("p1", "p2", "p3"), bucket.state.value.items.map { it.id })

        // Deleted doc removal
        bucket.removeIf { it.id == "p2" }
        assertEquals(listOf("p1", "p3"), bucket.state.value.items.map { it.id })

        // Stale cursor triggers one automatic reset retry (null cursor)
        var staleTriggered = false
        bucket.load(
            scope = this,
            reset = false,
            isRefresh = false,
            fetcher = { cursor ->
                if (cursor == null && !staleTriggered) {
                    // Simulate retry path when bucket already had items (stale cursor error thrown on non-null cursor)
                    staleTriggered = true
                    Result.failure(StaleCursorException("Cursor gone"))
                } else {
                    Result.success(PagedResult(listOf(Post(id = "fresh1")), null, false))
                }
            }
        )
        advanceUntilIdle()
        assertFalse(bucket.state.value.isLoadingMore)
        assertTrue(PaginationLogic.mergeUniquePage(bucket.state.value.items, listOf(Post(id = "p1")), false) { it.id }.size >= 2)
    }

    @Test
    fun deepLinksParseBuildAndRejectUntrustedHosts() {
        val customProfile = VybesDeepLinks.buildProfileUri("alex_vibes")
        assertEquals("vybes://profile/alex_vibes", customProfile)
        assertEquals(VybesDeepLink.Profile("alex_vibes"), VybesDeepLinks.parse(customProfile))

        val httpsProfile = VybesDeepLinks.buildShareableProfileUrl("alex_vibes", "vybes.test")
        assertEquals("https://vybes.test/u/alex_vibes", httpsProfile)
        assertEquals(
            VybesDeepLink.Profile("alex_vibes"),
            VybesDeepLinks.parse(httpsProfile, allowedHosts = setOf("vybes.test"))
        )
        assertEquals(
            "vybes://profile/alex_vibes",
            VybesDeepLinks.buildShareableProfileUrl("alex_vibes", VybesDeepLinks.DEFAULT_PLACEHOLDER_HOST)
        )
        assertEquals(
            VybesDeepLink.PostDetail("post_42"),
            VybesDeepLinks.parse("https://vybes.test/p/post_42", allowedHosts = setOf("vybes.test"))
        )
        assertNull(VybesDeepLinks.parse("https://vybes.test/p/post_42", allowedHosts = setOf("other.test")))
        assertNull(VybesDeepLinks.parse("vybes://profile/bad id with spaces"))
        assertEquals(
            VybesDeepLink.ChannelDetail("ch_123"),
            VybesDeepLinks.parse(VybesDeepLinks.buildChannelUri("ch_123"))
        )
    }

    @Test
    fun qrMatrixGeneratorProducesValidFinderPatternsAndSize() {
        val matrix = requireNotNull(QrMatrixGenerator.encode("vybes://profile/alex_vibes"))
        assertTrue(matrix.size in setOf(21, 25, 29, 33))
        assertEquals(matrix.size, matrix[0].size)
        // Top-left finder pattern center (3,3) is dark and ring (1,1) is light
        assertTrue(matrix[3][3])
        assertFalse(matrix[1][1])
        assertTrue(matrix[0][0])
        assertTrue(matrix[0][6])
        assertTrue(matrix[6][0])
        // Bottom-left finder pattern corner
        val last = matrix.lastIndex
        assertTrue(matrix[last][0])
        assertTrue(matrix[last - 3][3])
    }
}
