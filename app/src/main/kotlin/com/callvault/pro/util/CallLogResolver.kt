package com.callvault.pro.util

import android.content.Context
import android.provider.CallLog
import com.callvault.pro.domain.model.CallDirection

object CallLogResolver {
    /**
     * Attempts to find the most recent call log entry near [sessionStartMs].
     * Used to resolve the phone number on outgoing calls where Android 10+ blocks
     * the number from being surfaced via broadcast.
     */
    fun resolveLastCall(context: Context, sessionStartMs: Long): Pair<String, CallDirection>? {
        return try {
            val projection = arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE
            )
            val windowStart = sessionStartMs - 10_000L
            val windowEnd = sessionStartMs + 120_000L
            val selection = "${CallLog.Calls.DATE} BETWEEN ? AND ?"
            val args = arrayOf(windowStart.toString(), windowEnd.toString())

            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection, selection, args,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                val number = cursor.getString(cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER))
                val type = cursor.getInt(cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE))
                val direction = when (type) {
                    CallLog.Calls.INCOMING_TYPE -> CallDirection.INCOMING
                    CallLog.Calls.OUTGOING_TYPE -> CallDirection.OUTGOING
                    else -> CallDirection.UNKNOWN
                }
                if (!number.isNullOrBlank()) Pair(number, direction) else null
            }
        } catch (t: Throwable) { null }
    }
}
