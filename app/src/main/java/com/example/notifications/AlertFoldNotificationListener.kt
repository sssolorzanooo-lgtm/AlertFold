package com.example.notifications

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.data.AlertBundlerRepository
import com.example.data.AlertFoldDatabase
import com.example.data.AppRuleEntity
import com.example.data.ImageUtils
import com.example.data.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "AlertFoldListener"
private const val MIN_SNAPSHOT_EDGE_PX = 128

class AlertFoldNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingJobs = ConcurrentHashMap<String, Job>()

    private lateinit var repository: AlertBundlerRepository
    private lateinit var prefsRepository: UserPreferencesRepository
    private lateinit var notificationPublisher: LocalNotificationPublisher

    override fun onCreate() {
        super.onCreate()
        val db = AlertFoldDatabase.getInstance(applicationContext)
        repository = AlertBundlerRepository(db)
        prefsRepository = UserPreferencesRepository(applicationContext)
        notificationPublisher = LocalNotificationPublisher(applicationContext)
        serviceScope.launch {
            repository.ensureSeeded()
        }
    }

    override fun onDestroy() {
        pendingJobs.values.forEach { it.cancel() }
        pendingJobs.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotif = sbn ?: return
        val sourcePkg = statusBarNotif.packageName ?: return

        // Never intercept our own summary notifications.
        if (sourcePkg == applicationContext.packageName) return

        val notification = statusBarNotif.notification ?: return
        val flags = notification.flags

        // Ignore persistent/ongoing alerts, foreground service bars, and blank group summary shells.
        if (statusBarNotif.isOngoing ||
            (flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0 ||
            (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        ) {
            return
        }

        val notifKey = statusBarNotif.key
        val extracted = extractNotificationSnapshot(statusBarNotif)

        // Cancel any previous settle timer for this notification key when Android updates it.
        pendingJobs.remove(notifKey)?.cancel()

        val job = serviceScope.launch {
            try {
                val rule = repository.getEnabledRuleForPackage(sourcePkg) ?: return@launch
                val prefs = prefsRepository.preferences.first()

                // If a rich snapshot image hasn't arrived yet, wait up to thumbnailSettleSeconds
                // (default 5s). If an update with a picture arrives sooner, onNotificationPosted
                // cancels this timer and finalizes immediately.
                if (!extracted.hasSnapshotImage) {
                    val waitMs = prefs.thumbnailSettleSeconds.coerceIn(1, 15) * 1000L
                    delay(waitMs)
                }

                finalizeCapturedNotification(
                    rule = rule,
                    sourceKey = notifKey,
                    title = extracted.title,
                    caption = extracted.caption,
                    searchText = extracted.searchText,
                    bitmap = extracted.bitmap,
                    postedAtMillis = statusBarNotif.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    autoDismiss = prefs.autoDismissOriginals,
                    autoNotifyGlobal = prefs.autoNotifyEnabled
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "Error handling notification key=$notifKey pkg=$sourcePkg", e)
            } finally {
                pendingJobs.remove(notifKey)
            }
        }
        pendingJobs[notifKey] = job
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        // User or source app cleared it before the settle timer fired.
        pendingJobs.remove(key)?.cancel()
    }

    private suspend fun finalizeCapturedNotification(
        rule: AppRuleEntity,
        sourceKey: String,
        title: String,
        caption: String,
        searchText: String,
        bitmap: Bitmap?,
        postedAtMillis: Long,
        autoDismiss: Boolean,
        autoNotifyGlobal: Boolean
    ) {
        val savedImageRef = if (bitmap != null) {
            ImageUtils.savePrivateThumbnail(applicationContext, bitmap).orEmpty()
        } else {
            ""
        }

        val updatedBundle = repository.recordLiveNotification(
            rule = rule,
            sourceKey = sourceKey,
            title = title,
            caption = caption,
            searchText = searchText,
            imageRef = savedImageRef,
            postedAtMillis = postedAtMillis
        )

        // Dismiss the original notification once copied privately into AlertFold.
        if (autoDismiss) {
            runCatching {
                cancelNotification(sourceKey)
            }.onFailure { err ->
                Log.w(TAG, "Could not dismiss original notification key=$sourceKey", err)
            }
        }

        // Only replace/post the AlertFold summary notification once minEventsToBundle (default 2+)
        // notifications have settled within the active bundling window.
        val shouldPostSummary = rule.autoNotify &&
            autoNotifyGlobal &&
            updatedBundle.events.size >= rule.minEventsToBundle.coerceAtLeast(1)

        if (shouldPostSummary) {
            notificationPublisher.publishBundleNotification(updatedBundle)
        }
    }

    private data class ExtractedSnapshot(
        val title: String,
        val caption: String,
        val searchText: String,
        val bitmap: Bitmap?,
        val hasSnapshotImage: Boolean
    )

    private fun extractNotificationSnapshot(sbn: StatusBarNotification): ExtractedSnapshot {
        val notification = sbn.notification
        val extras = notification.extras

        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()
                .orEmpty()

        val caption = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: extras?.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.trim()
                .orEmpty()

        val allTextParts = buildList {
            extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.let(::add)
            extras?.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.let(::add)
            extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.let(::add)
            extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.let(::add)
            extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.let(::add)
            extras?.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.let(::add)
            extras?.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()?.let(::add)
            extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.let(::add)
            extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { line ->
                line?.toString()?.let(::add)
            }
            notification.tickerText?.toString()?.let(::add)
        }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")

        // 1. Prefer full BigPicture bitmap (EXTRA_PICTURE / EXTRA_PICTURE_ICON).
        val bigPicture = extractBigPictureBitmap(notification)
        if (bigPicture != null) {
            return ExtractedSnapshot(
                title = title,
                caption = caption,
                searchText = allTextParts,
                bitmap = bigPicture,
                hasSnapshotImage = true
            )
        }

        // 2. Check MessagingStyle image attachment URI.
        val messageBitmap = extractMessagingImageBitmap(notification)
        if (messageBitmap != null) {
            return ExtractedSnapshot(
                title = title,
                caption = caption,
                searchText = allTextParts,
                bitmap = messageBitmap,
                hasSnapshotImage = true
            )
        }

        // 3. Fall back to large icon; consider it a true snapshot only when it's high-resolution.
        val largeBitmap = extractLargeIconBitmap(notification)
        val looksLikeSnapshot = largeBitmap != null &&
            maxOf(largeBitmap.width, largeBitmap.height) >= MIN_SNAPSHOT_EDGE_PX

        return ExtractedSnapshot(
            title = title,
            caption = caption,
            searchText = allTextParts,
            bitmap = largeBitmap,
            hasSnapshotImage = looksLikeSnapshot
        )
    }

    @Suppress("DEPRECATION")
    private fun extractBigPictureBitmap(notification: Notification): Bitmap? {
        val extras = notification.extras ?: return null
        val directBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java)
        } else {
            extras.getParcelable(Notification.EXTRA_PICTURE) as? Bitmap
        }
        if (directBitmap != null && !directBitmap.isRecycled) return directBitmap

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val pictureIcon = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelable(Notification.EXTRA_PICTURE_ICON, Icon::class.java)
            } else {
                extras.getParcelable(Notification.EXTRA_PICTURE_ICON) as? Icon
            }
            val loaded = iconToBitmap(pictureIcon)
            if (loaded != null) return loaded
        }
        return null
    }

    private fun extractMessagingImageBitmap(notification: Notification): Bitmap? {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            ?: return null
        val uri: Uri = style.messages
            .asReversed()
            .firstOrNull { it.dataMimeType?.startsWith("image/") == true && it.dataUri != null }
            ?.dataUri ?: return null

        return runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun extractLargeIconBitmap(notification: Notification): Bitmap? {
        val extras = notification.extras
        val bigLargeIcon = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras?.getParcelable(Notification.EXTRA_LARGE_ICON_BIG, Bitmap::class.java)
        } else {
            extras?.getParcelable(Notification.EXTRA_LARGE_ICON_BIG) as? Bitmap
        }
        if (bigLargeIcon != null && !bigLargeIcon.isRecycled) return bigLargeIcon

        return iconToBitmap(notification.getLargeIcon())
            ?: (extras?.getParcelable(Notification.EXTRA_LARGE_ICON) as? Bitmap)
                ?.takeIf { !it.isRecycled }
    }

    private fun iconToBitmap(icon: Icon?): Bitmap? {
        icon ?: return null
        return runCatching {
            val drawable = icon.loadDrawable(applicationContext) ?: return null
            if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                drawable.bitmap
            } else {
                val w = drawable.intrinsicWidth.coerceAtLeast(1)
                val h = drawable.intrinsicHeight.coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
                bmp
            }
        }.getOrNull()
    }
}
