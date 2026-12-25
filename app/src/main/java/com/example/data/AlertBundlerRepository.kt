package com.example.data

import kotlinx.coroutines.flow.Flow
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class LiveCaptureResult(
    val bundle: BundleWithEvents,
    val eventId: String,
    val isUpdate: Boolean,
    val wasExtended: Boolean = false
)

/**
 * Shared rules deciding whether a follow-up notification reusing the same system key
 * (sbn.key) is clearly an update to the same alert (for example, late thumbnail backfill)
 * rather than a brand-new alert replacing the same notification ID slot.
 */
object AlertUpdateMatcher {
    const val DEFAULT_UPDATE_WINDOW_MS = 10_000L
    private const val IDENTICAL_WITH_IMAGES_GRACE_MS = 2_000L
    private val whitespaceRegex = Regex("\\s+")

    fun updateWindowForSettle(settleSeconds: Int): Long =
        ((settleSeconds.coerceIn(1, 15) * 1000L) + 5_000L).coerceAtLeast(DEFAULT_UPDATE_WINDOW_MS)

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(whitespaceRegex, " ")

    fun isSameAlert(
        existingTitle: String,
        existingCaption: String,
        existingTimestampMillis: Long,
        existingHasImage: Boolean,
        incomingTitle: String,
        incomingCaption: String,
        incomingTimestampMillis: Long,
        incomingHasImage: Boolean,
        updateWindowMs: Long = DEFAULT_UPDATE_WINDOW_MS
    ): Boolean {
        val gapMs = abs(incomingTimestampMillis - existingTimestampMillis)
        if (gapMs > updateWindowMs) return false

        val oldTitle = normalize(existingTitle)
        val newTitle = normalize(incomingTitle)
        val oldCaption = normalize(existingCaption)
        val newCaption = normalize(incomingCaption)

        // Different title or caption means a new camera/event reused the same notification slot.
        if (oldTitle != newTitle) return false
        if (oldCaption != newCaption) return false

        // If the existing alert already has a snapshot image and a new alert with its own image
        // arrives more than 2 seconds later, treat it as a separate motion event.
        if (existingHasImage && incomingHasImage && gapMs > IDENTICAL_WITH_IMAGES_GRACE_MS) {
            return false
        }

        // If both have no image and the incoming notification was posted noticeably later,
        // treat it as a new alert rather than a silent refresh of the previous text-only alert.
        if (!existingHasImage && !incomingHasImage && gapMs > IDENTICAL_WITH_IMAGES_GRACE_MS) {
            return false
        }

        return true
    }
}

class AlertBundlerRepository(
    private val database: AlertFoldDatabase
) {
    private val priorityDao = database.cameraPriorityDao()
    private val ruleDao = database.appRuleDao()
    private val bundleDao = database.alertBundleDao()
    private val eventDao = database.cameraEventDao()

    val cameraPriorities: Flow<List<CameraPriorityEntity>> = priorityDao.observePriorities()
    val rules: Flow<List<AppRuleEntity>> = ruleDao.observeRules()
    val activeBundles: Flow<List<BundleWithEvents>> = bundleDao.observeActiveBundles()
    val dismissedBundles: Flow<List<BundleWithEvents>> = bundleDao.observeDismissedBundles()

    /**
     * Seeds only configuration defaults (device title order and starter app rules).
     * Never inserts fictitious events so first launch opens completely clean.
     */
    suspend fun ensureSeeded() {
        if (priorityDao.countPriorities() == 0) {
            priorityDao.upsertPriorities(CameraPriorityMatcher.defaultEntities())
        }
        if (ruleDao.countRules() == 0) {
            ruleDao.upsertRules(defaultRules())
        }
    }

    private fun defaultRules(): List<AppRuleEntity> = listOf(
        AppRuleEntity(
            id = "rule_eufy",
            appName = "Eufy Security",
            packageName = "com.oceanwing.battery.cam",
            iconKey = AppIconKey.EUFY,
            accentHex = 0xFF14C8F8,
            enabled = true,
            windowSeconds = 60,
            minEventsToBundle = 2,
            thumbnailPriority = ThumbnailPriority.PRIORITY_ORDER,
            autoNotify = true
        ),
        AppRuleEntity(
            id = "rule_ring",
            appName = "Ring",
            packageName = "com.ringapp",
            iconKey = AppIconKey.RING,
            accentHex = 0xFF60A5FA,
            enabled = false,
            windowSeconds = 120,
            minEventsToBundle = 2,
            thumbnailPriority = ThumbnailPriority.PRIORITY_ORDER,
            autoNotify = false
        ),
        AppRuleEntity(
            id = "rule_arlo",
            appName = "Arlo",
            packageName = "com.arlo.app",
            iconKey = AppIconKey.ARLO,
            accentHex = 0xFF34D399,
            enabled = false,
            windowSeconds = 90,
            minEventsToBundle = 3,
            thumbnailPriority = ThumbnailPriority.LATEST,
            autoNotify = false
        )
    )

    // --- Device Title Priority CRUD & Reordering ---

    suspend fun addCameraTitle(title: String): Boolean {
        val cleaned = title.trim()
        if (cleaned.isEmpty()) return false
        val current = priorityDao.getPrioritiesSnapshot()
        if (current.any { it.title.equals(cleaned, ignoreCase = true) }) return false
        val nextOrder = (current.maxOfOrNull { it.sortOrder } ?: -1) + 1
        priorityDao.upsertPriority(
            CameraPriorityEntity(
                id = "cam_${UUID.randomUUID().toString().take(8)}",
                title = cleaned,
                sortOrder = nextOrder,
                enabled = true
            )
        )
        rerankAllActiveBundles()
        return true
    }

    suspend fun toggleCameraTitleEnabled(item: CameraPriorityEntity) {
        priorityDao.upsertPriority(item.copy(enabled = !item.enabled))
        rerankAllActiveBundles()
    }

    suspend fun moveCameraTitle(id: String, moveUp: Boolean) {
        val current = priorityDao.getPrioritiesSnapshot().sortedBy { it.sortOrder }.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index == -1) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in current.indices) return
        val swapped = current[index]
        current[index] = current[targetIndex]
        current[targetIndex] = swapped
        val normalized = current.mapIndexed { idx, entry -> entry.copy(sortOrder = idx) }
        priorityDao.upsertPriorities(normalized)
        rerankAllActiveBundles()
    }

    suspend fun deleteCameraTitle(id: String) {
        priorityDao.deletePriority(id)
        val remaining = priorityDao.getPrioritiesSnapshot().sortedBy { it.sortOrder }
        priorityDao.upsertPriorities(remaining.mapIndexed { idx, entry -> entry.copy(sortOrder = idx) })
        rerankAllActiveBundles()
    }

    suspend fun resetDefaultCameraTitles() {
        priorityDao.clearAll()
        priorityDao.upsertPriorities(CameraPriorityMatcher.defaultEntities())
        rerankAllActiveBundles()
    }

    suspend fun replaceAllCameraTitles(devices: List<CameraPriorityEntity>) {
        val normalized = devices.mapIndexed { index, item -> item.copy(sortOrder = index) }
        priorityDao.clearAll()
        priorityDao.upsertPriorities(normalized)
        rerankAllActiveBundles()
    }

    suspend fun rerankAllActiveBundles(ignoreManualCover: Boolean = false) {
        val priorities = priorityDao.getPrioritiesSnapshot()
        val active = bundleDao.getActiveBundlesSnapshot()
        active.forEach { item ->
            if (!item.bundle.isManualCover || ignoreManualCover) {
                applyPriorityToBundle(item.bundle.id, priorities, forceClearManual = ignoreManualCover)
            }
        }
    }

    suspend fun applyPriorityToBundle(
        bundleId: String,
        cachedPriorities: List<CameraPriorityEntity>? = null,
        forceClearManual: Boolean = false,
        preserveCollectingStatus: Boolean = false
    ): BundleWithEvents? {
        val item = bundleDao.getBundleWithEvents(bundleId) ?: return null
        if (item.events.isEmpty()) return item
        val priorities = cachedPriorities ?: priorityDao.getPrioritiesSnapshot()
        val rule = ruleDao.getRuleById(item.bundle.ruleId)
        val mode = rule?.thumbnailPriority ?: ThumbnailPriority.PRIORITY_ORDER

        val result = CameraPriorityMatcher.selectCover(item.sortedEvents, priorities, mode)
        eventDao.updateEvents(result.updatedEvents)

        val keepManual = item.bundle.isManualCover && !forceClearManual
        val nextStatus = if (preserveCollectingStatus && item.bundle.status == BundleStatus.COLLECTING) {
            BundleStatus.COLLECTING
        } else {
            BundleStatus.READY
        }
        val winnerEvent = if (keepManual) {
            result.updatedEvents.firstOrNull { it.id == item.bundle.bestEventId }
                ?: result.updatedEvents.firstOrNull { it.id == result.bestEventId }
        } else {
            result.updatedEvents.firstOrNull { it.id == result.bestEventId }
        }
        val winnerTitle = CameraPriorityMatcher.formatHeadlineForBest(winnerEvent)
            .ifBlank { item.bundle.title }
        bundleDao.upsertBundle(
            item.bundle.copy(
                title = winnerTitle,
                status = nextStatus,
                bestEventId = if (keepManual) item.bundle.bestEventId else result.bestEventId,
                isManualCover = keepManual,
                movementSummary = result.movementSummary,
                selectionRationale = if (keepManual) {
                    item.bundle.selectionRationale
                } else {
                    result.selectionRationale
                },
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        return bundleDao.getBundleWithEvents(bundleId)
    }

    // --- App Rules ---

    suspend fun getRule(ruleId: String): AppRuleEntity? = ruleDao.getRuleById(ruleId)

    suspend fun getEnabledRuleForPackage(packageName: String): AppRuleEntity? {
        val target = packageName.trim()
        if (target.isEmpty()) return null
        return ruleDao.getRulesSnapshot().firstOrNull {
            it.enabled && it.packageName.trim().equals(target, ignoreCase = true)
        }
    }

    suspend fun upsertRule(rule: AppRuleEntity) {
        ruleDao.upsertRule(rule)
        rerankAllActiveBundles(ignoreManualCover = false)
    }

    suspend fun deleteRule(ruleId: String) {
        ruleDao.deleteRule(ruleId)
    }

    // --- Bundles & Events ---

    suspend fun getBundleWithEvents(bundleId: String): BundleWithEvents? =
        bundleDao.getBundleWithEvents(bundleId)

    suspend fun addEventToBundleWindow(
        rule: AppRuleEntity,
        titleHint: String,
        cameraZone: String,
        caption: String,
        imageRef: String,
        nowMillis: Long = System.currentTimeMillis()
    ): BundleWithEvents {
        val openBundle = bundleDao.findOpenCollectingBundle(rule.id, nowMillis)
        val bundle = if (openBundle != null) {
            openBundle.copy(
                updatedAtMillis = nowMillis,
                title = titleHint.ifBlank { openBundle.title }
            ).also { bundleDao.upsertBundle(it) }
        } else {
            val newId = "bundle_${UUID.randomUUID().toString().take(8)}"
            AlertBundleEntity(
                id = newId,
                ruleId = rule.id,
                appName = rule.appName,
                packageName = rule.packageName,
                iconKey = rule.iconKey,
                accentHex = rule.accentHex,
                title = titleHint.ifBlank { "${rule.appName} Motion Burst" },
                movementSummary = "Collecting alerts within ${rule.windowSeconds}s window…",
                selectionRationale = "Choosing highest-priority device title as alerts arrive…",
                status = BundleStatus.COLLECTING,
                windowSeconds = rule.windowSeconds,
                windowEndsAtMillis = nowMillis + rule.windowSeconds * 1000L,
                startedAtMillis = nowMillis,
                updatedAtMillis = nowMillis,
                isExpanded = false,
                notificationId = safeNotificationId(newId)
            ).also { bundleDao.upsertBundle(it) }
        }

        val event = CameraEventEntity(
            id = "ev_${UUID.randomUUID().toString().take(8)}",
            bundleId = bundle.id,
            cameraZone = cameraZone,
            caption = caption,
            imageRef = imageRef,
            capturedAtMillis = nowMillis
        )
        eventDao.insertEvent(event)

        val priorities = priorityDao.getPrioritiesSnapshot()
        val updatedItem = bundleDao.getBundleWithEvents(bundle.id)!!
        val sel = CameraPriorityMatcher.selectCover(
            updatedItem.sortedEvents,
            priorities,
            rule.thumbnailPriority
        )
        eventDao.updateEvents(sel.updatedEvents)
        bundleDao.upsertBundle(
            updatedItem.bundle.copy(
                bestEventId = sel.bestEventId,
                movementSummary = sel.movementSummary,
                selectionRationale = sel.selectionRationale,
                updatedAtMillis = nowMillis
            )
        )
        return bundleDao.getBundleWithEvents(bundle.id)!!
    }

    /**
     * Records a settled real notification captured by AlertFoldNotificationListener.
     * Only treats a reused system notification key as an in-place update when the existing event
     * belongs to an open COLLECTING bundle AND clearly represents the same alert (same title &
     * caption within the short update window). Otherwise inserts a brand-new event so reused
     * notification IDs still bundle and trigger the drawer summary notification.
     */
    suspend fun recordLiveNotification(
        rule: AppRuleEntity,
        sourceKey: String,
        title: String,
        caption: String,
        searchText: String,
        imageRef: String,
        postedAtMillis: Long,
        sameAlertWindowMs: Long = AlertUpdateMatcher.DEFAULT_UPDATE_WINDOW_MS,
        continueWindowSeconds: Int = 180
    ): LiveCaptureResult {
        val nowMillis = System.currentTimeMillis()
        val extendDurationMs = continueWindowSeconds.coerceIn(60, 600) * 1000L
        val effectiveTitle = title.ifBlank { rule.appName }
        val effectiveCaption = caption.ifBlank { "Notification captured" }

        val existingEvent = if (sourceKey.isNotBlank()) {
            eventDao.findLatestEventBySourceKeyInOpenBundle(sourceKey, nowMillis)
        } else {
            null
        }

        val isSameAlertUpdate = existingEvent != null && AlertUpdateMatcher.isSameAlert(
            existingTitle = existingEvent.cameraZone,
            existingCaption = existingEvent.caption,
            existingTimestampMillis = existingEvent.capturedAtMillis,
            existingHasImage = existingEvent.imageRef.isNotBlank(),
            incomingTitle = effectiveTitle,
            incomingCaption = effectiveCaption,
            incomingTimestampMillis = postedAtMillis,
            incomingHasImage = imageRef.isNotBlank(),
            updateWindowMs = sameAlertWindowMs
        )

        if (existingEvent != null && isSameAlertUpdate) {
            val improvedImage = if (imageRef.isNotBlank()) imageRef else existingEvent.imageRef
            if (imageRef.isNotBlank() && existingEvent.imageRef.isNotBlank() && existingEvent.imageRef != imageRef) {
                ImageUtils.deletePrivateThumbnail(existingEvent.imageRef)
            }
            val mergedSearch = listOf(existingEvent.searchText, searchText)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" ")
            eventDao.updateEvent(
                existingEvent.copy(
                    cameraZone = title.ifBlank { existingEvent.cameraZone },
                    caption = caption.ifBlank { existingEvent.caption },
                    imageRef = improvedImage,
                    searchText = mergedSearch
                )
            )
            val bundle = bundleDao.getBundleWithEvents(existingEvent.bundleId)
            if (bundle != null) {
                val updated = applyPriorityToBundle(
                    bundleId = bundle.bundle.id,
                    preserveCollectingStatus = true
                ) ?: bundle
                return LiveCaptureResult(
                    bundle = updated,
                    eventId = existingEvent.id,
                    isUpdate = true,
                    wasExtended = bundle.bundle.status == BundleStatus.READY
                )
            }
        }

        val isRealNotification = sourceKey.isNotBlank()
        val openBundle = if (isRealNotification) {
            bundleDao.findOpenCollectingRealBundle(rule.id, nowMillis)
        } else {
            bundleDao.findOpenCollectingSimulatedBundle(rule.id, nowMillis)
        }
        val extendableBundle = if (openBundle == null) {
            if (isRealNotification) {
                bundleDao.findExtendableRealBundle(rule.id, nowMillis)
            } else {
                bundleDao.findExtendableSimulatedBundle(rule.id, nowMillis)
            }
        } else null
        val wasExtended = extendableBundle != null

        val targetBundle = openBundle ?: extendableBundle
        val existingBundleWithEvents = targetBundle?.let { bundleDao.getBundleWithEvents(it.id) }
        val existingMaxWave = existingBundleWithEvents?.events?.maxOfOrNull { it.waveNumber } ?: 0
        val existingLastEventAt = existingBundleWithEvents?.events?.maxOfOrNull { it.capturedAtMillis } ?: 0L
        val waveGapMs = rule.windowSeconds.coerceAtLeast(30) * 1000L
        val nextWaveNumber = when {
            extendableBundle == null -> existingMaxWave
            existingLastEventAt == 0L -> existingMaxWave
            postedAtMillis - existingLastEventAt > waveGapMs -> existingMaxWave + 1
            existingMaxWave == 0 && extendableBundle.windowEndsAtMillis > 0L && postedAtMillis >= extendableBundle.windowEndsAtMillis -> existingMaxWave + 1
            else -> existingMaxWave
        }
        val extendAnchorMillis = minOf(maxOf(existingLastEventAt, postedAtMillis), nowMillis)

        val bundle = when {
            openBundle != null -> {
                openBundle.copy(updatedAtMillis = nowMillis).also { bundleDao.upsertBundle(it) }
            }
            extendableBundle != null -> {
                extendableBundle.copy(
                    updatedAtMillis = nowMillis,
                    extendUntilMillis = extendAnchorMillis + extendDurationMs
                ).also { bundleDao.upsertBundle(it) }
            }
            else -> {
                val newId = "bundle_${UUID.randomUUID().toString().take(8)}"
                AlertBundleEntity(
                    id = newId,
                    ruleId = rule.id,
                    appName = rule.appName,
                    packageName = rule.packageName,
                    iconKey = rule.iconKey,
                    accentHex = rule.accentHex,
                    title = "${rule.appName} Alert Bundle",
                    movementSummary = "Collecting alerts within ${rule.windowSeconds}s window…",
                    selectionRationale = "Choosing highest-priority device title as alerts arrive…",
                    status = BundleStatus.COLLECTING,
                    windowSeconds = rule.windowSeconds,
                    windowEndsAtMillis = nowMillis + rule.windowSeconds * 1000L,
                    startedAtMillis = postedAtMillis,
                    updatedAtMillis = nowMillis,
                    isExpanded = false,
                    notificationId = safeNotificationId(newId),
                    extendUntilMillis = 0L
                ).also { bundleDao.upsertBundle(it) }
            }
        }

        val event = CameraEventEntity(
            id = "ev_${UUID.randomUUID().toString().take(8)}",
            bundleId = bundle.id,
            cameraZone = effectiveTitle,
            caption = effectiveCaption,
            imageRef = imageRef,
            capturedAtMillis = postedAtMillis,
            sourceKey = sourceKey,
            searchText = searchText,
            waveNumber = nextWaveNumber
        )
        eventDao.insertEvent(event)

        val priorities = priorityDao.getPrioritiesSnapshot()
        val updatedItem = bundleDao.getBundleWithEvents(bundle.id)!!
        val sel = CameraPriorityMatcher.selectCover(
            updatedItem.sortedEvents,
            priorities,
            rule.thumbnailPriority
        )
        eventDao.updateEvents(sel.updatedEvents)
        val winnerEvent = sel.updatedEvents.firstOrNull { it.id == sel.bestEventId }
        val dynamicTitle = CameraPriorityMatcher.formatHeadlineForBest(winnerEvent)
            .ifBlank { title.ifBlank { rule.appName } }
        val latestEventAt = updatedItem.events.maxOfOrNull { it.capturedAtMillis } ?: nowMillis
        val finalExtendAnchor = minOf(latestEventAt, nowMillis)
        bundleDao.upsertBundle(
            updatedItem.bundle.copy(
                title = dynamicTitle,
                bestEventId = sel.bestEventId,
                movementSummary = sel.movementSummary,
                selectionRationale = sel.selectionRationale,
                updatedAtMillis = nowMillis,
                extendUntilMillis = if (wasExtended) {
                    finalExtendAnchor + extendDurationMs
                } else {
                    updatedItem.bundle.extendUntilMillis
                }
            )
        )
        return LiveCaptureResult(
            bundle = bundleDao.getBundleWithEvents(bundle.id)!!,
            eventId = event.id,
            isUpdate = false,
            wasExtended = wasExtended
        )
    }

    suspend fun getCollectingBundlesSnapshot(): List<BundleWithEvents> =
        bundleDao.getCollectingBundlesSnapshot()

    /**
     * Marks a collecting bundle READY, starts the sliding follow-up window (default 3 min),
     * and re-runs device title priority across all collected events.
     */
    suspend fun finalizeBundle(bundleId: String, continueWindowSeconds: Int = 180): BundleWithEvents? {
        val item = bundleDao.getBundleWithEvents(bundleId) ?: return null
        if (item.events.isEmpty()) return item
        val rule = ruleDao.getRuleById(item.bundle.ruleId)
        val priorities = priorityDao.getPrioritiesSnapshot()
        val mode = rule?.thumbnailPriority ?: ThumbnailPriority.PRIORITY_ORDER
        val sel = CameraPriorityMatcher.selectCover(item.sortedEvents, priorities, mode)
        eventDao.updateEvents(sel.updatedEvents)

        val nowMillis = System.currentTimeMillis()
        val extendDurationMs = continueWindowSeconds.coerceIn(60, 600) * 1000L
        val lastEventAt = item.events.maxOfOrNull { it.capturedAtMillis } ?: nowMillis
        val anchorMillis = minOf(lastEventAt, nowMillis)
        val keepManual = item.bundle.isManualCover
        val resolvedBestId = if (keepManual) item.bundle.bestEventId else sel.bestEventId
        val winnerEvent = sel.updatedEvents.firstOrNull { it.id == resolvedBestId }
        val dynamicTitle = CameraPriorityMatcher.formatHeadlineForBest(winnerEvent)
            .ifBlank { item.bundle.title }
        bundleDao.upsertBundle(
            item.bundle.copy(
                title = dynamicTitle,
                status = BundleStatus.READY,
                bestEventId = resolvedBestId,
                movementSummary = sel.movementSummary,
                selectionRationale = if (keepManual) {
                    item.bundle.selectionRationale
                } else {
                    sel.selectionRationale
                },
                updatedAtMillis = nowMillis,
                extendUntilMillis = anchorMillis + extendDurationMs
            )
        )
        return bundleDao.getBundleWithEvents(bundleId)
    }

    suspend fun findEventBySourceKey(sourceKey: String): CameraEventEntity? {
        if (sourceKey.isBlank()) return null
        return eventDao.findBySourceKey(sourceKey)
    }

    suspend fun getAllEventIds(): Set<String> = eventDao.getAllEventIds().toSet()

    suspend fun getAllSourceKeys(): Set<String> = eventDao.getAllSourceKeys().toSet()

    suspend fun getAllReferencedImageRefs(): Set<String> = eventDao.getAllImageRefs().toSet()

    suspend fun createBundleFromImages(
        rule: AppRuleEntity,
        title: String,
        frames: List<Triple<String, String, String>>,
        nowMillis: Long = System.currentTimeMillis(),
        continueWindowSeconds: Int = 180
    ): BundleWithEvents {
        val extendDurationMs = continueWindowSeconds.coerceIn(60, 600) * 1000L
        val priorities = priorityDao.getPrioritiesSnapshot()

        // Stack simulated bursts only with other simulated bundles (blank sourceKey) for the
        // same rule inside the keep-adding window; never merge with real notifications.
        val openBundle = bundleDao.findOpenCollectingSimulatedBundle(rule.id, nowMillis)
            ?: bundleDao.findExtendableSimulatedBundle(rule.id, nowMillis)
        val existingBundleWithEvents = openBundle?.let { bundleDao.getBundleWithEvents(it.id) }

        if (existingBundleWithEvents != null) {
            val targetId = existingBundleWithEvents.bundle.id
            val nextWave = (existingBundleWithEvents.events.maxOfOrNull { it.waveNumber } ?: 0) + 1
            val lastExistingTs = existingBundleWithEvents.events.maxOfOrNull { it.capturedAtMillis } ?: nowMillis
            val baseStart = maxOf(nowMillis, lastExistingTs + 1_000L)
            val newEvents = frames.mapIndexed { index, (zone, caption, imageRef) ->
                CameraEventEntity(
                    id = "ev_${UUID.randomUUID().toString().take(8)}",
                    bundleId = targetId,
                    cameraZone = zone,
                    caption = caption,
                    imageRef = imageRef,
                    capturedAtMillis = baseStart + index * 1_000L,
                    waveNumber = nextWave
                )
            }
            eventDao.insertEvents(newEvents)
            val combinedEvents = existingBundleWithEvents.events + newEvents
            val sel = CameraPriorityMatcher.selectCover(combinedEvents, priorities, rule.thumbnailPriority)
            eventDao.updateEvents(sel.updatedEvents)
            val keepManual = existingBundleWithEvents.bundle.isManualCover
            val resolvedBestId = if (keepManual) existingBundleWithEvents.bundle.bestEventId else sel.bestEventId
            val winnerEvent = sel.updatedEvents.firstOrNull { it.id == resolvedBestId }
            val bundleTitle = CameraPriorityMatcher.formatHeadlineForBest(winnerEvent)
                .ifBlank { existingBundleWithEvents.bundle.title }
            val latestEventMillis = newEvents.maxOfOrNull { it.capturedAtMillis } ?: baseStart
            bundleDao.upsertBundle(
                existingBundleWithEvents.bundle.copy(
                    title = bundleTitle,
                    status = BundleStatus.READY,
                    movementSummary = sel.movementSummary,
                    selectionRationale = if (keepManual) {
                        existingBundleWithEvents.bundle.selectionRationale
                    } else {
                        sel.selectionRationale
                    },
                    bestEventId = resolvedBestId,
                    updatedAtMillis = latestEventMillis,
                    extendUntilMillis = latestEventMillis + extendDurationMs
                )
            )
            return bundleDao.getBundleWithEvents(targetId)!!
        }

        val newId = "bundle_${UUID.randomUUID().toString().take(8)}"
        val rawEvents = frames.mapIndexed { index, (zone, caption, imageRef) ->
            CameraEventEntity(
                id = "ev_${UUID.randomUUID().toString().take(8)}",
                bundleId = newId,
                cameraZone = zone,
                caption = caption,
                imageRef = imageRef,
                capturedAtMillis = nowMillis + index * 1_000L,
                waveNumber = 0
            )
        }
        val sel = CameraPriorityMatcher.selectCover(rawEvents, priorities, rule.thumbnailPriority)
        val winnerEvent = sel.updatedEvents.firstOrNull { it.id == sel.bestEventId }
        val bundleTitle = CameraPriorityMatcher.formatHeadlineForBest(winnerEvent).ifBlank { title }
        val latestEventMillis = rawEvents.maxOfOrNull { it.capturedAtMillis } ?: nowMillis
        val bundle = AlertBundleEntity(
            id = newId,
            ruleId = rule.id,
            appName = rule.appName,
            packageName = rule.packageName,
            iconKey = rule.iconKey,
            accentHex = rule.accentHex,
            title = bundleTitle,
            movementSummary = sel.movementSummary,
            selectionRationale = sel.selectionRationale,
            status = BundleStatus.READY,
            windowSeconds = rule.windowSeconds,
            windowEndsAtMillis = nowMillis,
            startedAtMillis = nowMillis,
            updatedAtMillis = latestEventMillis,
            bestEventId = sel.bestEventId,
            isExpanded = false,
            notificationId = safeNotificationId(newId),
            extendUntilMillis = latestEventMillis + extendDurationMs
        )
        bundleDao.upsertBundle(bundle)
        eventDao.insertEvents(sel.updatedEvents)
        return bundleDao.getBundleWithEvents(newId)!!
    }

    suspend fun setManualCover(bundleId: String, eventId: String) {
        val existing = bundleDao.getBundleWithEvents(bundleId)?.bundle ?: return
        bundleDao.upsertBundle(
            existing.copy(
                bestEventId = eventId,
                isManualCover = true,
                selectionRationale = "Manually pinned as cover thumbnail from the timeline.",
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun setExpanded(bundleId: String, expanded: Boolean) {
        bundleDao.setExpanded(bundleId, expanded)
    }

    suspend fun setShadeExpanded(bundleId: String, expanded: Boolean): BundleWithEvents? {
        bundleDao.setShadeExpanded(bundleId, expanded)
        return bundleDao.getBundleWithEvents(bundleId)
    }

    suspend fun toggleShadeExpanded(bundleId: String): BundleWithEvents? {
        val current = bundleDao.getBundleWithEvents(bundleId) ?: return null
        val next = !current.bundle.isShadeExpanded
        bundleDao.setShadeExpanded(bundleId, next)
        return bundleDao.getBundleWithEvents(bundleId)
    }

    suspend fun closeExtendWindowForNotificationId(notificationId: Int): List<String> {
        if (notificationId == 0) return emptyList()
        val ids = bundleDao.getActiveBundleIdsByNotificationId(notificationId)
        bundleDao.closeExtendWindowByNotificationId(notificationId)
        return ids
    }

    suspend fun dismissBundle(bundleId: String) {
        bundleDao.dismissBundleAndCloseExtend(bundleId)
    }

    suspend fun restoreBundle(bundleId: String) {
        bundleDao.setStatus(bundleId, BundleStatus.READY)
    }

    suspend fun clearDismissedHistory() {
        bundleDao.deleteDismissedBundles()
    }

    suspend fun clearActiveBundles(): List<Int> {
        val activeIds = bundleDao.getActiveBundlesSnapshot().map { it.bundle.notificationId }
        bundleDao.deleteAllActiveBundles()
        return activeIds
    }

    suspend fun pruneOldBundles(retentionDays: Int): List<Int> {
        if (retentionDays <= 0) return emptyList()
        val nowMillis = System.currentTimeMillis()
        val cutoffMillis = nowMillis - retentionDays.toLong() * 86_400_000L
        val notifIds = bundleDao.getNotificationIdsOlderThan(cutoffMillis, nowMillis)
        if (notifIds.isNotEmpty()) {
            bundleDao.deleteBundlesOlderThan(cutoffMillis, nowMillis)
        }
        return notifIds
    }

    private fun safeNotificationId(bundleId: String): Int =
        (abs(bundleId.hashCode() and 0x7FFFFFFF)).coerceAtLeast(1000)
}
