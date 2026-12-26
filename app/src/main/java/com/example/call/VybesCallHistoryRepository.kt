package com.example.call

import android.content.Context
import com.example.R
import com.example.data.model.CallEndReason
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.PagedResult
import com.example.data.model.VybesCallEvent
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class CallHistoryFilter(val label: String) {
    ALL("All"),
    MISSED("Missed"),
    VIDEO("Video")
}

enum class CallHistoryDirection {
    INCOMING,
    OUTGOING,
    MISSED,
    DECLINED
}

/** Abstraction enabling pure JVM pagination and privacy tests without live Firestore. */
interface CallHistoryDataSource {
    fun currentUid(): String?
    suspend fun fetchPage(
        pageSize: Int = DEFAULT_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<VybesCallEvent>>

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
    }
}

/**
 * Owner-only cursor-paginated reader for `/users/{uid}/call_events/{callId}`
 * in the named VYBES Firestore database.
 *
 * Security invariants:
 * - Always resolves `uid` from the authenticated FirebaseAuth session.
 * - Never accepts an arbitrary target userId parameter, preventing cross-user reads.
 */
class FirestoreCallHistoryRepository(
    private val context: Context,
    private val authProvider: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid }
) : CallHistoryDataSource {

    override fun currentUid(): String? = authProvider()?.trim()?.takeIf { it.isNotEmpty() }

    override suspend fun fetchPage(
        pageSize: Int,
        cursor: DocumentSnapshot?
    ): Result<PagedResult<VybesCallEvent>> {
        val uid = currentUid()
            ?: return Result.failure(SecurityException("Sign in to view your call history."))
        val safeSize = pageSize.coerceIn(1, 50)
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            var query: Query = db.collection("users")
                .document(uid)
                .collection("call_events")
                .orderBy("eventAtMs", Query.Direction.DESCENDING)
                .limit((safeSize + 1).toLong())
            if (cursor != null) {
                query = query.startAfter(cursor)
            }
            val snap = query.get().await()
            val docs = snap.documents
            val hasMore = docs.size > safeSize
            val pageDocs = if (hasMore) docs.take(safeSize) else docs
            val items = pageDocs.mapNotNull { doc ->
                val raw = doc.toObject(VybesCallEvent::class.java) ?: return@mapNotNull null
                // Defensive client-side ownership guard matching Firestore rules.
                if (raw.ownerId.isNotBlank() && raw.ownerId != uid) return@mapNotNull null
                raw.copy(
                    id = doc.id,
                    callId = raw.callId.ifBlank { doc.id },
                    ownerId = raw.ownerId.ifBlank { uid }
                )
            }
            Result.success(
                PagedResult(
                    items = items,
                    lastCursor = pageDocs.lastOrNull(),
                    hasMore = hasMore
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

/** Pure formatting and classification helpers for owner-only call history rows. */
object CallHistoryFormatter {

    fun classify(event: VybesCallEvent): CallHistoryDirection {
        val state = event.parsedFinalState()
        val reason = event.parsedEndReason()
        return when {
            !event.outgoing && (state == CallState.MISSED || reason == CallEndReason.RING_TIMEOUT) ->
                CallHistoryDirection.MISSED
            state == CallState.DECLINED || reason == CallEndReason.CALLEE_DECLINED ->
                CallHistoryDirection.DECLINED
            event.outgoing -> CallHistoryDirection.OUTGOING
            else -> CallHistoryDirection.INCOMING
        }
    }

    fun statusLabel(event: VybesCallEvent): String {
        val dir = classify(event)
        val kind = if (event.parsedType() == CallType.VIDEO) "Video" else "Audio"
        return when (dir) {
            CallHistoryDirection.MISSED -> "Missed $kind call"
            CallHistoryDirection.DECLINED -> if (event.outgoing) "Declined" else "Declined $kind call"
            CallHistoryDirection.OUTGOING -> if (event.parsedFinalState() == CallState.CANCELLED) {
                "Cancelled"
            } else {
                "Outgoing $kind"
            }
            CallHistoryDirection.INCOMING -> "Incoming $kind"
        }
    }

    fun filterEvents(events: List<VybesCallEvent>, filter: CallHistoryFilter): List<VybesCallEvent> =
        when (filter) {
            CallHistoryFilter.ALL -> events
            CallHistoryFilter.MISSED -> events.filter {
                val c = classify(it)
                c == CallHistoryDirection.MISSED || c == CallHistoryDirection.DECLINED
            }
            CallHistoryFilter.VIDEO -> events.filter { it.parsedType() == CallType.VIDEO }
        }

    fun formatTimestamp(eventAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (eventAtMs <= 0L) return ""
        val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
        val calEvt = Calendar.getInstance().apply { timeInMillis = eventAtMs }
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        return if (calNow.get(Calendar.YEAR) == calEvt.get(Calendar.YEAR) &&
            calNow.get(Calendar.DAY_OF_YEAR) == calEvt.get(Calendar.DAY_OF_YEAR)
        ) {
            "Today, ${timeFmt.format(Date(eventAtMs))}"
        } else {
            val dayFmt = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
            dayFmt.format(Date(eventAtMs))
        }
    }

    fun safeErrorMessage(error: Throwable?): String {
        val raw = error?.message.orEmpty()
        return when {
            raw.contains("PERMISSION_DENIED", ignoreCase = true) || error is SecurityException ->
                "Call history is private to your account. Please sign in again."
            raw.contains("UNAVAILABLE", ignoreCase = true) || raw.contains("offline", ignoreCase = true) ->
                "Unable to load call history right now. Check your connection and retry."
            else -> "Couldn't load your call history. Please try again."
        }
    }
}
