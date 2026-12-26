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
import com.example.data.AlertUpdateMatcher
import com.example.data.AppRuleEntity
import com.example.data.BundleStatus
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "EufyAlertListener"
private const val MIN_SNAPSHOT_EDGE_PX = 128
private const val POST_SETTLE_GRACE_MS = 150L
private const val MAX_PENDING_WAIT_LOOPS = 16 // up to ~8s waiting for in-flight settles

class AlertFoldNotificationListener : NotificationListenerService() {

    private data class PendingCapture(
        val notifKey: String,
        val sourcePkg: String,
        val extracted: ExtractedSnapshot,
        val postedAtMillis: Long,
        val receivedAtMillis: Long,
        @Volatile var settleWindowMs: Long,
        @Volatile var job: Job? = null
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingCaptures = ConcurrentHashMap<String, PendingCapture>()
    private val windowFinalizeJobs = ConcurrentHashMap<String, Job>()
    private val selfDismissedAtMillis = ConcurrentHashMap<String, Long>()
    private val bundleMutex = Mutex()
    private val postedBundleIds = ConcurrentHashMap.newKeySet<String>()

    private lateinit var repository: AlertBundlerRepository
    private lateinit var prefsRepository: UserPreferencesRepository
    private lateinit var notificationPublisher: LocalNotificationPublisher

    companion object {
        @Volatile
        private var instanceRef: WeakReference<AlertFoldNotificationListener>? = null

        /**
         * Safely dismisses the specified original notification keys if the listener is connected.
         * Called only after a bundled summary notification has been successfully posted.
         */
        fun dismissOriginalsIfConnected(sourceKeys: List<String>) {
            val service = instanceRef?.get() ?: return
            val uniqueKeys = sourceKeys.filter { it.isNotBlank() }.distinct()
            if (uniqueKeys.isEmpty()) return
            service.serviceScope.launch {
                service.dismissSourceKeys(uniqueKeys)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
        val db = AlertFoldDatabase.getInstance(applicationContext)
        repository = AlertBundlerRepository(db)
        prefsRepository = UserPreferencesRepository(applicationContext)
        notificationPublisher = LocalNotificationPublisher(applicationContext)
        serviceScope.launch {
            repository.ensureSeeded()
            rescheduleOpenBundles()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef = WeakReference(this)
        serviceScope.launch {
            repository.ensureSeeded()
            rescheduleOpenBundles()
        }
    }

    override fun onDestroy() {
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        pendingCaptures.values.forEach { it.job?.cancel() }
        pendingCaptures.clear()
        windowFinalizeJobs.values.forEach { it.cancel() }
        windowFinalizeJobs.clear()
        selfDismissedAtMillis.clear()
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
        val nowMillis = System.currentTimeMillis()
        val postedAtMillis = statusBarNotif.postTime.takeIf { it > 0L } ?: nowMillis
        val extracted = extractNotificationSnapshot(statusBarNotif)

        val previous = pendingCaptures.remove(notifKey)
        previous?.job?.cancel()

        // If an earlier alert using the same notification key is still waiting to settle,
        // decide whether this is an update to that exact alert (e.g. thumbnail backfill)
        // or a distinct new alert that replaced the slot.
        val isSamePendingAlert = previous != null && AlertUpdateMatcher.isSameAlert(
            existingTitle = previous.extracted.title,
            existingCaption = previous.extracted.caption,
            existingTimestampMillis = previous.postedAtMillis,
            existingHasImage = previous.extracted.hasSnapshotImage,
            incomingTitle = extracted.title,
            incomingCaption = extracted.caption,
            incomingTimestampMillis = postedAtMillis,
            incomingHasImage = extracted.hasSnapshotImage,
            updateWindowMs = previous.settleWindowMs
        )

        val effectiveExtracted = if (isSamePendingAlert && previous != null) {
            extracted.copy(
                title = extracted.title.ifBlank { previous.extracted.title },
                caption = extracted.caption.ifBlank { previous.extracted.caption },
                searchText = listOf(previous.extracted.searchText, extracted.searchText)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" "),
                bitmap = if (extracted.hasSnapshotImage) {
                    extracted.bitmap
                } else {
                    extracted.bitmap ?: previous.extracted.bitmap
                },
                hasSnapshotImage = extracted.hasSnapshotImage || previous.extracted.hasSnapshotImage,
                contentIntent = extracted.contentIntent ?: previous.extracted.contentIntent
            )
        } else {
            extracted
        }

        // Preserve the displaced distinct alert by flushing it immediately instead of dropping it.
        val displacedCapture = if (previous != null && !isSamePendingAlert) previous else null

        val pending = PendingCapture(
            notifKey = notifKey,
            sourcePkg = sourcePkg,
            extracted = effectiveExtracted,
            postedAtMillis = postedAtMillis,
            receivedAtMillis = nowMillis,
            settleWindowMs = AlertUpdateMatcher.DEFAULT_UPDATE_WINDOW_MS
        )

        val job = serviceScope.launch {
            try {
                val rule = repository.getEnabledRuleForPackage(sourcePkg)
                val prefs = prefsRepository.preferences.first()
                val sameAlertWindowMs = AlertUpdateMatcher.updateWindowForSettle(prefs.thumbnailSettleSeconds)

                if (displacedCapture != null && rule != null) {
                    Log.i(
                        TAG,
                        "Distinct alert reused key=$notifKey; flushing displaced alert title=\"${displacedCapture.extracted.title}\" before new alert title=\"${effectiveExtracted.title}\""
                    )
                    captureAndScheduleWindow(
                        rule = rule,
                        sourceKey = displacedCapture.notifKey,
                        sourcePkg = displacedCapture.sourcePkg,
                        title = displacedCapture.extracted.title,
                        caption = displacedCapture.extracted.caption,
                        searchText = displacedCapture.extracted.searchText,
                        bitmap = displacedCapture.extracted.bitmap,
                        contentIntent = displacedCapture.extracted.contentIntent,
                        postedAtMillis = displacedCapture.postedAtMillis,
                        sameAlertWindowMs = sameAlertWindowMs,
                        pendingToRemove = displacedCapture
                    )
                }

                if (rule == null) return@launch

                // Refresh settle window based on user's preference for subsequent updates on this slot.
                pending.settleWindowMs = sameAlertWindowMs

                // If a rich snapshot image hasn't arrived yet, wait up to thumbnailSettleSeconds
                // (default 5s). If an update with a picture arrives sooner, onNotificationPosted
                // cancels this wait and captures immediately.
                if (!effectiveExtracted.hasSnapshotImage) {
                    val waitMs = prefs.thumbnailSettleSeconds.coerceIn(1, 15) * 1000L
                    delay(waitMs)
                }

                captureAndScheduleWindow(
                    rule = rule,
                    sourceKey = notifKey,
                    sourcePkg = sourcePkg,
                    title = effectiveExtracted.title,
                    caption = effectiveExtracted.caption,
                    searchText = effectiveExtracted.searchText,
                    bitmap = effectiveExtracted.bitmap,
                    contentIntent = effectiveExtracted.contentIntent,
                    postedAtMillis = postedAtMillis,
                    sameAlertWindowMs = sameAlertWindowMs,
                    pendingToRemove = pending
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "Error handling notification key=$notifKey pkg=$sourcePkg", e)
            } finally {
                pendingCaptures.computeIfPresent(notifKey) { _, current ->
                    if (current === pending) null else current
                }
            }
        }
        pending.job = job
        pendingCaptures[notifKey] = pending
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        handleNotificationRemoved(sbn, reason = -1)
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification?,
        rankingMap: RankingMap?,
        reason: Int
    ) {
        handleNotificationRemoved(sbn, reason = reason)
    }

    private fun handleNotificationRemoved(sbn: StatusBarNotification?, reason: Int) {
        val statusBarNotif = sbn ?: return
        val key = statusBarNotif.key

        // If the user swiped away (or cleared all) our own summary notification during either
        // the initial collection window or the follow-up window, close both windows so later
        // alerts start fresh and never resurrect the dismissed card.
        if (statusBarNotif.packageName == applicationContext.packageName) {
            val isUserDismiss = reason == REASON_CANCEL || reason == REASON_CANCEL_ALL
            if (isUserDismiss) {
                val notifId = statusBarNotif.id
                serviceScope.launch {
                    val closedIds = repository.closeExtendWindowForNotificationId(notifId)
                    closedIds.forEach { id ->
                        windowFinalizeJobs.remove(id)?.cancel()
                        postedBundleIds.remove(id)
                    }
                    Log.i(TAG, "User dismissed summary notifId=$notifId (reason=$reason); closed bundles=$closedIds.")
                }
            }
            return
        }

        // Ignore removals triggered by our own listener cancelNotification() calls.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            (reason == REASON_LISTENER_CANCEL || reason == REASON_LISTENER_CANCEL_ALL)
        ) {
            return
        }

        val pending = pendingCaptures[key] ?: return
        val dismissedAt = selfDismissedAtMillis[key]
        if (dismissedAt != null &&
            System.currentTimeMillis() - dismissedAt < 2_500L &&
            pending.receivedAtMillis >= dismissedAt - 500L
        ) {
            // Our own dismissal of an earlier alert fired after a fresh alert reused this key.
            return
        }
        pendingCaptures.remove(key)?.job?.cancel()
    }

    private suspend fun captureAndScheduleWindow(
        rule: AppRuleEntity,
        sourceKey: String,
        sourcePkg: String,
        title: String,
        caption: String,
        searchText: String,
        bitmap: Bitmap?,
        contentIntent: android.app.PendingIntent?,
        postedAtMillis: Long,
        sameAlertWindowMs: Long = AlertUpdateMatcher.DEFAULT_UPDATE_WINDOW_MS,
        pendingToRemove: PendingCapture? = null
    ) {
        val savedImageRef = if (bitmap != null) {
            ImageUtils.savePrivateThumbnail(applicationContext, bitmap).orEmpty()
        } else {
            ""
        }

        val prefs = prefsRepository.preferences.first()
        val captureResult = bundleMutex.withLock {
            val result = repository.recordLiveNotification(
                rule = rule,
                sourceKey = sourceKey,
                title = title,
                caption = caption,
                searchText = searchText,
                imageRef = savedImageRef,
                postedAtMillis = postedAtMillis,
                sameAlertWindowMs = sameAlertWindowMs,
                continueWindowSeconds = prefs.continueBundleWindowSeconds
            )
            // Link the copied PendingIntent to the exact Room event ID returned (never via
            // sourceKey lookup, which can collide when an app reuses its notification ID).
            EventActionVault.bindToEventId(
                eventId = result.eventId,
                sourceKey = sourceKey,
                contentIntent = contentIntent,
                packageName = sourcePkg
            )
            result
        }
        val updatedBundle = captureResult.bundle

        // Remove ONLY this exact settled capture from pendingCaptures before dismissing
        // originals so its own original notification can be cleared without ever removing
        // a newer capture that reused the same notification key.
        if (pendingToRemove != null) {
            pendingCaptures.computeIfPresent(sourceKey) { _, current ->
                if (current === pendingToRemove) null else current
            }
        }

        Log.i(
            TAG,
            "Captured alert eventId=${captureResult.eventId} isUpdate=${captureResult.isUpdate} extended=${captureResult.wasExtended} key=$sourceKey bundle=${updatedBundle.bundle.id} count=${updatedBundle.events.size} windowEnds=${updatedBundle.bundle.windowEndsAtMillis} extendUntil=${updatedBundle.bundle.extendUntilMillis}"
        )

        // Publish/update the summarized notification IMMEDIATELY once minEventsToBundle (default 2+)
        // alerts have settled in this bundle, and only dismiss original notifications AFTER the
        // summary notification is confirmed posted to the drawer.
        maybePublishAndDismiss(
            bundleId = updatedBundle.bundle.id,
            forceSilentUpdate = captureResult.wasExtended
        )

        // Only schedule initial window finalization while the bundle is still COLLECTING.
        if (updatedBundle.bundle.status == BundleStatus.COLLECTING) {
            ensureWindowFinalizerScheduled(
                bundleId = updatedBundle.bundle.id,
                sourcePkg = sourcePkg,
                windowEndsAtMillis = updatedBundle.bundle.windowEndsAtMillis
            )
        }
    }

    private suspend fun rescheduleOpenBundles() {
        runCatching {
            val prefs = prefsRepository.preferences.first()
            val removedIds = repository.pruneOldBundles(prefs.autoDeleteDays)
            if (removedIds.isNotEmpty()) {
                removedIds.forEach { notificationPublisher.cancelBundleNotification(it) }
                ImageUtils.pruneUnusedThumbnails(applicationContext, repository.getAllReferencedImageRefs())
                EventActionVault.pruneTo(repository.getAllEventIds(), repository.getAllSourceKeys())
                Log.i(TAG, "Auto-deleted ${removedIds.size} expired bundle(s) (retention=${prefs.autoDeleteDays}d).")
            }
        }
        val openBundles = runCatching { repository.getCollectingBundlesSnapshot() }.getOrDefault(emptyList())
        openBundles.forEach { item ->
            // If an open bundle already reached the threshold while the service restarted, post it now.
            maybePublishAndDismiss(item.bundle.id)
            ensureWindowFinalizerScheduled(
                bundleId = item.bundle.id,
                sourcePkg = item.bundle.packageName,
                windowEndsAtMillis = item.bundle.windowEndsAtMillis
            )
        }
    }

    private fun ensureWindowFinalizerScheduled(
        bundleId: String,
        sourcePkg: String,
        windowEndsAtMillis: Long
    ) {
        if (windowFinalizeJobs[bundleId]?.isActive == true) return

        val job = serviceScope.launch {
            try {
                val delayMs = (windowEndsAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                if (delayMs > 0L) {
                    delay(delayMs)
                }

                // Wait briefly for any alert from this app that is currently finishing its thumbnail settle.
                var loops = 0
                while (loops < MAX_PENDING_WAIT_LOOPS && hasPendingSettleForPackage(sourcePkg)) {
                    delay(500L)
                    loops++
                }

                finalizeBundleAndNotify(bundleId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "Error finalizing bundle=$bundleId", e)
            } finally {
                windowFinalizeJobs.remove(bundleId)
            }
        }
        windowFinalizeJobs[bundleId] = job
    }

    private fun hasPendingSettleForPackage(packageName: String): Boolean {
        return pendingCaptures.values.any { pending ->
            pending.sourcePkg.equals(packageName, ignoreCase = true) && pending.job?.isActive == true
        }
    }

    private suspend fun maybePublishAndDismiss(
        bundleId: String,
        forceSilentUpdate: Boolean = false
    ) {
        val current = bundleMutex.withLock {
            repository.getBundleWithEvents(bundleId)
        } ?: return
        val rule = repository.getRule(current.bundle.ruleId)
        val prefs = prefsRepository.preferences.first()
        val minNeeded = rule?.minEventsToBundle?.coerceAtLeast(1) ?: 2
        val autoNotifyRule = rule?.autoNotify ?: true

        val shouldPostSummary = autoNotifyRule &&
            prefs.autoNotifyEnabled &&
            current.events.size >= minNeeded

        if (!shouldPostSummary) {
            Log.i(
                TAG,
                "Bundle $bundleId has ${current.events.size} alert(s) (needs $minNeeded, autoNotifyRule=$autoNotifyRule, global=${prefs.autoNotifyEnabled}); keeping original notification(s) visible."
            )
            return
        }

        val isUpdate = !postedBundleIds.add(bundleId) || forceSilentUpdate
        val posted = notificationPublisher.publishBundleNotification(
            item = current,
            silentUpdate = isUpdate,
            maxOtherRows = prefs.maxShadeExtraRows,
            showOverflowLink = prefs.showNotifOverflowLink
        )
        if (!posted) {
            if (!isUpdate) postedBundleIds.remove(bundleId)
            Log.w(
                TAG,
                "Bundle $bundleId summary was NOT posted (${notificationPublisher.getBlockReason() ?: "unknown"}); keeping original notification(s) visible."
            )
            return
        }

        if (prefs.autoDismissOriginals) {
            // Brief grace pause so the summary notification is firmly in the shade before clearing originals.
            delay(POST_SETTLE_GRACE_MS)
            val sourceKeys = current.events.map { it.sourceKey }.filter { it.isNotBlank() }.distinct()
            dismissSourceKeys(sourceKeys)
        }
    }

    private suspend fun finalizeBundleAndNotify(bundleId: String) {
        val prefs = prefsRepository.preferences.first()
        val finalized = bundleMutex.withLock {
            val current = repository.getBundleWithEvents(bundleId) ?: return@withLock null
            // Skip if user already manually folded or dismissed this bundle.
            if (current.bundle.status != BundleStatus.COLLECTING) return@withLock null
            repository.finalizeBundle(
                bundleId = bundleId,
                continueWindowSeconds = prefs.continueBundleWindowSeconds
            )
        } ?: return

        maybePublishAndDismiss(finalized.bundle.id)
        postedBundleIds.remove(bundleId)
    }

    private fun dismissSourceKeys(sourceKeys: List<String>) {
        val now = System.currentTimeMillis()
        sourceKeys.forEach { key ->
            // Never dismiss a notification slot if a newer incoming alert is currently settling on it.
            if (pendingCaptures.containsKey(key)) {
                Log.i(TAG, "Skipping dismiss for key=$key; newer alert is settling on that key.")
                return@forEach
            }
            selfDismissedAtMillis[key] = now
            runCatching {
                cancelNotification(key)
            }.onFailure { err ->
                Log.w(TAG, "Could not dismiss original notification key=$key", err)
            }
        }
    }

    private data class ExtractedSnapshot(
        val title: String,
        val caption: String,
        val searchText: String,
        val bitmap: Bitmap?,
        val hasSnapshotImage: Boolean,
        val contentIntent: android.app.PendingIntent?
    )

    private fun extractNotificationSnapshot(sbn: StatusBarNotification): ExtractedSnapshot {
        val notification = sbn.notification
        val extras = notification.extras
        val contentIntent = notification.contentIntent

        val title = listOfNotNull(
            extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        )
            .map { com.example.data.CameraPriorityMatcher.stripAnkerEufy(it) }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()

        val caption = listOfNotNull(
            extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras?.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
        )
            .map { com.example.data.CameraPriorityMatcher.stripAnkerEufy(it) }
            .firstOrNull { it.isNotEmpty() }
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
                hasSnapshotImage = true,
                contentIntent = contentIntent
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
                hasSnapshotImage = true,
                contentIntent = contentIntent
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
            hasSnapshotImage = looksLikeSnapshot,
            contentIntent = contentIntent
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
