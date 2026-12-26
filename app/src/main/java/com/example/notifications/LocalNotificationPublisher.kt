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
import android.text.format.DateFormat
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
import com.example.data.CameraPriorityMatcher
import com.example.data.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date

private const val TAG = "LocalNotifPublisher"
const val CHANNEL_BUNDLED_ALERTS = "bundled_camera_alerts"
const val EXTRA_BUNDLE_ID = "extra_bundle_id"

private const val MAX_EXPANDED_ROW_SLOTS = 12
private const val DEFAULT_MAX_OTHER_ROWS = 6
private const val COVER_THUMB_MAX_PX = 300
private const val LEGACY_GROUP_KEY_PREFIX = "eufyalert_bundle_"

class LocalNotificationPublisher(private val context: Context) {

    private data class RowViewIds(
        val containerId: Int,
        val thumbId: Int,
        val titleId: Int,
        val captionId: Int,
        val timeId: Int
    )

    private val expandedRowIds = listOf(
        RowViewIds(R.id.notif_row_0, R.id.notif_row_0_thumb, R.id.notif_row_0_title, R.id.notif_row_0_caption, R.id.notif_row_0_time),
        RowViewIds(R.id.notif_row_1, R.id.notif_row_1_thumb, R.id.notif_row_1_title, R.id.notif_row_1_caption, R.id.notif_row_1_time),
        RowViewIds(R.id.notif_row_2, R.id.notif_row_2_thumb, R.id.notif_row_2_title, R.id.notif_row_2_caption, R.id.notif_row_2_time),
        RowViewIds(R.id.notif_row_3, R.id.notif_row_3_thumb, R.id.notif_row_3_title, R.id.notif_row_3_caption, R.id.notif_row_3_time),
        RowViewIds(R.id.notif_row_4, R.id.notif_row_4_thumb, R.id.notif_row_4_title, R.id.notif_row_4_caption, R.id.notif_row_4_time),
        RowViewIds(R.id.notif_row_5, R.id.notif_row_5_thumb, R.id.notif_row_5_title, R.id.notif_row_5_caption, R.id.notif_row_5_time),
        RowViewIds(R.id.notif_row_6, R.id.notif_row_6_thumb, R.id.notif_row_6_title, R.id.notif_row_6_caption, R.id.notif_row_6_time),
        RowViewIds(R.id.notif_row_7, R.id.notif_row_7_thumb, R.id.notif_row_7_title, R.id.notif_row_7_caption, R.id.notif_row_7_time),
        RowViewIds(R.id.notif_row_8, R.id.notif_row_8_thumb, R.id.notif_row_8_title, R.id.notif_row_8_caption, R.id.notif_row_8_time),
        RowViewIds(R.id.notif_row_9, R.id.notif_row_9_thumb, R.id.notif_row_9_title, R.id.notif_row_9_caption, R.id.notif_row_9_time),
        RowViewIds(R.id.notif_row_10, R.id.notif_row_10_thumb, R.id.notif_row_10_title, R.id.notif_row_10_caption, R.id.notif_row_10_time),
        RowViewIds(R.id.notif_row_11, R.id.notif_row_11_thumb, R.id.notif_row_11_title, R.id.notif_row_11_caption, R.id.notif_row_11_time)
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

    /**
     * Posts a single non-grouped charcoal gray notification card so Pixel 9 Pro NEVER strips
     * the winning thumbnail down to text-only words.
     * - Both the collapsed resting view and the expanded header display the large 146x94dp
     *   winning priority thumbnail, title, and received timestamp.
     * - The expanded view lists up to [maxOtherRows] (2..12) OTHER events underneath (no
     *   duplicate winner row), each with its own thumbnail, title, caption, time, and direct
     *   copied Eufy clip action. Row thumbnails scale adaptively to stay under Android's ~1 MB
     *   Binder parcel limit.
     * - Android's native expand/collapse arrow switches cleanly between the two views.
     */
    suspend fun publishBundleNotification(
        item: BundleWithEvents,
        silentUpdate: Boolean = false,
        maxOtherRows: Int = DEFAULT_MAX_OTHER_ROWS,
        showOverflowLink: Boolean = true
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

        // Clean up any child notifications left over from earlier group-based builds.
        cancelLegacyGroupChildren("$LEGACY_GROUP_KEY_PREFIX${bundle.id}", keepId = safeNotifId)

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

        // Header tap fires the winning priority event's copied Eufy action directly (zero trampoline).
        val winnerPendingIntent = best?.let {
            EventActionVault.getPendingIntent(it.id, it.sourceKey)
        } ?: fallbackBundlePendingIntent

        val summaryTitle = CameraPriorityMatcher.stripRankPrefix(
            CameraPriorityMatcher.stripAnkerEufy(
                CameraPriorityMatcher.formatHeadlineForBest(best)
                    .ifBlank { best?.cameraZone?.ifBlank { bundle.title } ?: bundle.title }
            )
        ).ifBlank { "Alert" }
        val collapsedSubtitle = CameraPriorityMatcher.stripAnkerEufy(best?.caption.orEmpty())
        val winnerSubtitle = collapsedSubtitle

        val timeFmt = DateFormat.getTimeFormat(context)
        val receivedAtMillis = events.maxOfOrNull { it.capturedAtMillis } ?: bundle.updatedAtMillis
        val receivedTimeText = timeFmt.format(Date(receivedAtMillis))

        val coverThumb: Bitmap? = best?.takeIf { it.imageRef.isNotBlank() }?.let { ev ->
            withContext(Dispatchers.IO) {
                ImageUtils.decodeScaledBitmap(context, ev.imageRef, COVER_THUMB_MAX_PX)
            }
        }

        // Only place OTHER events in rows underneath since the winning event is already
        // featured prominently as the large 146x94dp header thumbnail.
        // Ordered by latest activity wave first (sorted by Device Order inside each wave),
        // then older waves underneath—never grouping old and new alerts of the same camera together.
        val otherEvents: List<CameraEventEntity> = item.waveSortedOtherEvents()

        val safeMaxRows = maxOtherRows.coerceIn(2, MAX_EXPANDED_ROW_SLOTS)
        val hasOverflow = showOverflowLink && otherEvents.size > safeMaxRows
        val maxVisibleRows = if (hasOverflow) (safeMaxRows - 1).coerceAtLeast(1) else safeMaxRows
        val visibleOthers = otherEvents.take(maxVisibleRows)
        val overflowCount = if (showOverflowLink) {
            (otherEvents.size - visibleOthers.size).coerceAtLeast(0)
        } else {
            0
        }

        // Adapt small row thumbnail decode size to stay comfortably within Android's ~1 MB Binder limit.
        val rowThumbMaxPx = when {
            visibleOthers.size <= 4 -> 112
            visibleOthers.size <= 8 -> 88
            else -> 72
        }

        val rowThumbs = withContext(Dispatchers.IO) {
            visibleOthers.associate { ev ->
                ev.id to if (ev.imageRef.isNotBlank()) {
                    ImageUtils.decodeScaledBitmap(context, ev.imageRef, rowThumbMaxPx)
                } else null
            }
        }

        val collapsedViews = RemoteViews(context.packageName, R.layout.notif_bundle_collapsed).apply {
            setTextViewText(R.id.notif_title, summaryTitle)
            if (collapsedSubtitle.isNotEmpty()) {
                setViewVisibility(R.id.notif_subtitle, View.VISIBLE)
                setTextViewText(R.id.notif_subtitle, collapsedSubtitle)
            } else {
                setViewVisibility(R.id.notif_subtitle, View.GONE)
            }
            setTextViewText(R.id.notif_time, receivedTimeText)
            if (coverThumb != null) {
                setImageViewBitmap(R.id.notif_cover_thumb, coverThumb)
            } else {
                setImageViewResource(R.id.notif_cover_thumb, R.drawable.ic_stat_alertfold)
            }
            setOnClickPendingIntent(R.id.notif_header, winnerPendingIntent)
        }

        val expandedViews = RemoteViews(context.packageName, R.layout.notif_bundle_expanded).apply {
            setTextViewText(R.id.notif_title, summaryTitle)
            if (winnerSubtitle.isNotEmpty()) {
                setViewVisibility(R.id.notif_subtitle, View.VISIBLE)
                setTextViewText(R.id.notif_subtitle, winnerSubtitle)
            } else {
                setViewVisibility(R.id.notif_subtitle, View.GONE)
            }
            setTextViewText(R.id.notif_time, receivedTimeText)
            if (coverThumb != null) {
                setImageViewBitmap(R.id.notif_cover_thumb, coverThumb)
            } else {
                setImageViewResource(R.id.notif_cover_thumb, R.drawable.ic_stat_alertfold)
            }
            setOnClickPendingIntent(R.id.notif_header, winnerPendingIntent)

            expandedRowIds.forEachIndexed { idx, rowIds ->
                val ev = visibleOthers.getOrNull(idx)
                if (ev == null) {
                    setViewVisibility(rowIds.containerId, View.GONE)
                } else {
                    setViewVisibility(rowIds.containerId, View.VISIBLE)
                    setInt(rowIds.containerId, "setBackgroundResource", R.drawable.bg_notif_row)
                    val thumb = rowThumbs[ev.id]
                    if (thumb != null) {
                        setImageViewBitmap(rowIds.thumbId, thumb)
                    } else {
                        setImageViewResource(rowIds.thumbId, R.drawable.ic_stat_alertfold)
                    }
                    val rowTitle = CameraPriorityMatcher.stripRankPrefix(
                        CameraPriorityMatcher.stripAnkerEufy(ev.cameraZone)
                    ).ifBlank { "Alert" }
                    setTextViewText(rowIds.titleId, rowTitle)
                    setTextViewText(
                        rowIds.captionId,
                        CameraPriorityMatcher.stripAnkerEufy(ev.caption)
                            .ifBlank { "Tap to open event" }
                    )
                    setTextViewText(rowIds.timeId, timeFmt.format(Date(ev.capturedAtMillis)))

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

        val customBuilder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alertfold)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(summaryTitle)
            .setContentText(collapsedSubtitle.ifEmpty { winnerSubtitle })
            .setWhen(receivedAtMillis)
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
            .setCustomContentView(collapsedViews)
            .setCustomBigContentView(expandedViews)

        val fallbackStyle: NotificationCompat.Style = if (coverThumb != null) {
            NotificationCompat.BigPictureStyle()
                .bigPicture(coverThumb)
                .bigLargeIcon(null as Bitmap?)
                .setBigContentTitle(summaryTitle)
                .setSummaryText(winnerSubtitle)
        } else {
            NotificationCompat.InboxStyle()
                .setBigContentTitle(summaryTitle)
                .setSummaryText(winnerSubtitle)
                .also { inbox ->
                    events.forEach { ev ->
                        val lineTitle = CameraPriorityMatcher.stripRankPrefix(
                            CameraPriorityMatcher.stripAnkerEufy(ev.cameraZone)
                        ).ifBlank { "Alert" }
                        val lineCaption = CameraPriorityMatcher.stripAnkerEufy(ev.caption)
                        inbox.addLine(if (lineCaption.isNotEmpty()) "$lineTitle: $lineCaption" else lineTitle)
                    }
                }
        }

        val fallbackBuilder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alertfold)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(summaryTitle)
            .setContentText(collapsedSubtitle.ifEmpty { winnerSubtitle })
            .setWhen(receivedAtMillis)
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
            .setStyle(fallbackStyle)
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
                "Posted single custom notification id=$safeNotifId totalEvents=${events.size} visibleOthers=${visibleOthers.size} silent=$silentUpdate"
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "Custom notification failed; retrying BigPictureStyle fallback", e)
            try {
                manager.notify(safeNotifId, fallbackBuilder.build())
                true
            } catch (fallbackErr: Exception) {
                Log.e(TAG, "Failed posting notification id=$safeNotifId", fallbackErr)
                false
            }
        }
    }

    private fun cancelLegacyGroupChildren(groupKey: String, keepId: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val systemManager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            systemManager.activeNotifications.forEach { sbn ->
                if (sbn.notification.group == groupKey && sbn.id != keepId) {
                    systemManager.cancel(sbn.tag, sbn.id)
                }
            }
        }
    }

    fun cancelBundleNotification(notificationId: Int) {
        if (notificationId == 0) return
        val safeNotifId = (notificationId and 0x7FFFFFFF).coerceAtLeast(1000)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val systemManager = context.getSystemService(NotificationManager::class.java)
                val groupKey = systemManager?.activeNotifications
                    ?.firstOrNull { it.id == safeNotifId }
                    ?.notification?.group
                if (groupKey != null && groupKey.startsWith(LEGACY_GROUP_KEY_PREFIX)) {
                    systemManager.activeNotifications.forEach { sbn ->
                        if (sbn.notification.group == groupKey) {
                            systemManager.cancel(sbn.tag, sbn.id)
                        }
                    }
                    return@runCatching
                }
            }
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
