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
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private const val TAG = "LocalNotifPublisher"
const val CHANNEL_BUNDLED_ALERTS = "bundled_camera_alerts"
const val EXTRA_BUNDLE_ID = "extra_bundle_id"

private const val ROW_THUMB_MAX_PX = 192
private const val COVER_THUMB_MAX_PX = 400
private const val GROUP_KEY_PREFIX = "eufyalert_bundle_"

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

    /**
     * Posts a native collapsible Android notification group:
     * - The group summary stays collapsed by default in the shade (even as the #1 topmost
     *   notification on Pixel 9 Pro), showing the large 112x72dp winning priority thumbnail,
     *   title, route, and received timestamp.
     * - When the user taps Android's native expand arrow, all individual child events appear
     *   underneath with their own thumbnails, captions, times, and direct copied Eufy clip actions.
     */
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
        val safeSummaryId = (bundle.notificationId and 0x7FFFFFFF).coerceAtLeast(1000)
        val groupKey = "$GROUP_KEY_PREFIX${bundle.id}"

        val viewTimelineIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_BUNDLE_ID, bundle.id)
        }
        val fallbackBundlePendingIntent = PendingIntent.getActivity(
            context,
            safeSummaryId,
            viewTimelineIntent,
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
        val timeFmt = DateFormat.getTimeFormat(context)
        val receivedAtMillis = events.lastOrNull()?.capturedAtMillis ?: bundle.updatedAtMillis
        val receivedTimeText = timeFmt.format(Date(receivedAtMillis))

        val coverThumb: Bitmap? = best?.takeIf { it.imageRef.isNotBlank() }?.let { ev ->
            withContext(Dispatchers.IO) {
                ImageUtils.decodeScaledBitmap(context, ev.imageRef, COVER_THUMB_MAX_PX)
            }
        }

        val summaryCardViews = RemoteViews(context.packageName, R.layout.notif_bundle_collapsed).apply {
            setTextViewText(R.id.notif_title, summaryTitle)
            setTextViewText(R.id.notif_subtitle, routeText)
            setTextViewText(R.id.notif_time, receivedTimeText)
            if (coverThumb != null) {
                setImageViewBitmap(R.id.notif_cover_thumb, coverThumb)
            } else {
                setImageViewResource(R.id.notif_cover_thumb, R.drawable.ic_stat_alertfold)
            }
            setOnClickPendingIntent(R.id.notif_header, winnerPendingIntent)
        }

        // Put winning priority event first, followed by others in priority/chronological order.
        val orderedEvents: List<CameraEventEntity> = if (best != null) {
            listOf(best) + events.filterNot { it.id == best.id }
                .sortedWith(
                    compareBy<CameraEventEntity> { if (it.priorityRank > 0) it.priorityRank else Int.MAX_VALUE }
                        .thenByDescending { it.capturedAtMillis }
                )
        } else {
            events
        }

        val manager = NotificationManagerCompat.from(context)

        // Post individual child notifications when 2+ events exist so Android's native group arrow
        // starts COLLAPSED on the big-thumbnail summary card and expands to reveal ALL events.
        val postedChildIds = mutableSetOf<Int>()
        if (orderedEvents.size >= 2) {
            val rowThumbs = withContext(Dispatchers.IO) {
                orderedEvents.associate { ev ->
                    ev.id to if (ev.imageRef.isNotBlank()) {
                        ImageUtils.decodeScaledBitmap(context, ev.imageRef, ROW_THUMB_MAX_PX)
                    } else null
                }
            }

            orderedEvents.forEachIndexed { index, ev ->
                val childId = childNotificationId(bundle.id, ev.id, safeSummaryId)
                postedChildIds.add(childId)
                val isWinner = ev.id == best?.id
                val rankPrefix = if (ev.priorityRank > 0) "#${ev.priorityRank} · " else ""
                val evTitle = "$rankPrefix${ev.cameraZone}"
                val evCaption = ev.caption.ifBlank { "Tap to open event" }
                val evTime = timeFmt.format(Date(ev.capturedAtMillis))
                val rowIntent = EventActionVault.getPendingIntent(ev.id, ev.sourceKey)
                    ?: fallbackBundlePendingIntent

                val childViews = RemoteViews(context.packageName, R.layout.notif_bundle_event_row).apply {
                    setInt(
                        R.id.notif_event_row_root,
                        "setBackgroundResource",
                        if (isWinner) R.drawable.bg_notif_row_winner else R.drawable.bg_notif_row
                    )
                    val thumb = rowThumbs[ev.id]
                    if (thumb != null) {
                        setImageViewBitmap(R.id.notif_event_thumb, thumb)
                    } else {
                        setImageViewResource(R.id.notif_event_thumb, R.drawable.ic_stat_alertfold)
                    }
                    setTextViewText(R.id.notif_event_title, evTitle)
                    setTextViewText(R.id.notif_event_caption, evCaption)
                    setTextViewText(R.id.notif_event_time, evTime)
                    setOnClickPendingIntent(R.id.notif_event_row_root, rowIntent)
                }

                val childBuilder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
                    .setSmallIcon(R.drawable.ic_stat_alertfold)
                    .setColor(ContextCompat.getColor(context, R.color.notification_accent))
                    .setContentTitle(evTitle)
                    .setContentText(evCaption)
                    .setWhen(ev.capturedAtMillis)
                    .setShowWhen(true)
                    .setGroup(groupKey)
                    .setGroupSummary(false)
                    .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
                    .setSortKey(String.format(Locale.US, "%04d", index))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setOnlyAlertOnce(true)
                    .setSilent(true)
                    .setCategory(NotificationCompat.CATEGORY_EVENT)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setAutoCancel(false)
                    .setContentIntent(rowIntent)
                    .setCustomContentView(childViews)
                    .setCustomBigContentView(childViews)

                runCatching {
                    manager.notify(childId, childBuilder.build())
                }.onFailure { err ->
                    Log.w(TAG, "Custom child row failed for event=${ev.id}; posting standard row", err)
                    val fallbackChild = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
                        .setSmallIcon(R.drawable.ic_stat_alertfold)
                        .setColor(ContextCompat.getColor(context, R.color.notification_accent))
                        .setContentTitle(evTitle)
                        .setContentText(evCaption)
                        .setLargeIcon(rowThumbs[ev.id])
                        .setWhen(ev.capturedAtMillis)
                        .setShowWhen(true)
                        .setGroup(groupKey)
                        .setGroupSummary(false)
                        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
                        .setSortKey(String.format(Locale.US, "%04d", index))
                        .setSilent(true)
                        .setOnlyAlertOnce(true)
                        .setAutoCancel(false)
                        .setContentIntent(rowIntent)
                    runCatching { manager.notify(childId, fallbackChild.build()) }
                }
            }
        }

        // Remove any stale children previously posted for this bundle group.
        cancelStaleGroupNotifications(groupKey, keepIds = postedChildIds + safeSummaryId)

        // Post the summary card LAST using collapsedViews for both content & bigContent so Android
        // ALWAYS renders the big 112x72dp thumbnail card collapsed until the native group arrow is tapped.
        val summaryBuilder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alertfold)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(summaryTitle)
            .setContentText(routeText)
            .setWhen(receivedAtMillis)
            .setShowWhen(true)
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setPriority(
                if (silentUpdate) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH
            )
            .setOnlyAlertOnce(true)
            .setSilent(silentUpdate)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setContentIntent(winnerPendingIntent)
            .setCustomContentView(summaryCardViews)
            .setCustomBigContentView(summaryCardViews)
            .setCustomHeadsUpContentView(summaryCardViews)

        val fallbackSummaryBuilder = NotificationCompat.Builder(context, CHANNEL_BUNDLED_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alertfold)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(summaryTitle)
            .setContentText(routeText)
            .setLargeIcon(coverThumb)
            .setWhen(receivedAtMillis)
            .setShowWhen(true)
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setPriority(
                if (silentUpdate) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH
            )
            .setOnlyAlertOnce(true)
            .setSilent(silentUpdate)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setContentIntent(winnerPendingIntent)

        return try {
            manager.notify(safeSummaryId, summaryBuilder.build())
            Log.i(
                TAG,
                "Posted collapsed group summary id=$safeSummaryId children=${postedChildIds.size} silent=$silentUpdate"
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "Custom summary failed; retrying standard summary fallback", e)
            try {
                manager.notify(safeSummaryId, fallbackSummaryBuilder.build())
                true
            } catch (fallbackErr: Exception) {
                Log.e(TAG, "Failed posting summary notification id=$safeSummaryId", fallbackErr)
                false
            }
        }
    }

    private fun childNotificationId(bundleId: String, eventId: String, summaryId: Int): Int {
        val raw = (abs("${bundleId}_$eventId".hashCode() and 0x7FFFFFFF)).coerceAtLeast(1000)
        return if (raw == summaryId) raw + 1 else raw
    }

    private fun cancelStaleGroupNotifications(groupKey: String, keepIds: Set<Int>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val systemManager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            systemManager.activeNotifications.forEach { sbn ->
                if (sbn.notification.group == groupKey && sbn.id !in keepIds) {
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
                if (groupKey != null && groupKey.startsWith(GROUP_KEY_PREFIX)) {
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
