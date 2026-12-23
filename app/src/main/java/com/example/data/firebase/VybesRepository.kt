package com.example.data.firebase

import com.example.data.model.ChatMessage
import com.example.data.model.Comment
import com.example.data.model.Conversation
import com.example.data.model.FollowEdge
import com.example.data.model.NotificationItem
import com.example.data.model.Playlist
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.SavedPost
import com.example.data.model.SavedTrack
import com.example.data.model.Story
import com.example.data.model.UserPrivate
import com.example.data.model.VybesTrack
import com.example.util.MediaUtils
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class VybesRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val estimate = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE

    fun firestoreInstance(): FirebaseFirestore = db

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun <T> Flow<T>.logFirestoreErrors(op: OperationType, path: String, uid: String): Flow<T> =
        this.catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val toLog = fsError ?: (error as? Exception)
            if (toLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(toLog, op, path)
            }
            throw error
        }

    // --- Profile Bootstrap, Atomic Username Registry & Settings ---
    suspend fun checkProfileCompleted(uid: String): Result<Boolean> = try {
        val publicSnap = db.collection("public_profiles").document(uid).get().await()
        if (publicSnap.exists()) {
            Result.success(true)
        } else {
            Result.success(false)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.GET, "public_profiles/$uid")
        Result.failure(e)
    }

    suspend fun checkUsernameAvailable(rawUsername: String): Result<Boolean> {
        val normalized = AccountValidation.validateUsernameFormat(rawUsername)
            .getOrElse { return Result.failure(it) }
        return try {
            val snap = db.collection("usernames").document(normalized).get().await()
            val myUid = auth.currentUser?.uid
            val available = !snap.exists() || (myUid != null && snap.getString("userId") == myUid)
            Result.success(available)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun completeRegistrationTransaction(
        displayName: String,
        rawUsername: String,
        dateOfBirth: String,
        bio: String = "",
        avatarUrl: String = ""
    ): Result<Unit> = runMutation(OperationType.WRITE, "users") { uid ->
        val user = auth.currentUser ?: error("Not signed in")
        val normalizedUsername = AccountValidation.validateUsernameFormat(rawUsername).getOrThrow()
        val age = AccountValidation.validateDateOfBirth(dateOfBirth).getOrThrow()
        val safeName = displayName.trim().take(80).ifBlank { normalizedUsername }
        val safeBio = bio.trim().take(250).ifBlank { "Living on VYBES." }
        val safeAvatar = avatarUrl.ifBlank { user.photoUrl?.toString().orEmpty() }.take(200000)
        val safeEmail = (user.email ?: "").take(254)

        val usernameRef = db.collection("usernames").document(normalizedUsername)
        val privateRef = db.collection("users").document(uid)
        val publicRef = db.collection("public_profiles").document(uid)

        db.runTransaction { tx ->
            val usernameSnap = tx.get(usernameRef)
            if (usernameSnap.exists() && usernameSnap.getString("userId") != uid) {
                throw IllegalStateException("That username is already taken. Please choose another.")
            }

            val existingPrivate = tx.get(privateRef)
            val existingPublic = tx.get(publicRef)

            if (!usernameSnap.exists()) {
                tx.set(
                    usernameRef,
                    mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            if (existingPrivate.exists()) {
                tx.update(
                    privateRef,
                    mapOf(
                        "email" to safeEmail,
                        "dateOfBirth" to dateOfBirth.trim(),
                        "age" to age,
                        "profileCompleted" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                tx.set(
                    privateRef,
                    mapOf(
                        "userId" to uid,
                        "email" to safeEmail,
                        "dateOfBirth" to dateOfBirth.trim(),
                        "age" to age,
                        "profileCompleted" to true,
                        "privateAccount" to false,
                        "showMusicActivity" to true,
                        "notifyLikes" to true,
                        "notifyComments" to true,
                        "notifyMessages" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            if (existingPublic.exists()) {
                val oldUsername = existingPublic.getString("username")?.lowercase()?.trim()
                if (!oldUsername.isNullOrBlank() && oldUsername != normalizedUsername) {
                    val oldRef = db.collection("usernames").document(oldUsername)
                    val oldSnap = tx.get(oldRef)
                    if (oldSnap.exists() && oldSnap.getString("userId") == uid) {
                        tx.delete(oldRef)
                    }
                }
                tx.update(
                    publicRef,
                    mapOf(
                        "displayName" to safeName,
                        "username" to normalizedUsername,
                        "bio" to safeBio,
                        "avatarUrl" to safeAvatar,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                tx.set(
                    publicRef,
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "username" to normalizedUsername,
                        "bio" to safeBio,
                        "avatarUrl" to safeAvatar,
                        "followersCount" to 0L,
                        "followingCount" to 0L,
                        "postsCount" to 0L,
                        "showMusicActivity" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            null
        }.await()
    }

    fun observePrivateUser(uid: String): Flow<UserPrivate?> =
        db.collection("users").document(uid)
            .snapshots()
            .map { it.toObject(UserPrivate::class.java, estimate) }
            .logFirestoreErrors(OperationType.GET, "users/$uid", uid)

    fun observePublicProfile(uid: String): Flow<PublicProfile?> =
        db.collection("public_profiles").document(uid)
            .snapshots()
            .map { it.toObject(PublicProfile::class.java, estimate) }
            .logFirestoreErrors(OperationType.GET, "public_profiles/$uid", uid)

    fun observeAllPublicProfiles(uid: String): Flow<List<PublicProfile>> =
        db.collection("public_profiles")
            .limit(80)
            .snapshots()
            .map { snap -> snap.toObjects(PublicProfile::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "public_profiles", uid)

    suspend fun updatePublicProfile(
        displayName: String,
        username: String,
        bio: String,
        avatarUrl: String?
    ): Result<Unit> = runMutation(OperationType.UPDATE, "public_profiles") { uid ->
        val safeName = displayName.trim().take(80).ifBlank { error("Display name cannot be empty") }
        val safeUsername = AccountValidation.validateUsernameFormat(username).getOrThrow()
        val publicRef = db.collection("public_profiles").document(uid)
        val newUsernameRef = db.collection("usernames").document(safeUsername)

        db.runTransaction { tx ->
            val currentPublic = tx.get(publicRef)
            val oldUsername = currentPublic.getString("username")?.trim()?.lowercase().orEmpty()

            if (oldUsername != safeUsername) {
                val targetSnap = tx.get(newUsernameRef)
                if (targetSnap.exists() && targetSnap.getString("userId") != uid) {
                    throw IllegalStateException("That username is already taken. Please choose another.")
                }
                if (!targetSnap.exists()) {
                    tx.set(
                        newUsernameRef,
                        mapOf(
                            "userId" to uid,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                if (oldUsername.isNotBlank()) {
                    val oldRef = db.collection("usernames").document(oldUsername)
                    val oldSnap = tx.get(oldRef)
                    if (oldSnap.exists() && oldSnap.getString("userId") == uid) {
                        tx.delete(oldRef)
                    }
                }
            }

            val updates = mutableMapOf<String, Any>(
                "displayName" to safeName,
                "username" to safeUsername,
                "bio" to bio.trim().take(250),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (avatarUrl != null) {
                updates["avatarUrl"] = avatarUrl.take(200000)
            }
            tx.update(publicRef, updates)
            null
        }.await()
    }

    suspend fun updatePrivacySettings(
        privateAccount: Boolean,
        showMusicActivity: Boolean,
        notifyLikes: Boolean,
        notifyComments: Boolean,
        notifyMessages: Boolean
    ): Result<Unit> = runMutation(OperationType.UPDATE, "users") { uid ->
        db.collection("users").document(uid).update(
            mapOf(
                "privateAccount" to privateAccount,
                "showMusicActivity" to showMusicActivity,
                "notifyLikes" to notifyLikes,
                "notifyComments" to notifyComments,
                "notifyMessages" to notifyMessages,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        val profileUpdates = mutableMapOf<String, Any>(
            "showMusicActivity" to showMusicActivity,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!showMusicActivity) {
            profileUpdates["nowPlayingTrackId"] = ""
            profileUpdates["nowPlayingTitle"] = ""
            profileUpdates["nowPlayingArtist"] = ""
            profileUpdates["nowPlayingArtUrl"] = ""
            profileUpdates["nowPlayingStreamUrl"] = ""
        }
        db.collection("public_profiles").document(uid).update(profileUpdates).await()
    }

    suspend fun updateNowPlayingStatus(track: VybesTrack?, showMusicActivity: Boolean): Result<Unit> =
        runMutation(OperationType.UPDATE, "public_profiles") { uid ->
            if (!showMusicActivity) return@runMutation
            val updates = mapOf(
                "nowPlayingTrackId" to (track?.trackId.orEmpty()).take(160),
                "nowPlayingTitle" to (track?.title.orEmpty()).take(200),
                "nowPlayingArtist" to (track?.artist.orEmpty()).take(160),
                "nowPlayingArtUrl" to (track?.artworkUrl.orEmpty()).take(2000),
                "nowPlayingStreamUrl" to (track?.remoteStreamUrl.orEmpty()).take(2000),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("public_profiles").document(uid).update(updates).await()
        }

    // --- Follows ---
    fun observeMyFollows(uid: String): Flow<List<FollowEdge>> =
        db.collection("follows")
            .whereEqualTo("followerId", uid)
            .snapshots()
            .map { snap -> snap.toObjects(FollowEdge::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "follows", uid)

    suspend fun toggleFollow(targetUserId: String, myProfile: PublicProfile, currentlyFollowing: Boolean): Result<Unit> =
        runMutation(OperationType.WRITE, "follows") { uid ->
            require(targetUserId.isNotBlank() && targetUserId != uid) { "Cannot follow yourself" }
            val followId = "${uid}_$targetUserId"
            val edgeRef = db.collection("follows").document(followId)
            val targetRef = db.collection("public_profiles").document(targetUserId)
            val meRef = db.collection("public_profiles").document(uid)
            if (currentlyFollowing) {
                edgeRef.delete().await()
                runCatching { targetRef.update(mapOf("followersCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())).await() }
                runCatching { meRef.update(mapOf("followingCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())).await() }
            } else {
                edgeRef.set(
                    mapOf(
                        "followerId" to uid,
                        "targetId" to targetUserId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                runCatching { targetRef.update(mapOf("followersCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())).await() }
                runCatching { meRef.update(mapOf("followingCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())).await() }
                sendNotification(
                    targetUserId = targetUserId,
                    senderName = myProfile.displayName.ifBlank { "Someone" },
                    senderAvatarUrl = myProfile.avatarUrl,
                    type = "FOLLOW",
                    message = "${myProfile.displayName.ifBlank { "Someone" }} started following you",
                    refId = uid
                )
            }
        }

    // --- Posts ---
    fun observePosts(uid: String): Flow<List<Post>> =
        db.collection("posts")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(60)
            .snapshots()
            .map { snap -> snap.toObjects(Post::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "posts", uid)

    suspend fun createPost(
        profile: PublicProfile,
        mediaUrl: String,
        mediaType: String,
        caption: String,
        hashtags: List<String>,
        attachedTrack: VybesTrack?
    ): Result<String> = runMutationValue(OperationType.CREATE, "posts") { uid ->
        require(mediaUrl.isNotBlank()) { "Please pick a photo or enter a media URL" }
        val docRef = db.collection("posts").document()
        val payload = buildMediaPostPayload(uid, profile, mediaUrl, mediaType, caption, hashtags, attachedTrack)
        docRef.set(payload).await()
        runCatching {
            db.collection("public_profiles").document(uid).update(
                mapOf("postsCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }
        docRef.id
    }

    suspend fun deletePost(postId: String): Result<Unit> = runMutation(OperationType.DELETE, "posts/$postId") { uid ->
        db.collection("posts").document(postId).delete().await()
        runCatching {
            db.collection("public_profiles").document(uid).update(
                mapOf("postsCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }
    }

    suspend fun togglePostLike(post: Post, myProfile: PublicProfile, currentlyLiked: Boolean): Result<Unit> =
        runMutation(OperationType.WRITE, "posts/${post.id}/likes") { uid ->
            val likeRef = db.collection("posts").document(post.id).collection("likes").document(uid)
            val postRef = db.collection("posts").document(post.id)
            if (currentlyLiked) {
                likeRef.delete().await()
                if (post.likesCount > 0L) {
                    postRef.update(mapOf("likesCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())).await()
                }
            } else {
                likeRef.set(mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp())).await()
                postRef.update(mapOf("likesCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())).await()
                if (post.authorId != uid) {
                    sendNotification(
                        targetUserId = post.authorId,
                        senderName = myProfile.displayName.ifBlank { "Someone" },
                        senderAvatarUrl = myProfile.avatarUrl,
                        type = "LIKE",
                        message = "${myProfile.displayName.ifBlank { "Someone" }} liked your post",
                        refId = post.id
                    )
                }
            }
        }

    fun observePostLikedByMe(postId: String, uid: String): Flow<Boolean> =
        db.collection("posts").document(postId).collection("likes").document(uid)
            .snapshots()
            .map { it.exists() }
            .logFirestoreErrors(OperationType.GET, "posts/$postId/likes/$uid", uid)

    fun observePostComments(postId: String, uid: String): Flow<List<Comment>> =
        db.collection("posts").document(postId).collection("comments")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .snapshots()
            .map { snap -> snap.toObjects(Comment::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "posts/$postId/comments", uid)

    suspend fun addPostComment(post: Post, myProfile: PublicProfile, text: String): Result<Unit> =
        runMutation(OperationType.CREATE, "posts/${post.id}/comments") { uid ->
            val trimmed = text.trim().take(1000)
            require(trimmed.isNotEmpty()) { "Comment cannot be empty" }
            val ref = db.collection("posts").document(post.id).collection("comments").document()
            ref.set(
                mapOf(
                    "authorId" to uid,
                    "authorName" to myProfile.displayName.ifBlank { "VYBES User" }.take(80),
                    "authorUsername" to myProfile.username.take(40),
                    "authorAvatarUrl" to myProfile.avatarUrl.take(200000),
                    "text" to trimmed,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            db.collection("posts").document(post.id).update(
                mapOf("commentsCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            if (post.authorId != uid) {
                sendNotification(
                    targetUserId = post.authorId,
                    senderName = myProfile.displayName.ifBlank { "Someone" },
                    senderAvatarUrl = myProfile.avatarUrl,
                    type = "COMMENT",
                    message = "${myProfile.displayName.ifBlank { "Someone" }} commented: ${trimmed.take(80)}",
                    refId = post.id
                )
            }
        }

    // --- Saved Posts ---
    fun observeSavedPosts(uid: String): Flow<List<SavedPost>> =
        db.collection("users").document(uid).collection("saved_posts")
            .snapshots()
            .map { snap -> snap.toObjects(SavedPost::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "users/$uid/saved_posts", uid)

    suspend fun toggleSavePost(postId: String, currentlySaved: Boolean): Result<Unit> =
        runMutation(OperationType.WRITE, "users/saved_posts/$postId") { uid ->
            val safeId = MediaUtils.sanitizeFirestoreId(postId)
            val ref = db.collection("users").document(uid).collection("saved_posts").document(safeId)
            if (currentlySaved) {
                ref.delete().await()
            } else {
                ref.set(mapOf("postId" to postId, "createdAt" to FieldValue.serverTimestamp())).await()
            }
        }

    // --- Stories ---
    fun observeActiveStories(uid: String): Flow<List<Story>> =
        db.collection("stories")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(40)
            .snapshots()
            .map { snap ->
                val now = System.currentTimeMillis()
                snap.toObjects(Story::class.java, estimate).filter { it.expiresAtMs > now }
            }
            .logFirestoreErrors(OperationType.LIST, "stories", uid)

    suspend fun createStory(
        profile: PublicProfile,
        mediaUrl: String,
        caption: String,
        attachedTrack: VybesTrack?
    ): Result<Unit> = runMutation(OperationType.CREATE, "stories") { uid ->
        require(mediaUrl.isNotBlank()) { "Please select an image for your story" }
        val payload = mutableMapOf<String, Any?>(
            "authorId" to uid,
            "authorName" to profile.displayName.ifBlank { "VYBES User" }.take(80),
            "authorAvatarUrl" to profile.avatarUrl.take(200000),
            "mediaUrl" to mediaUrl.take(250000),
            "caption" to caption.trim().take(400),
            "expiresAtMs" to (System.currentTimeMillis() + 24L * 60L * 60L * 1000L),
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (attachedTrack != null) {
            payload["attachedTrackId"] = attachedTrack.trackId.take(160)
            payload["attachedTrackTitle"] = attachedTrack.title.take(200)
            payload["attachedTrackArtist"] = attachedTrack.artist.take(160)
            payload["attachedTrackArtUrl"] = attachedTrack.artworkUrl.take(2000)
            payload["attachedTrackStreamUrl"] = attachedTrack.remoteStreamUrl.ifBlank { attachedTrack.streamUrl }.take(2000)
            payload["attachedTrackDurationMs"] = attachedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        db.collection("stories").document().set(payload.filterValues { it != null }).await()
    }

    // --- Reels ---
    fun observeReels(uid: String): Flow<List<Reel>> =
        db.collection("reels")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(40)
            .snapshots()
            .map { snap -> snap.toObjects(Reel::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "reels", uid)

    suspend fun createReel(
        profile: PublicProfile,
        mediaUrl: String,
        mediaType: String,
        caption: String,
        hashtags: List<String>,
        attachedTrack: VybesTrack?
    ): Result<String> = runMutationValue(OperationType.CREATE, "reels") { uid ->
        require(mediaUrl.isNotBlank()) { "Please select media for your Reel" }
        val docRef = db.collection("reels").document()
        val payload = buildMediaPostPayload(uid, profile, mediaUrl, mediaType, caption, hashtags, attachedTrack)
        docRef.set(payload).await()
        docRef.id
    }

    suspend fun toggleReelLike(reel: Reel, currentlyLiked: Boolean): Result<Unit> =
        runMutation(OperationType.WRITE, "reels/${reel.id}/likes") { uid ->
            val likeRef = db.collection("reels").document(reel.id).collection("likes").document(uid)
            val reelRef = db.collection("reels").document(reel.id)
            if (currentlyLiked) {
                likeRef.delete().await()
                if (reel.likesCount > 0L) {
                    reelRef.update(mapOf("likesCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())).await()
                }
            } else {
                likeRef.set(mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp())).await()
                reelRef.update(mapOf("likesCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())).await()
            }
        }

    fun observeReelLikedByMe(reelId: String, uid: String): Flow<Boolean> =
        db.collection("reels").document(reelId).collection("likes").document(uid)
            .snapshots()
            .map { it.exists() }
            .logFirestoreErrors(OperationType.GET, "reels/$reelId/likes/$uid", uid)

    fun observeReelComments(reelId: String, uid: String): Flow<List<Comment>> =
        db.collection("reels").document(reelId).collection("comments")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .snapshots()
            .map { snap -> snap.toObjects(Comment::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "reels/$reelId/comments", uid)

    suspend fun addReelComment(reel: Reel, myProfile: PublicProfile, text: String): Result<Unit> =
        runMutation(OperationType.CREATE, "reels/${reel.id}/comments") { uid ->
            val trimmed = text.trim().take(1000)
            require(trimmed.isNotEmpty()) { "Comment cannot be empty" }
            db.collection("reels").document(reel.id).collection("comments").document().set(
                mapOf(
                    "authorId" to uid,
                    "authorName" to myProfile.displayName.ifBlank { "VYBES User" }.take(80),
                    "authorUsername" to myProfile.username.take(40),
                    "authorAvatarUrl" to myProfile.avatarUrl.take(200000),
                    "text" to trimmed,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            db.collection("reels").document(reel.id).update(
                mapOf("commentsCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }

    // --- Music Library: Liked, Recently Played, Downloads ---
    fun observeLikedTracks(uid: String): Flow<List<SavedTrack>> =
        db.collection("users").document(uid).collection("liked_tracks")
            .snapshots()
            .map { snap ->
                snap.toObjects(SavedTrack::class.java, estimate)
                    .sortedByDescending { it.updatedAt ?: Timestamp(0, 0) }
            }
            .logFirestoreErrors(OperationType.LIST, "users/$uid/liked_tracks", uid)

    suspend fun toggleLikeTrack(track: VybesTrack, currentlyLiked: Boolean): Result<Unit> =
        runMutation(OperationType.WRITE, "users/liked_tracks") { uid ->
            val docId = MediaUtils.sanitizeFirestoreId(track.trackId)
            val ref = db.collection("users").document(uid).collection("liked_tracks").document(docId)
            if (currentlyLiked) {
                ref.delete().await()
            } else {
                val payload = track.toFirestoreMap().filterValues { it != null }.toMutableMap()
                payload["trackId"] = docId
                payload["createdAt"] = FieldValue.serverTimestamp()
                payload["updatedAt"] = FieldValue.serverTimestamp()
                ref.set(payload).await()
            }
        }

    fun observeRecentlyPlayed(uid: String): Flow<List<SavedTrack>> =
        db.collection("users").document(uid).collection("recently_played")
            .snapshots()
            .map { snap ->
                snap.toObjects(SavedTrack::class.java, estimate)
                    .sortedByDescending { it.updatedAt ?: Timestamp(0, 0) }
                    .take(30)
            }
            .logFirestoreErrors(OperationType.LIST, "users/$uid/recently_played", uid)

    suspend fun recordRecentlyPlayed(track: VybesTrack): Result<Unit> =
        runMutation(OperationType.WRITE, "users/recently_played") { uid ->
            if (track.trackId.isBlank() || track.remoteStreamUrl.isBlank() && track.streamUrl.isBlank()) return@runMutation
            val docId = MediaUtils.sanitizeFirestoreId(track.trackId)
            val ref = db.collection("users").document(uid).collection("recently_played").document(docId)
            val existing = ref.get().await()
            val payload = track.toFirestoreMap().filterValues { it != null }.toMutableMap()
            payload["trackId"] = docId
            payload["updatedAt"] = FieldValue.serverTimestamp()
            if (existing.exists()) {
                ref.update(payload).await()
            } else {
                payload["createdAt"] = FieldValue.serverTimestamp()
                ref.set(payload).await()
            }
        }

    fun observeDownloads(uid: String): Flow<List<SavedTrack>> =
        db.collection("users").document(uid).collection("downloads")
            .snapshots()
            .map { snap -> snap.toObjects(SavedTrack::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "users/$uid/downloads", uid)

    suspend fun saveDownloadMetadata(track: VybesTrack): Result<Unit> =
        runMutation(OperationType.WRITE, "users/downloads") { uid ->
            val docId = MediaUtils.sanitizeFirestoreId(track.trackId)
            val payload = track.toFirestoreMap().filterValues { it != null }.toMutableMap()
            payload["trackId"] = docId
            payload["createdAt"] = FieldValue.serverTimestamp()
            payload["updatedAt"] = FieldValue.serverTimestamp()
            db.collection("users").document(uid).collection("downloads").document(docId).set(payload).await()
        }

    suspend fun removeDownloadMetadata(trackId: String): Result<Unit> =
        runMutation(OperationType.DELETE, "users/downloads/$trackId") { uid ->
            val docId = MediaUtils.sanitizeFirestoreId(trackId)
            db.collection("users").document(uid).collection("downloads").document(docId).delete().await()
        }

    // --- Playlists (Personal & Collaborative) ---
    fun observeMyPlaylists(uid: String): Flow<List<Playlist>> =
        db.collection("playlists")
            .whereEqualTo("ownerId", uid)
            .snapshots()
            .map { snap -> snap.toObjects(Playlist::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "playlists", uid)

    fun observeCollabPlaylists(uid: String): Flow<List<Playlist>> =
        db.collection("playlists")
            .whereArrayContains("collaboratorUids", uid)
            .snapshots()
            .map { snap -> snap.toObjects(Playlist::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "playlists", uid)

    fun observePublicPlaylists(uid: String): Flow<List<Playlist>> =
        db.collection("playlists")
            .whereEqualTo("publicVisible", true)
            .limit(30)
            .snapshots()
            .map { snap -> snap.toObjects(Playlist::class.java, estimate) }
            .logFirestoreErrors(OperationType.LIST, "playlists", uid)

    suspend fun createPlaylist(
        ownerProfile: PublicProfile,
        title: String,
        description: String,
        collaborative: Boolean,
        publicVisible: Boolean,
        initialTrack: VybesTrack? = null
    ): Result<String> = runMutationValue(OperationType.CREATE, "playlists") { uid ->
        val safeTitle = title.trim().take(120)
        require(safeTitle.isNotEmpty()) { "Playlist title is required" }
        val tracks = if (initialTrack != null) listOf(initialTrack.toPlaylistEntryMap()) else emptyList()
        val ref = db.collection("playlists").document()
        ref.set(
            mapOf(
                "ownerId" to uid,
                "ownerName" to ownerProfile.displayName.ifBlank { "VYBES Creator" }.take(80),
                "title" to safeTitle,
                "description" to description.trim().take(500),
                "coverArtUrl" to (initialTrack?.artworkUrl.orEmpty()).take(2000),
                "collaborative" to collaborative,
                "publicVisible" to publicVisible,
                "collaboratorUids" to emptyList<String>(),
                "tracks" to tracks,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        ref.id
    }

    suspend fun updatePlaylistTracks(playlistId: String, tracks: List<VybesTrack>): Result<Unit> =
        runMutation(OperationType.UPDATE, "playlists/$playlistId") {
            val serialized = tracks.take(100).map { it.toPlaylistEntryMap() }
            db.collection("playlists").document(playlistId).update(
                mapOf(
                    "tracks" to serialized,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun updatePlaylistMeta(
        playlistId: String,
        title: String,
        description: String,
        collaborative: Boolean,
        publicVisible: Boolean,
        collaboratorUids: List<String>
    ): Result<Unit> = runMutation(OperationType.UPDATE, "playlists/$playlistId") {
        db.collection("playlists").document(playlistId).update(
            mapOf(
                "title" to title.trim().take(120),
                "description" to description.trim().take(500),
                "collaborative" to collaborative,
                "publicVisible" to publicVisible,
                "collaboratorUids" to collaboratorUids.distinct().take(50),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun deletePlaylist(playlistId: String): Result<Unit> =
        runMutation(OperationType.DELETE, "playlists/$playlistId") {
            db.collection("playlists").document(playlistId).delete().await()
        }

    // --- Direct Messages & Group Chats ---
    fun observeConversations(uid: String): Flow<List<Conversation>> =
        db.collection("conversations")
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { snap ->
                snap.toObjects(Conversation::class.java, estimate)
                    .sortedByDescending { it.updatedAt ?: Timestamp(0, 0) }
            }
            .logFirestoreErrors(OperationType.LIST, "conversations", uid)

    fun observeMessages(conversationId: String, uid: String): Flow<List<ChatMessage>> =
        db.collection("conversations").document(conversationId).collection("messages")
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { snap ->
                snap.toObjects(ChatMessage::class.java, estimate)
                    .sortedBy { it.createdAt ?: Timestamp(0, 0) }
            }
            .logFirestoreErrors(OperationType.LIST, "conversations/$conversationId/messages", uid)

    suspend fun createOrOpenDirectChat(myProfile: PublicProfile, otherProfile: PublicProfile): Result<String> =
        runMutationValue(OperationType.WRITE, "conversations") { uid ->
            val sortedIds = listOf(uid, otherProfile.userId).sorted()
            val convId = "dm_${sortedIds.joinToString("_")}"
            val ref = db.collection("conversations").document(convId)
            val snap = runCatching { ref.get().await() }.getOrNull()
            if (snap == null || !snap.exists()) {
                ref.set(
                    mapOf(
                        "memberUids" to sortedIds,
                        "memberNames" to mapOf(
                            uid to myProfile.displayName.ifBlank { "Me" },
                            otherProfile.userId to otherProfile.displayName.ifBlank { "VYBES User" }
                        ),
                        "memberAvatars" to mapOf(
                            uid to myProfile.avatarUrl,
                            otherProfile.userId to otherProfile.avatarUrl
                        ),
                        "groupChat" to false,
                        "groupName" to "",
                        "lastMessage" to "Started a conversation",
                        "lastMessageSenderId" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            convId
        }

    suspend fun createGroupChat(
        myProfile: PublicProfile,
        members: List<PublicProfile>,
        groupName: String
    ): Result<String> = runMutationValue(OperationType.CREATE, "conversations") { uid ->
        val safeName = groupName.trim().take(100)
        require(safeName.isNotEmpty()) { "Group name is required" }
        require(members.isNotEmpty()) { "Select at least one member" }
        val allMembers = (listOf(myProfile) + members).distinctBy { it.userId }.take(50)
        val memberUids = allMembers.map { it.userId }
        val ref = db.collection("conversations").document()
        ref.set(
            mapOf(
                "memberUids" to memberUids,
                "memberNames" to allMembers.associate { it.userId to it.displayName.ifBlank { "Member" } },
                "memberAvatars" to allMembers.associate { it.userId to it.avatarUrl },
                "groupChat" to true,
                "groupName" to safeName,
                "lastMessage" to "Created group $safeName",
                "lastMessageSenderId" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        ref.id
    }

    suspend fun sendMessage(
        conversation: Conversation,
        sender: PublicProfile,
        text: String,
        messageType: String = "TEXT",
        sharedTrack: VybesTrack? = null,
        sharedPlaylist: Playlist? = null,
        sharedPostId: String? = null
    ): Result<Unit> = runMutation(OperationType.CREATE, "conversations/${conversation.id}/messages") { uid ->
        val payload = mutableMapOf<String, Any?>(
            "memberUids" to conversation.memberUids,
            "senderId" to uid,
            "senderName" to sender.displayName.ifBlank { "VYBES User" }.take(80),
            "text" to text.trim().take(2000),
            "messageType" to messageType,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (sharedTrack != null) {
            payload["sharedTrackId"] = sharedTrack.trackId.take(160)
            payload["sharedTrackTitle"] = sharedTrack.title.take(200)
            payload["sharedTrackArtist"] = sharedTrack.artist.take(160)
            payload["sharedTrackArtUrl"] = sharedTrack.artworkUrl.take(2000)
            payload["sharedTrackStreamUrl"] = sharedTrack.remoteStreamUrl.ifBlank { sharedTrack.streamUrl }.take(2000)
            payload["sharedTrackDurationMs"] = sharedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        if (sharedPlaylist != null) {
            payload["sharedPlaylistId"] = sharedPlaylist.id.take(160)
            payload["sharedPlaylistTitle"] = sharedPlaylist.title.take(160)
        }
        if (!sharedPostId.isNullOrBlank()) {
            payload["sharedPostId"] = sharedPostId.take(160)
        }
        db.collection("conversations").document(conversation.id).collection("messages").document()
            .set(payload.filterValues { it != null }).await()

        val preview = when (messageType) {
            "TRACK" -> "Shared track: ${sharedTrack?.title.orEmpty()}"
            "PLAYLIST" -> "Shared playlist: ${sharedPlaylist?.title.orEmpty()}"
            "POST" -> "Shared a post"
            else -> text.trim()
        }.take(500)
        db.collection("conversations").document(conversation.id).update(
            mapOf(
                "lastMessage" to preview,
                "lastMessageSenderId" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    // --- Notifications ---
    fun observeNotifications(uid: String): Flow<List<NotificationItem>> =
        db.collection("users").document(uid).collection("notifications")
            .snapshots()
            .map { snap ->
                snap.toObjects(NotificationItem::class.java, estimate)
                    .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
            .logFirestoreErrors(OperationType.LIST, "users/$uid/notifications", uid)

    suspend fun markNotificationRead(notificationId: String): Result<Unit> =
        runMutation(OperationType.UPDATE, "users/notifications/$notificationId") { uid ->
            db.collection("users").document(uid).collection("notifications").document(notificationId)
                .update(mapOf("readFlag" to true)).await()
        }

    private suspend fun sendNotification(
        targetUserId: String,
        senderName: String,
        senderAvatarUrl: String,
        type: String,
        message: String,
        refId: String
    ) {
        val uid = auth.currentUser?.uid ?: return
        if (targetUserId == uid) return
        runCatching {
            db.collection("users").document(targetUserId).collection("notifications").document().set(
                mapOf(
                    "targetUserId" to targetUserId,
                    "senderId" to uid,
                    "senderName" to senderName.take(80),
                    "senderAvatarUrl" to senderAvatarUrl.take(200000),
                    "type" to type,
                    "message" to message.take(300),
                    "refId" to refId.take(160),
                    "readFlag" to false,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    private fun buildMediaPostPayload(
        uid: String,
        profile: PublicProfile,
        mediaUrl: String,
        mediaType: String,
        caption: String,
        hashtags: List<String>,
        attachedTrack: VybesTrack?
    ): Map<String, Any> {
        val map = mutableMapOf<String, Any?>(
            "authorId" to uid,
            "authorName" to profile.displayName.ifBlank { "VYBES Creator" }.take(80),
            "authorUsername" to profile.username.ifBlank { "creator" }.take(40),
            "authorAvatarUrl" to profile.avatarUrl.take(200000),
            "mediaUrl" to mediaUrl.take(250000),
            "mediaType" to if (mediaType == "VIDEO") "VIDEO" else "PHOTO",
            "caption" to caption.trim().take(2200),
            "hashtags" to hashtags.distinct().take(20),
            "likesCount" to 0L,
            "commentsCount" to 0L,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (attachedTrack != null) {
            map["attachedTrackId"] = attachedTrack.trackId.take(160)
            map["attachedTrackTitle"] = attachedTrack.title.take(200)
            map["attachedTrackArtist"] = attachedTrack.artist.take(160)
            map["attachedTrackArtUrl"] = attachedTrack.artworkUrl.take(2000)
            map["attachedTrackStreamUrl"] = attachedTrack.remoteStreamUrl.ifBlank { attachedTrack.streamUrl }.take(2000)
            map["attachedTrackDurationMs"] = attachedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        @Suppress("UNCHECKED_CAST")
        return map.filterValues { it != null } as Map<String, Any>
    }

    private suspend fun runMutation(
        op: OperationType,
        path: String,
        block: suspend (String) -> Unit
    ): Result<Unit> = runMutationValue(op, path) { uid -> block(uid) }

    private suspend fun <T> runMutationValue(
        op: OperationType,
        path: String,
        block: suspend (String) -> T
    ): Result<T> = try {
        val uid = requireUserId()
        Result.success(block(uid))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, op, path)
        Result.failure(e)
    }
}
