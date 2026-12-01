package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R

object AppNotifier {
    const val CHANNEL_ID_DM_QUEUE = "dm_queue_alerts"
    const val EXTRA_OPEN_BATCH_ID = "open_batch_id"
    const val EXTRA_OPEN_DM_QUEUE = "open_dm_queue"

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID_DM_QUEUE)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID_DM_QUEUE,
                    "اعلان‌های صف دایرکت و استخراج خودکار",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "اطلاع‌رسانی دریافت پست در دایرکت و تکمیل استخراج در پس‌زمینه"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildOpenAppIntent(
        context: Context,
        requestCode: Int,
        batchId: String? = null,
        openDmQueue: Boolean = false,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (!batchId.isNullOrBlank()) {
                putExtra(EXTRA_OPEN_BATCH_ID, batchId)
            }
            if (openDmQueue) {
                putExtra(EXTRA_OPEN_DM_QUEUE, true)
            }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun notifyPartnerAutoVerified(context: Context, username: String, lastMessage: String) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val body = buildString {
            append("حساب @$username با موفقیت تأیید شد و پیام تأیید ارسال گردید.")
            if (lastMessage.isNotBlank()) {
                append("\nآخرین پیام: ${lastMessage.take(80)}")
            }
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_ID_DM_QUEUE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("تأیید اتصال پیج @$username")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(buildOpenAppIntent(context, 4100 + username.hashCode(), openDmQueue = true))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(4100 + (username.hashCode() and 0x0FFF), notif)
        }
    }

    fun notifyDmPostEnqueued(context: Context, username: String, shortcode: String) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val body = "پست $shortcode از @$username در دایرکت دریافت شد و استخراج خودکار آغاز گردید."
        val notif = NotificationCompat.Builder(context, CHANNEL_ID_DM_QUEUE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("دریافت پست جدید در دایرکت")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(buildOpenAppIntent(context, 4200 + shortcode.hashCode(), openDmQueue = true))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(4200 + (shortcode.hashCode() and 0x0FFF), notif)
        }
    }

    fun notifyQueueItemCompleted(
        context: Context,
        username: String,
        shortcode: String,
        batchId: String,
        totalRecords: Int,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val body = "استخراج پست $shortcode (@$username) با $totalRecords رکورد تکمیل شد. برای مشاهده اکسل و جدول لمس کنید."
        val notif = NotificationCompat.Builder(context, CHANNEL_ID_DM_QUEUE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("استخراج خودکار صف تکمیل شد")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(buildOpenAppIntent(context, 4300 + batchId.hashCode(), batchId = batchId))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(4300 + (batchId.hashCode() and 0x0FFF), notif)
        }
    }
}
