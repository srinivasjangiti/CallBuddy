package com.callvault.pro.util

import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileUtils {
    private val TIMESTAMP_FMT = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    fun recordingsDir(context: Context): File =
        File(context.filesDir, "recordings").also { if (!it.exists()) it.mkdirs() }

    fun newRecordingFile(context: Context, suffix: String = ""): File {
        val name = "call${if (suffix.isNotBlank()) "_$suffix" else ""}_${TIMESTAMP_FMT.format(Date())}.m4a"
        return File(recordingsDir(context), name)
    }

    fun humanReadableSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

object TimeUtils {
    fun formatDuration(totalSeconds: Long): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%d:%02d", m, s)
    }

    fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(ms))
}

object PhoneNumberFormatUtils {
    fun formatForDisplay(number: String): String {
        val digits = number.filter { it.isDigit() || it == '+' }
        return when {
            digits.startsWith("+91") && digits.length == 13 -> {
                // India: +91 XXXXX XXXXX
                "+91 ${digits.substring(3, 8)} ${digits.substring(8)}"
            }
            digits.length == 10 -> "${digits.substring(0, 5)} ${digits.substring(5)}"
            else -> number
        }
    }
}
