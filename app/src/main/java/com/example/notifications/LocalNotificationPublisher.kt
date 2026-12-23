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
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.BundleWithEvents
import com.example.data.CameraEventEntity
import com.example.data.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "LocalNotifPublisher"
const val CHANNEL_BUNDLED_ALERTS = "bundled_camera_alerts"
const val EXTRA_BUNDLE_ID = "extra_bundle_id"

private const val MAX_EXPANDED_ROWS = 4
private const val ROW_THUMB_MAX_PX = 144
private const val COVER_THUMB_MAX_PX = 400

class LocalNotificationPublisher(private val context: Context) {

    private data class RowViewIds(
        val containerId: Int,
        val thumbId: Int,
        val titleId: Int,
        val captionId: Int,
        val timeId: Int
    )

    private val expandedRowIds = listOf(
        RowViewIds(
            R.id.notif_row_0,
            R.id.notif_row_0_thumb,
            R.id.notif_row_0_title,
            R.id.notif_row_0_caption,
            R.id.notif_row_0_time
        ),
        RowViewIds(
            R.id.notif_row_1,
            R.id.notif_row_1_thumb,
            R.id.notif_row_1_title,
            R.id.notif_row_1_caption,
            R.id.notif_row_1_time
        ),
        RowViewIds(
            R.id.notif_row_2,
            R.id.notif_row_2_thumb,
            R.id.notif_row_2_title,
            R.id.notif_row_2_caption,
            R.id.notif_row_2_time
        ),
        RowViewIds(
            R.id.notif_row_3,
            R.id.notif_row_3_thumb,
            R.id.notif_row_3_title,
            R.id.notif_row_3_caption,
            R.id.notif_row_3_time
        )
    )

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

    suspend fun publishBundleNotification(
        item: BundleWithEvents,
        silentUpdate: Boolean = false
    ): Boolean {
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

        val viewTimelineIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_BUNDLE_ID, bundle.id)
        }
        val fallbackBundlePendingIntent = PendingIntent.getActivity(
            context,
            safeNotifId,
            viewTimelineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val expandIntent = Intent(context, EufyAlertNotifActionReceiver::class.java).apply {
            action = ACTION_TOGGLE_SHADE_EXPANDED
            putExtra(EXTRA_BUNDLE_ID, bundle.id)
            putExtra(EXTRA_TARGET_EXPANDED, true)
        }
        val expandReqCode = ((safeNotifId xor 0x55AA) and 0x7FFFFFFF).coerceAtLeast(1)
        val expandPendingIntent = PendingIntent.getBroadcast(
            context,
            expandReqCode,
            expandIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val collapseIntent = Intent(context, EufyAlertNotifActionReceiver::class.java).apply {
            action = ACTION_TOGGLE_SHADE_EXPANDED
            putExtra(EXTRA_BUNDLE_ID, bundle.id)
            putExtra(EXTRA_TARGET_EXPANDED, false)
        }
        val collapseReqCode = ((safeNotifId xor 0x22DD) and 0x7FFFFFFF).coerceAtLeast(1)
        val collapsePendingIntent = PendingIntent.getBroadcast(
            context,
            collapseReqCode,
            collapseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Header tap fires the winning priority event's copied Eufy action directly (zero trampoline).
        val winnerPendingIntent = best?.let {
            EventActionVault.getPendingIntent(it.id, it.sourceKey)
        } ?: fallbackBundlePendingIntent

        val summaryTitle = if (events.size >= 2) {
            "${bundle.appName} · ${events.size} alerts folded"
        } else {
            best?.cameraZone?.ifBlank { bundle.title } ?: bundle.title
        }
        val routeText = if (item.routePath.isNotBlank()) item.routePath else bundle.title
        val winnerSubtitle = best?.let {
            val rankPrefix = if (it.priorityRank > 0) "#${it.priorityRank} " else ""
            "$rankPrefix${it.cameraZone} · Tap header or event to open"
        } ?: routeText

        // Pre-decode small crisp thumbnails for the cover + up to 4 expanded rows.
        val coverThumb: Bitmap? = best?.takeIf { it.imageRef.isNotBlank() }?.let { ev ->
            withContext(Dispatchers.IO) {
                ImageUtils.decodeScaledBitmap(context, ev.imageRef, COVER_THUMB_MAX_PX)
            }
        }

        val hasOverflow = events.size > MAX_EXPANDED_ROWS
        val maxVisibleRows = if (hasOverflow) MAX_EXPANDED_ROWS - 1 else MAX_EXPANDED_ROWS
        val visibleEvents = selectVisibleEvents(events, best, maxVisibleRows)
        val overflowCount = (events.size - visibleEvents.size).coerceAtLeast(0)

        val rowThumbs = withContext(Dispatchers.IO) {
            visibleEvents.associate { ev ->
                ev.id to if (ev.imageRef.isNotBlank()) {
                    ImageUtils.decodeScaledBitmap(context, ev.imageRef, ROW_THUMB_MAX_PX)
                } else null
            }
        }

        val collapsedViews = RemoteViews(context.packageName, R.layout.notif_bundle_collapsed).apply {
            setTextViewText(R.id.notif_title, summaryTitle)
            setTextViewText(R.id.notif_subtitle, routeText)
            setTextViewText(R.id.notif_toggle_button, "Expand")
            if (coverThumb != null) {
                setImageViewBitmap(R.id.notif_cover_thumb, coverThumb)
            } else {
                setImageViewResource(R.id.notif_cover_thumb, R.drawable.ic_stat_alertfold)
            }
            setOnClickPendingIntent(R.id.notif_header, winnerPendingIntent)
            setOnClickPendingIntent(R.id.notif_toggle_button, expandPendingIntent)
        }

        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val expandedViews = RemoteViews(context.packageName, R.layout.notif_bundle_expanded).apply {
            setTextViewText(R.id.notif_title, summaryTitle)
            setTextViewText(R.id.notif_subtitle, winnerSubtitle)
            setTextViewText(R.id.notif_toggle_button, "Collapse")
            if (coverThumb != null) {
                setImageViewBitmap(R.id.notif_cover_thumb, coverThumb)
            } else {
                setImageViewResource(R.id.notif_cover_thumb, R.drawable.ic_stat_alertfold)
            }
            setOnClickPendingIntent(R.id.notif_header, winnerPendingIntent)
            setOnClickPendingIntent(R.id.notif_toggle_button, collapsePendingIntent)

            expandedRowIds.forEachIndexed { idx, rowIds ->
                val ev = visibleEvents.getOrNull(idx)
                if (ev == null) {
                    setViewVisibility(rowIds.containerId, View.GONE)
                } else {
                    setViewVisibility(rowIds.containerId, View.VISIBLE)
                    val isWinner = ev.id == best?.id
                    setInt(
                        rowIds.containerId,
                        "setBackgroundResource",
                        if (isWinner) R.drawable.bg_notif_row_winner else R.drawable.bg_notif_row
                    )
                    val thumb = rowThumbs[ev.id]
                    if (thumb != null) {
                        setImageViewBitmap(rowIds.thumbId, thumb)
                    } else {
                        setImageViewResource(rowIds.thumbId, R.drawable.ic_stat_alertfold)
                    }
                    val rankPrefix = if (ev.priorityRank > 0) "#${ev.priorityRank} · " else ""
                    setTextViewText(rowIds.titleId, "$rankPrefix${ev.cameraZone}")
                    setTextViewText(
                        rowIds.captionId,
                        ev.caption.ifBlank { "Tap to open event" }
                    )
                    setTextViewText(rowIds.timeId, timeFmt.format(Date(ev.capturedAtMillis)))

                    // Direct copied Eufy PendingIntent per row; falls back to EufyAlert timeline.
                    val rowIntent = EventActionVault.getPendingIntent(ev.id, ev.sourceKey)
                        ?: fallbackBundlePendingIntent
                    setOnClickPendingIntent(rowIds.containerId, rowIntent)
                }
            }

            if (overflowCount > 0) {
                setViewVisibility(R.id.notif_overflow_row, View.VISIBLE)
                val plural = if (overflowCount == 1) "event" else "events"
                setTextViewText(
                    R.id.notif_overflow_row,
                    "+$overflowCount more $plural · View full timeline in EufyAlert"
                )
                setOnClickPendingIntent(R.id.notif_overflow_row, fallbackBundlePendingIntent)
            } else {
                setViewVisibility(R.id.notif_overflow_row, View.GONE)
            }
        }

        val bigViewToUse = if (bundle.isShadeExpanded) expandedViews else collapsedViews

        val customBuilder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alertfold)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(summaryTitle)
            .setContentText(routeText)
            .setWhen(bundle.updatedAtMillis)
            .setShowWhen(true)
            .setPriority(
                if (silentUpdate) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH
            )
            .setOnlyAlertOnce(true)
            .setSilent(silentUpdate)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false) // Keep bundle visible when user taps an event or toggles Collapse/Expand
            .setContentIntent(winnerPendingIntent)
            .setCustomContentView(collapsedViews)
            .setCustomBigContentView(bigViewToUse)
            .setCustomHeadsUpContentView(collapsedViews)

        val inboxFallbackBuilder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alertfold)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(summaryTitle)
            .setContentText(routeText)
            .setWhen(bundle.updatedAtMillis)
            .setShowWhen(true)
            .setPriority(
                if (silentUpdate) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH
            )
            .setOnlyAlertOnce(true)
            .setSilent(silentUpdate)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setContentIntent(winnerPendingIntent)
            .setStyle(
                NotificationCompat.InboxStyle()
                    .setBigContentTitle(summaryTitle)
                    .setSummaryText(routeText)
                    .also { inbox ->
                        events.forEach { ev ->
                            inbox.addLine("${ev.cameraZone}: ${ev.caption}")
                        }
                    }
            )
            .addAction(
                0,
                context.getString(R.string.notif_action_view_timeline),
                fallbackBundlePendingIntent
            )

        val manager = NotificationManagerCompat.from(context)
        return try {
            manager.notify(safeNotifId, customBuilder.build())
            Log.i(
                TAG,
                "Posted custom notification id=$safeNotifId events=${events.size} expanded=${bundle.isShadeExpanded} silent=$silentUpdate"
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "Custom RemoteViews notification failed; retrying InboxStyle fallback", e)
            try {
                manager.notify(safeNotifId, inboxFallbackBuilder.build())
                true
            } catch (fallbackErr: Exception) {
                Log.e(TAG, "Failed posting notification id=$safeNotifId", fallbackErr)
                false
            }
        }
    }

    /**
     * Picks up to [limit] events for the shade card, ensuring the winning priority event
     * is always included and displayed first, followed by the highest-priority / newest others.
     */
    private fun selectVisibleEvents(
        events: List<CameraEventEntity>,
        best: CameraEventEntity?,
        limit: Int
    ): List<CameraEventEntity> {
        if (events.size <= limit) {
            // Put winner first so the eye immediately matches the cover thumbnail.
            return if (best != null) {
                listOf(best) + events.filterNot { it.id == best.id }
            } else {
                events
            }
        }
        val others = if (best != null) {
            events.filterNot { it.id == best.id }
        } else {
            events
        }
        val prioritizedOthers = others.sortedWith(
            compareBy<CameraEventEntity> { if (it.priorityRank > 0) it.priorityRank else Int.MAX_VALUE }
                .thenByDescending { it.capturedAtMillis }
        )
        return if (best != null) {
            (listOf(best) + prioritizedOthers).take(limit)
        } else {
            prioritizedOthers.take(limit)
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
