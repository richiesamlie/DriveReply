package com.drivereply.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.drivereply.app.MainActivity
import com.drivereply.app.R
import com.drivereply.app.util.DebugEventLogger
import com.drivereply.app.util.PermissionHelper

interface SummaryNotificationPoster {
    fun postSummary(replyCount: Int): Boolean
}

class AndroidAutoSummaryNotifier(
    private val context: Context,
) : SummaryNotificationPoster {
    companion object {
        private const val TAG = "AndroidAutoSummary"
        const val EXTRA_OPEN_ACTIVITY_LOG = "com.drivereply.app.EXTRA_OPEN_ACTIVITY_LOG"
        const val SUMMARY_CHANNEL_ID = "drive_reply_aa_summary"
        const val SUMMARY_NOTIFICATION_ID = 4702
        private const val REQUEST_CODE_OPEN_ACTIVITY_LOG = 4702
    }

    override fun postSummary(replyCount: Int): Boolean {
        if (replyCount <= 0) return false
        if (!PermissionHelper.hasNotificationPermission(context)) {
            DebugEventLogger.log(TAG, "Skipping AA trip summary: POST_NOTIFICATIONS missing")
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false

        return try {
            ensureChannel(manager)
            val title = context.getString(R.string.aa_summary_notification_title)
            val text = context.resources.getQuantityString(
                R.plurals.aa_summary_notification_text,
                replyCount,
                replyCount,
            )
            val contentIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_ACTIVITY_LOG,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                    putExtra(EXTRA_OPEN_ACTIVITY_LOG, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val publicVersion: Notification = NotificationCompat.Builder(context, SUMMARY_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qs_drive_reply)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setSilent(true)
                .build()

            val notification = NotificationCompat.Builder(context, SUMMARY_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qs_drive_reply)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .build()

            manager.notify(SUMMARY_NOTIFICATION_ID, notification)
            true
        } catch (e: Exception) {
            DebugEventLogger.w(TAG, "Failed to post AA trip summary notification", e)
            false
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        val channel = NotificationChannel(
            SUMMARY_CHANNEL_ID,
            context.getString(R.string.aa_summary_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.aa_summary_channel_desc)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }
}
