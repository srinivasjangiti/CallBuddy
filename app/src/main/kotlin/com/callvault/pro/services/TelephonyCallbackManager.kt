package com.callvault.pro.services

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import com.callvault.pro.domain.model.CallDirection
import com.callvault.pro.receivers.CallSessionTracker
import com.callvault.pro.receivers.CallState
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registers the appropriate telephony listener for the current API level:
 *
 * - API 31+ (Android 12+): TelephonyCallback (fine-grained, per-slot, no deprecated warnings)
 * - API 26-30: PhoneStateListener (deprecated in 31 but fully functional on Android 10/11 which
 *   is the floor for Realme Narzo 30 5G)
 *
 * The BroadcastReceiver (CallStateReceiver) remains registered in the manifest as an additional
 * fallback for when the process is not alive when a call starts. The two mechanisms co-operate:
 * TelephonyCallback / PhoneStateListener update CallSessionTracker in-process, and the receiver
 * does the same from a fresh process if needed.
 *
 * Both paths funnel into the same CallRecordingForegroundService.startRecordingSession() call,
 * which is idempotent (guarded by the service's own ACTION_START logic).
 */
@Singleton
class TelephonyCallbackManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    companion object {
        private const val TAG = "TelephonyCallbackMgr"
    }

    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private var telephonyCallback: Any? = null  // TelephonyCallback (API 31+) stored as Any to avoid lint on lower API
    @Suppress("DEPRECATION")
    private var phoneStateListener: PhoneStateListener? = null
    private val callbackExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "TelephonyCallback") }

    fun register() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            registerTelephonyCallback()
        } else {
            registerPhoneStateListener()
        }
    }

    fun unregister() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            unregisterTelephonyCallback()
        } else {
            unregisterPhoneStateListener()
        }
    }

    @Suppress("NewApi")
    private fun registerTelephonyCallback() {
        try {
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    handleCallStateChange(state, null)
                }
            }
            telephonyManager.registerTelephonyCallback(callbackExecutor, callback)
            telephonyCallback = callback
            Log.i(TAG, "TelephonyCallback registered (API ${Build.VERSION.SDK_INT})")
        } catch (t: Throwable) {
            Log.e(TAG, "TelephonyCallback registration failed, falling back to PhoneStateListener", t)
            registerPhoneStateListener()
        }
    }

    @Suppress("NewApi")
    private fun unregisterTelephonyCallback() {
        try {
            (telephonyCallback as? TelephonyCallback)?.let {
                telephonyManager.unregisterTelephonyCallback(it)
            }
            telephonyCallback = null
        } catch (t: Throwable) {
            Log.w(TAG, "Error unregistering TelephonyCallback", t)
        }
    }

    @Suppress("DEPRECATION")
    private fun registerPhoneStateListener() {
        try {
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in API 31")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    handleCallStateChange(state, phoneNumber)
                }
            }
            telephonyManager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            phoneStateListener = listener
            Log.i(TAG, "PhoneStateListener registered (API ${Build.VERSION.SDK_INT})")
        } catch (t: Throwable) {
            Log.e(TAG, "PhoneStateListener registration failed", t)
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterPhoneStateListener() {
        try {
            phoneStateListener?.let { telephonyManager.listen(it, PhoneStateListener.LISTEN_NONE) }
            phoneStateListener = null
        } catch (t: Throwable) {
            Log.w(TAG, "Error unregistering PhoneStateListener", t)
        }
    }

    private fun handleCallStateChange(state: Int, numberHint: String?) {
        val previousState = CallSessionTracker.currentState
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                CallSessionTracker.currentState = CallState.RINGING
                if (!numberHint.isNullOrBlank()) CallSessionTracker.pendingIncomingNumber = numberHint
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (previousState == CallState.OFFHOOK) return
                val direction = if (previousState == CallState.RINGING) CallDirection.INCOMING else CallDirection.OUTGOING
                val number = if (direction == CallDirection.INCOMING) CallSessionTracker.pendingIncomingNumber
                    else CallSessionTracker.pendingOutgoingNumber
                CallSessionTracker.currentState = CallState.OFFHOOK
                Log.i(TAG, "Call connected via TelephonyCallback: direction=$direction")
                CallRecordingForegroundService.startRecordingSession(context, number, direction)
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                val wasRecording = previousState == CallState.OFFHOOK
                CallSessionTracker.currentState = CallState.IDLE
                CallSessionTracker.pendingIncomingNumber = null
                CallSessionTracker.pendingOutgoingNumber = null
                if (wasRecording) {
                    Log.i(TAG, "Call ended via TelephonyCallback — stopping recording")
                    CallRecordingForegroundService.stopRecordingSession(context)
                }
            }
        }
    }
}
