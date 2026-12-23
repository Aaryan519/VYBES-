package com.example.util

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

/**
 * Manages secure FCM device token registration, refresh, topic subscription,
 * and sign-out cleanup under `/users/{uid}/fcm_tokens/{tokenId}` on the named
 * VYBES Firestore database. Never logs raw FCM registration tokens.
 */
object VybesFcmTokenManager {
    private const val TAG = "VybesFcm"
    const val TOPIC_ANNOUNCEMENTS = "vybes_announcements"
    const val TOPIC_ADMINS = "vybes_admins"

    fun tokenDocId(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(40)
    }

    suspend fun syncToken(context: Context, userId: String, isVerifiedAdmin: Boolean = false) {
        if (userId.isBlank()) return
        try {
            val token = FirebaseMessaging.getInstance().token.await()
            if (token.length < 20) return
            persistToken(context, userId, token)
            syncTopics(isVerifiedAdmin)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "FCM token sync deferred (check FCM Console setup): ${e.javaClass.simpleName}")
        }
    }

    suspend fun persistToken(context: Context, userId: String, token: String) {
        if (userId.isBlank() || token.length < 20) return
        val currentUid = Firebase.auth.currentUser?.uid ?: return
        if (currentUid != userId) return

        val dbId = context.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(dbId)
        val docId = tokenDocId(token)
        val payload = hashMapOf<String, Any>(
            "token" to token,
            "platform" to "android",
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection("users")
            .document(userId)
            .collection("fcm_tokens")
            .document(docId)
            .set(payload)
            .await()
    }

    suspend fun unregisterToken(context: Context, userId: String) {
        if (userId.isBlank()) return
        try {
            val token = FirebaseMessaging.getInstance().token.await()
            val dbId = context.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            db.collection("users")
                .document(userId)
                .collection("fcm_tokens")
                .document(tokenDocId(token))
                .delete()
                .await()
            FirebaseMessaging.getInstance().unsubscribeFromTopic(TOPIC_ADMINS).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "FCM token cleanup skipped: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun syncTopics(isVerifiedAdmin: Boolean) {
        try {
            val messaging = FirebaseMessaging.getInstance()
            messaging.subscribeToTopic(TOPIC_ANNOUNCEMENTS).await()
            if (isVerifiedAdmin) {
                messaging.subscribeToTopic(TOPIC_ADMINS).await()
            } else {
                messaging.unsubscribeFromTopic(TOPIC_ADMINS).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "FCM topic sync skipped: ${e.javaClass.simpleName}")
        }
    }
}
