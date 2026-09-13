package com.callvault.pro.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.callvault.pro.domain.model.CallDirection
import com.callvault.pro.services.CallRecordingForegroundService

/**
 * Fallback BroadcastReceiver for PHONE_STATE.
 *
 * Used when TelephonyCallback (API 31+) or PhoneStateListener is not available or fails.
 * Also serves as the primary mechanism on Android 10-12 where TelephonyCallback may not
 * be registered because the app process was not alive when the call started.
 *
 * This receiver is manifest-declared, ensuring call detection even when the app is killed.
 */
class CallStateReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "CallStateReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "android.intent.action.PHONE_STATE") return

        val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val incomingNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)

        val newState = when (stateStr) {
            TelephonyManager.EXTRA_STATE_RINGING -> CallState.RINGING
            TelephonyManager.EXTRA_STATE_OFFHOOK -> CallState.OFFHOOK
            TelephonyManager.EXTRA_STATE_IDLE    -> CallState.IDLE
            else -> return
        }

        Log.d(TAG, "PHONE_STATE: $stateStr number=$incomingNumber prev=${CallSessionTracker.currentState}")

        val previousState = CallSessionTracker.currentState

        when (newState) {
            CallState.RINGING -> {
                CallSessionTracker.currentState = CallState.RINGING
                if (!incomingNumber.isNullOrBlank()) {
                    CallSessionTracker.pendingIncomingNumber = incomingNumber
                }
            }
            CallState.OFFHOOK -> {
                if (previousState == CallState.OFFHOOK) {
                    // Already recording — this can happen if receiver fires again mid-call
                    return
                }
                val direction: CallDirection
                val number: String?
                if (previousState == CallState.RINGING) {
                    direction = CallDirection.INCOMING
                    number = CallSessionTracker.pendingIncomingNumber
                } else {
                    direction = CallDirection.OUTGOING
                    number = CallSessionTracker.pendingOutgoingNumber
                }
                CallSessionTracker.currentState = CallState.OFFHOOK
                Log.i(TAG, "Call connected: direction=$direction number=$number")
                CallRecordingForegroundService.startRecordingSession(context, number, direction)
            }
            CallState.IDLE -> {
                val wasRecording = previousState == CallState.OFFHOOK
                CallSessionTracker.currentState = CallState.IDLE
                CallSessionTracker.pendingIncomingNumber = null
                CallSessionTracker.pendingOutgoingNumber = null
                if (wasRecording) {
                    Log.i(TAG, "Call ended — stopping recording session")
                    CallRecordingForegroundService.stopRecordingSession(context)
                }
            }
        }
    }
}

enum class CallState { IDLE, RINGING, OFFHOOK }

/** Process-wide call state scratchpad — bridges receiver, service, and TelephonyCallback. */
object CallSessionTracker {
    @Volatile var currentState: CallState = CallState.IDLE
    @Volatile var pendingIncomingNumber: String? = null
    @Volatile var pendingOutgoingNumber: String? = null
}
