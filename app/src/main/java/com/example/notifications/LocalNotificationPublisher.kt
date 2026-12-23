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
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    suspend fun publishBundleNotification(item: BundleWithEvents): Boolean {
        if (!hasNotificationPermission()) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted; skipping system notification.")
            return false
        }

        val bundle = item.bundle
        val events = item.sortedEvents
        val best = item.bestEvent

        val bigPicture: Bitmap? = best?.let { ev ->
            withContext(Dispatchers.IO) {
                ImageUtils.decodeScaledBitmap(context, ev.imageRef, 1024)
            }
        }

        val viewIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_BUNDLE_ID, bundle.id)
        }
        val viewPendingIntent = PendingIntent.getActivity(
            context,
            bundle.notificationId,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summaryTitle = "${bundle.appName} · ${events.size} alerts folded"
        val routeText = if (item.routePath.isNotBlank()) item.routePath else bundle.title

        val builder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alertfold)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(summaryTitle)
            .setContentText("$routeText — ${bundle.movementSummary}")
            .setSubText(best?.let { "Best: ${it.cameraZone}" } ?: bundle.appName)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(viewPendingIntent)
            .addAction(
                0,
                context.getString(R.string.notif_action_view_timeline),
                viewPendingIntent
            )

        // Add direct "Open App" action only if target package is installed and resolvable
        val targetLaunchIntent = context.packageManager.getLaunchIntentForPackage(bundle.packageName)
        if (targetLaunchIntent != null) {
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                bundle.notificationId + 1,
                targetLaunchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                0,
                context.getString(R.string.notif_action_open_app),
                openAppPendingIntent
            )
        }

        if (bigPicture != null) {
            builder
                .setLargeIcon(bigPicture)
                .setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(bigPicture)
                        .bigLargeIcon(null as Bitmap?)
                        .setBigContentTitle(summaryTitle)
                        .setSummaryText("${bundle.selectionRationale}\n${bundle.movementSummary}")
                )
        } else {
            val inbox = NotificationCompat.InboxStyle()
                .setBigContentTitle(summaryTitle)
                .setSummaryText(routeText)
            events.forEach { ev ->
                inbox.addLine("${ev.cameraZone}: ${ev.caption}")
            }
            builder.setStyle(inbox)
        }

        return try {
            NotificationManagerCompat.from(context).notify(bundle.notificationId, builder.build())
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing notification permission when posting", e)
            false
        }
    }

    fun cancelBundleNotification(notificationId: Int) {
        if (notificationId == 0) return
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationId)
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
