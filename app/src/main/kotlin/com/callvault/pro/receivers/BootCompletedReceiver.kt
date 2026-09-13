package com.callvault.pro.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.callvault.pro.services.RecordingRecoveryWorker

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.LOCKED_BOOT_COMPLETED" &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        Log.i("BootReceiver", "Boot/update received: $action — scheduling recovery")

        // Schedule a one-time recovery pass to fix any recordings interrupted by the reboot
        val request = OneTimeWorkRequestBuilder<RecordingRecoveryWorker>().build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("recovery_on_boot", ExistingWorkPolicy.KEEP, request)
    }
}
