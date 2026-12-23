package com.example.data

import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.math.abs

class AlertBundlerRepository(
    private val database: AlertFoldDatabase
) {
    private val ruleDao = database.appRuleDao()
    private val bundleDao = database.alertBundleDao()
    private val eventDao = database.cameraEventDao()

    val rules: Flow<List<AppRuleEntity>> = ruleDao.observeRules()
    val activeBundles: Flow<List<BundleWithEvents>> = bundleDao.observeActiveBundles()
    val dismissedBundles: Flow<List<BundleWithEvents>> = bundleDao.observeDismissedBundles()

    suspend fun ensureSeeded() {
        if (ruleDao.countRules() == 0) {
            ruleDao.upsertRules(defaultRules())
        }
        if (bundleDao.countAllBundles() == 0) {
            insertSampleBundles()
        }
    }

    suspend fun restoreSampleBundles() {
        if (ruleDao.countRules() == 0) {
            ruleDao.upsertRules(defaultRules())
        }
        insertSampleBundles(forceNewIds = true)
    }

    private fun defaultRules(): List<AppRuleEntity> = listOf(
        AppRuleEntity(
            id = "rule_eufy",
            appName = "Eufy Security",
            packageName = "com.oceanwing.battery.cam",
            iconKey = AppIconKey.EUFY,
            accentHex = 0xFFF5A623,
            enabled = true,
            windowSeconds = 60,
            minEventsToBundle = 2,
            thumbnailPriority = ThumbnailPriority.FACE_AND_BODY,
            autoNotify = true
        ),
        AppRuleEntity(
            id = "rule_ring",
            appName = "Ring",
            packageName = "com.ringapp",
            iconKey = AppIconKey.RING,
            accentHex = 0xFF60A5FA,
            enabled = true,
            windowSeconds = 120,
            minEventsToBundle = 2,
            thumbnailPriority = ThumbnailPriority.FACE_AND_BODY,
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
            thumbnailPriority = ThumbnailPriority.SHARPEST,
            autoNotify = false
        )
    )

    private suspend fun insertSampleBundles(forceNewIds: Boolean = false) {
        val now = System.currentTimeMillis()
        val suffix = if (forceNewIds) "_${UUID.randomUUID().toString().take(5)}" else ""

        // Bundle 1: Classic Eufy Driveway -> Walkway -> Front Porch
        val b1Id = "bundle_sample_porch$suffix"
        val b1Start = now - 8 * 60 * 1000L
        val e1a = CameraEventEntity(
            id = "ev_s1_1$suffix",
            bundleId = b1Id,
            cameraZone = "Driveway Cam",
            caption = "Motion detected past silver SUV",
            imageRef = "drawable:img_cam_driveway_far",
            capturedAtMillis = b1Start,
            faceScore = 12,
            bodyScore = 48,
            sharpnessScore = 62,
            overallScore = 31,
            aiNote = "Person is walking away from camera at a distance; face not visible."
        )
        val e1b = CameraEventEntity(
            id = "ev_s1_2$suffix",
            bundleId = b1Id,
            cameraZone = "Side Walkway",
            caption = "Person carrying brown cardboard parcel",
            imageRef = "drawable:img_cam_walkway_side",
            capturedAtMillis = b1Start + 18_000L,
            faceScore = 24,
            bodyScore = 68,
            sharpnessScore = 58,
            overallScore = 44,
            aiNote = "Side profile with hood raised; torso clear but face obscured."
        )
        val e1c = CameraEventEntity(
            id = "ev_s1_3$suffix",
            bundleId = b1Id,
            cameraZone = "Front Porch",
            caption = "Adult facing doorbell holding package",
            imageRef = "drawable:img_cam_porch_clear",
            capturedAtMillis = b1Start + 39_000L,
            faceScore = 96,
            bodyScore = 94,
            sharpnessScore = 95,
            overallScore = 95,
            aiNote = "Crisp frontal view with full face, torso, and legs clearly visible in daylight."
        )
        val bundle1 = AlertBundleEntity(
            id = b1Id,
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            packageName = "com.oceanwing.battery.cam",
            iconKey = AppIconKey.EUFY,
            accentHex = 0xFFF5A623,
            title = "Front Porch Delivery",
            movementSummary = "Someone walked from the driveway along the walkway and paused squarely at the front door holding a parcel.",
            selectionRationale = "Sample ranking · Front Porch frame shows the full face and body with minimal blur. Tap Re-rank AI to score live with Gemini.",
            status = BundleStatus.READY,
            windowSeconds = 60,
            windowEndsAtMillis = b1Start + 60_000L,
            startedAtMillis = b1Start,
            updatedAtMillis = b1Start + 39_000L,
            bestEventId = e1c.id,
            isManualCover = false,
            isExpanded = false,
            aiAnalyzed = false,
            notificationId = abs(b1Id.hashCode())
        )

        // Bundle 2: Evening Side Gate burst
        val b2Id = "bundle_sample_night$suffix"
        val b2Start = now - 3 * 60 * 60 * 1000L
        val e2a = CameraEventEntity(
            id = "ev_s2_1$suffix",
            bundleId = b2Id,
            cameraZone = "Side Gate IR",
            caption = "Gate opened · person stepped inside",
            imageRef = "drawable:img_cam_night_gate",
            capturedAtMillis = b2Start,
            faceScore = 78,
            bodyScore = 82,
            sharpnessScore = 72,
            overallScore = 78,
            aiNote = "Warm porch light reveals clear face and upper-to-lower silhouette despite night grain."
        )
        val e2b = CameraEventEntity(
            id = "ev_s2_2$suffix",
            bundleId = b2Id,
            cameraZone = "Side Walkway",
            caption = "Motion passing stone walkway",
            imageRef = "drawable:img_cam_walkway_side",
            capturedAtMillis = b2Start + 21_000L,
            faceScore = 24,
            bodyScore = 64,
            sharpnessScore = 55,
            overallScore = 41,
            aiNote = "Face hidden under hood while walking past the camera."
        )
        val bundle2 = AlertBundleEntity(
            id = b2Id,
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            packageName = "com.oceanwing.battery.cam",
            iconKey = AppIconKey.EUFY,
            accentHex = 0xFFF5A623,
            title = "Side Gate Activity",
            movementSummary = "Person entered through the wooden side gate carrying a backpack, then continued along the walkway.",
            selectionRationale = "Sample ranking · Side Gate IR captures the clearest facial features and full standing silhouette.",
            status = BundleStatus.READY,
            windowSeconds = 60,
            windowEndsAtMillis = b2Start + 60_000L,
            startedAtMillis = b2Start,
            updatedAtMillis = b2Start + 21_000L,
            bestEventId = e2a.id,
            isManualCover = false,
            isExpanded = false,
            aiAnalyzed = false,
            notificationId = abs(b2Id.hashCode())
        )

        bundleDao.upsertBundle(bundle1)
        eventDao.insertEvents(listOf(e1a, e1b, e1c))
        bundleDao.upsertBundle(bundle2)
        eventDao.insertEvents(listOf(e2a, e2b))
    }

    suspend fun getRule(ruleId: String): AppRuleEntity? = ruleDao.getRuleById(ruleId)

    suspend fun upsertRule(rule: AppRuleEntity) {
        ruleDao.upsertRule(rule)
    }

    suspend fun deleteRule(ruleId: String) {
        ruleDao.deleteRule(ruleId)
    }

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
                selectionRationale = "Waiting for burst window to close before ranking frames.",
                status = BundleStatus.COLLECTING,
                windowSeconds = rule.windowSeconds,
                windowEndsAtMillis = nowMillis + rule.windowSeconds * 1000L,
                startedAtMillis = nowMillis,
                updatedAtMillis = nowMillis,
                isExpanded = true,
                aiAnalyzed = false,
                notificationId = abs(newId.hashCode())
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

        if (bundle.bestEventId == null) {
            bundleDao.upsertBundle(bundle.copy(bestEventId = event.id))
        }
        return bundleDao.getBundleWithEvents(bundle.id)!!
    }

    suspend fun createBundleFromImages(
        rule: AppRuleEntity,
        title: String,
        frames: List<Triple<String, String, String>>, // (zone, caption, imageRef)
        nowMillis: Long = System.currentTimeMillis()
    ): BundleWithEvents {
        val newId = "bundle_${UUID.randomUUID().toString().take(8)}"
        val events = frames.mapIndexed { index, (zone, caption, imageRef) ->
            CameraEventEntity(
                id = "ev_${UUID.randomUUID().toString().take(8)}",
                bundleId = newId,
                cameraZone = zone,
                caption = caption,
                imageRef = imageRef,
                capturedAtMillis = nowMillis + index * 4_000L
            )
        }
        val bundle = AlertBundleEntity(
            id = newId,
            ruleId = rule.id,
            appName = rule.appName,
            packageName = rule.packageName,
            iconKey = rule.iconKey,
            accentHex = rule.accentHex,
            title = title,
            movementSummary = "Evaluating ${events.size} selected frames…",
            selectionRationale = "Comparing face visibility and body framing with Gemini vision.",
            status = BundleStatus.ANALYZING,
            windowSeconds = rule.windowSeconds,
            windowEndsAtMillis = nowMillis,
            startedAtMillis = nowMillis,
            updatedAtMillis = nowMillis + (events.size - 1).coerceAtLeast(0) * 4_000L,
            bestEventId = events.lastOrNull()?.id,
            isExpanded = true,
            aiAnalyzed = false,
            notificationId = abs(newId.hashCode())
        )
        bundleDao.upsertBundle(bundle)
        eventDao.insertEvents(events)
        return bundleDao.getBundleWithEvents(newId)!!
    }

    suspend fun markAnalyzing(bundleId: String) {
        val existing = bundleDao.getBundleWithEvents(bundleId)?.bundle ?: return
        bundleDao.upsertBundle(
            existing.copy(
                status = BundleStatus.ANALYZING,
                aiErrorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveAnalysisResult(
        bundleId: String,
        bestEventId: String,
        movementSummary: String,
        selectionRationale: String,
        modelUsed: String,
        updatedEvents: List<CameraEventEntity>
    ) {
        val existing = bundleDao.getBundleWithEvents(bundleId)?.bundle ?: return
        eventDao.updateEvents(updatedEvents)
        bundleDao.upsertBundle(
            existing.copy(
                status = BundleStatus.READY,
                bestEventId = bestEventId,
                isManualCover = false,
                movementSummary = movementSummary,
                selectionRationale = selectionRationale,
                aiAnalyzed = true,
                aiModelUsed = modelUsed,
                aiErrorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveAnalysisError(bundleId: String, message: String) {
        val existing = bundleDao.getBundleWithEvents(bundleId)?.bundle ?: return
        bundleDao.upsertBundle(
            existing.copy(
                status = BundleStatus.READY,
                aiErrorMessage = message,
                selectionRationale = "AI scoring unavailable — showing latest frame until retried.",
                updatedAtMillis = System.currentTimeMillis()
            )
        )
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

    suspend fun dismissBundle(bundleId: String) {
        bundleDao.setStatus(bundleId, BundleStatus.DISMISSED)
    }

    suspend fun restoreBundle(bundleId: String) {
        bundleDao.setStatus(bundleId, BundleStatus.READY)
    }

    suspend fun clearDismissedHistory() {
        bundleDao.deleteDismissedBundles()
    }
}
