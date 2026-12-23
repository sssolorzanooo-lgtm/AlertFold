package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.BundleWithEvents
import com.example.data.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "LocalNotifPublisher"
const val CHANNEL_BUNDLED_ALERTS = "bundled_camera_alerts"
const val EXTRA_BUNDLE_ID = "extra_bundle_id"

class LocalNotificationPublisher(private val context: Context) {

    init {
        createChannelIfNeeded()
    }

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val existing = manager.getNotificationChannel(CHANNEL_BUNDLED_ALERTS)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_BUNDLED_ALERTS,
                    context.getString(R.string.channel_bundled_alerts_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_bundled_alerts_desc)
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun hasNotificationPermission(): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun isChannelEnabled(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = manager.getNotificationChannel(CHANNEL_BUNDLED_ALERTS) ?: return true
            return channel.importance != NotificationManager.IMPORTANCE_NONE
        }
        return true
    }

    fun getBlockReason(): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return "POST_NOTIFICATIONS runtime permission not granted"
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return "App notifications are disabled in Android settings"
        }
        if (!isChannelEnabled()) {
            return "Notification channel \"$CHANNEL_BUNDLED_ALERTS\" is disabled"
        }
        return null
    }

    suspend fun publishBundleNotification(item: BundleWithEvents): Boolean {
        createChannelIfNeeded()

        val blockReason = getBlockReason()
        if (blockReason != null) {
            Log.w(TAG, "Skipping system notification: $blockReason")
            return false
        }

        val bundle = item.bundle
        val events = item.sortedEvents
        val best = item.bestEvent
        val safeNotifId = (bundle.notificationId and 0x7FFFFFFF).coerceAtLeast(1000)

        val bigPicture: Bitmap? = best?.takeIf { it.imageRef.isNotBlank() }?.let { ev ->
            withContext(Dispatchers.IO) {
                ImageUtils.decodeScaledBitmap(context, ev.imageRef, 720)
            }
        }
        val smallLargeIcon: Bitmap? = bigPicture?.let { pic ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val longest = maxOf(pic.width, pic.height)
                    if (longest > 192) {
                        val scale = 192f / longest.toFloat()
                        Bitmap.createScaledBitmap(
                            pic,
                            (pic.width * scale).toInt().coerceAtLeast(1),
                            (pic.height * scale).toInt().coerceAtLeast(1),
                            true
                        )
                    } else {
                        pic
                    }
                }.getOrNull()
            }
        }

        val viewIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_BUNDLE_ID, bundle.id)
        }
        val viewPendingIntent = PendingIntent.getActivity(
            context,
            safeNotifId,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summaryTitle = if (events.size >= 2) {
            "${bundle.appName} · ${events.size} alerts folded"
        } else {
            best?.cameraZone?.ifBlank { bundle.title } ?: bundle.title
        }
        val routeText = if (item.routePath.isNotBlank()) item.routePath else bundle.title
        val summaryBody = if (bundle.movementSummary.isNotBlank()) {
            "$routeText — ${bundle.movementSummary}"
        } else {
            routeText
        }

        fun baseBuilder(): NotificationCompat.Builder {
            val builder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
                .setSmallIcon(R.drawable.ic_stat_alertfold)
                .setColor(ContextCompat.getColor(context, R.color.notification_accent))
                .setContentTitle(summaryTitle)
                .setContentText(summaryBody)
                .setSubText(best?.let { "Best: ${it.cameraZone}" } ?: bundle.appName)
                .setWhen(bundle.updatedAtMillis)
                .setShowWhen(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(viewPendingIntent)
                .addAction(
                    0,
                    context.getString(R.string.notif_action_view_timeline),
                    viewPendingIntent
                )

            val targetLaunchIntent = context.packageManager.getLaunchIntentForPackage(bundle.packageName)
            if (targetLaunchIntent != null) {
                val openAppReqCode = ((safeNotifId xor 0x3A5F) and 0x7FFFFFFF).coerceAtLeast(1)
                val openAppPendingIntent = PendingIntent.getActivity(
                    context,
                    openAppReqCode,
                    targetLaunchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    0,
                    context.getString(R.string.notif_action_open_app),
                    openAppPendingIntent
                )
            }
            return builder
        }

        val inboxFallbackBuilder = baseBuilder().apply {
            val inbox = NotificationCompat.InboxStyle()
                .setBigContentTitle(summaryTitle)
                .setSummaryText(routeText)
            events.forEach { ev ->
                inbox.addLine("${ev.cameraZone}: ${ev.caption}")
            }
            setStyle(inbox)
        }

        val primaryBuilder = if (bigPicture != null) {
            baseBuilder()
                .setLargeIcon(smallLargeIcon)
                .setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(bigPicture)
                        .bigLargeIcon(null as Bitmap?)
                        .setBigContentTitle(summaryTitle)
                        .setSummaryText("${bundle.selectionRationale}\n${bundle.movementSummary}")
                )
        } else {
            inboxFallbackBuilder
        }

        val manager = NotificationManagerCompat.from(context)
        return try {
            manager.notify(safeNotifId, primaryBuilder.build())
            Log.i(TAG, "Posted summary notification id=$safeNotifId events=${events.size} hasPic=${bigPicture != null}")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Primary notification failed (hasPic=${bigPicture != null}); retrying text-only InboxStyle", e)
            try {
                manager.notify(safeNotifId, inboxFallbackBuilder.build())
                Log.i(TAG, "Posted fallback InboxStyle notification id=$safeNotifId events=${events.size}")
                true
            } catch (fallbackErr: Exception) {
                Log.e(TAG, "Failed posting notification id=$safeNotifId", fallbackErr)
                false
            }
        }
    }

    fun cancelBundleNotification(notificationId: Int) {
        if (notificationId == 0) return
        val safeNotifId = (notificationId and 0x7FFFFFFF).coerceAtLeast(1000)
        runCatching {
            NotificationManagerCompat.from(context).cancel(safeNotifId)
        }
    }

    fun tryOpenSourceApp(packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
