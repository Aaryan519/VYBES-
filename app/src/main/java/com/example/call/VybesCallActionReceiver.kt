package com.example.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Non-exported explicit BroadcastReceiver handling incoming call notification actions
 * (Answer, Decline, Hang up, Dismiss). Contains zero secrets or LiveKit tokens in extras.
 */
class VybesCallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val callId = intent.getStringExtra(CallNotificationActions.EXTRA_CALL_ID)?.trim().orEmpty()
        if (callId.isBlank()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val coordinator = VybesCallRuntime.coordinator(appContext)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    CallNotificationActions.ACTION_ANSWER_CALL -> coordinator.handleAnswer(callId)
                    CallNotificationActions.ACTION_DECLINE_CALL -> coordinator.handleDecline(callId)
                    CallNotificationActions.ACTION_HANGUP_CALL -> coordinator.cleanupLocal(callId)
                    CallNotificationActions.ACTION_DISMISS_CALL -> coordinator.handleDismiss(callId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
