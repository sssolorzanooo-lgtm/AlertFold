package com.example.data

import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.math.abs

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
        bundleDao.upsertBundle(
            item.bundle.copy(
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
                isExpanded = true,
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
     * If the same system notification key was already captured, updates its title/caption/thumbnail
     * in place instead of creating a duplicate timeline row.
     */
    suspend fun recordLiveNotification(
        rule: AppRuleEntity,
        sourceKey: String,
        title: String,
        caption: String,
        searchText: String,
        imageRef: String,
        postedAtMillis: Long
    ): BundleWithEvents {
        val existingEvent = if (sourceKey.isNotBlank()) eventDao.findBySourceKey(sourceKey) else null
        if (existingEvent != null) {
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
                return applyPriorityToBundle(
                    bundleId = bundle.bundle.id,
                    preserveCollectingStatus = true
                ) ?: bundle
            }
        }

        val nowMillis = System.currentTimeMillis()
        val openBundle = bundleDao.findOpenCollectingBundle(rule.id, nowMillis)
        val bundle = if (openBundle != null) {
            openBundle.copy(updatedAtMillis = nowMillis).also { bundleDao.upsertBundle(it) }
        } else {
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
                notificationId = safeNotificationId(newId)
            ).also { bundleDao.upsertBundle(it) }
        }

        val event = CameraEventEntity(
            id = "ev_${UUID.randomUUID().toString().take(8)}",
            bundleId = bundle.id,
            cameraZone = title.ifBlank { rule.appName },
            caption = caption.ifBlank { "Notification captured" },
            imageRef = imageRef,
            capturedAtMillis = postedAtMillis,
            sourceKey = sourceKey,
            searchText = searchText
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
        val distinctCount = updatedItem.events.size
        val dynamicTitle = if (distinctCount >= rule.minEventsToBundle) {
            "${rule.appName} · $distinctCount alerts folded"
        } else {
            title.ifBlank { "${rule.appName} Alert" }
        }
        bundleDao.upsertBundle(
            updatedItem.bundle.copy(
                title = dynamicTitle,
                bestEventId = sel.bestEventId,
                movementSummary = sel.movementSummary,
                selectionRationale = sel.selectionRationale,
                updatedAtMillis = nowMillis
            )
        )
        return bundleDao.getBundleWithEvents(bundle.id)!!
    }

    suspend fun getCollectingBundlesSnapshot(): List<BundleWithEvents> =
        bundleDao.getCollectingBundlesSnapshot()

    /**
     * Marks a collecting bundle READY and re-runs device title priority across all collected events.
     */
    suspend fun finalizeBundle(bundleId: String): BundleWithEvents? {
        val item = bundleDao.getBundleWithEvents(bundleId) ?: return null
        if (item.events.isEmpty()) return item
        val rule = ruleDao.getRuleById(item.bundle.ruleId)
        val priorities = priorityDao.getPrioritiesSnapshot()
        val mode = rule?.thumbnailPriority ?: ThumbnailPriority.PRIORITY_ORDER
        val sel = CameraPriorityMatcher.selectCover(item.sortedEvents, priorities, mode)
        eventDao.updateEvents(sel.updatedEvents)

        val minNeeded = rule?.minEventsToBundle?.coerceAtLeast(1) ?: 2
        val dynamicTitle = if (item.events.size >= minNeeded) {
            "${item.bundle.appName} · ${item.events.size} alerts folded"
        } else {
            item.bestEvent?.cameraZone?.ifBlank { item.bundle.title } ?: item.bundle.title
        }
        val keepManual = item.bundle.isManualCover
        bundleDao.upsertBundle(
            item.bundle.copy(
                title = dynamicTitle,
                status = BundleStatus.READY,
                bestEventId = if (keepManual) item.bundle.bestEventId else sel.bestEventId,
                movementSummary = sel.movementSummary,
                selectionRationale = if (keepManual) {
                    item.bundle.selectionRationale
                } else {
                    sel.selectionRationale
                },
                updatedAtMillis = System.currentTimeMillis()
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
        nowMillis: Long = System.currentTimeMillis()
    ): BundleWithEvents {
        val newId = "bundle_${UUID.randomUUID().toString().take(8)}"
        val priorities = priorityDao.getPrioritiesSnapshot()
        val rawEvents = frames.mapIndexed { index, (zone, caption, imageRef) ->
            CameraEventEntity(
                id = "ev_${UUID.randomUUID().toString().take(8)}",
                bundleId = newId,
                cameraZone = zone,
                caption = caption,
                imageRef = imageRef,
                capturedAtMillis = nowMillis + index * 4_000L
            )
        }
        val sel = CameraPriorityMatcher.selectCover(rawEvents, priorities, rule.thumbnailPriority)
        val bundle = AlertBundleEntity(
            id = newId,
            ruleId = rule.id,
            appName = rule.appName,
            packageName = rule.packageName,
            iconKey = rule.iconKey,
            accentHex = rule.accentHex,
            title = title,
            movementSummary = sel.movementSummary,
            selectionRationale = sel.selectionRationale,
            status = BundleStatus.READY,
            windowSeconds = rule.windowSeconds,
            windowEndsAtMillis = nowMillis,
            startedAtMillis = nowMillis,
            updatedAtMillis = nowMillis + (rawEvents.size - 1).coerceAtLeast(0) * 4_000L,
            bestEventId = sel.bestEventId,
            isExpanded = true,
            notificationId = safeNotificationId(newId)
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

    suspend fun dismissBundle(bundleId: String) {
        bundleDao.setStatus(bundleId, BundleStatus.DISMISSED)
    }

    suspend fun restoreBundle(bundleId: String) {
        bundleDao.setStatus(bundleId, BundleStatus.READY)
    }

    suspend fun clearDismissedHistory() {
        bundleDao.deleteDismissedBundles()
    }

    private fun safeNotificationId(bundleId: String): Int =
        (abs(bundleId.hashCode() and 0x7FFFFFFF)).coerceAtLeast(1000)
}
