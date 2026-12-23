package com.example.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

enum class ThumbnailPriority(val label: String, val shortLabel: String, val description: String) {
    PRIORITY_ORDER(
        label = "Camera Title Order",
        shortLabel = "Title Order",
        description = "Pick the notification thumbnail matching the highest-ranked camera title in your list."
    ),
    LATEST(
        label = "Most Recent Alert",
        shortLabel = "Latest",
        description = "Always display the newest notification captured in the bundling window."
    )
}

enum class BundleStatus {
    COLLECTING,
    READY,
    DISMISSED
}

enum class AppIconKey(val displayName: String) {
    EUFY("Eufy Security"),
    RING("Ring"),
    ARLO("Arlo"),
    GOOGLE_HOME("Google Home"),
    MESSAGES("Messages")
}

@Entity(tableName = "camera_priorities")
data class CameraPriorityEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sortOrder: Int,
    val enabled: Boolean = true
)

@Entity(tableName = "app_rules")
data class AppRuleEntity(
    @PrimaryKey val id: String,
    val appName: String,
    val packageName: String,
    val iconKey: AppIconKey = AppIconKey.EUFY,
    val accentHex: Long = 0xFFF5A623,
    val enabled: Boolean = true,
    val windowSeconds: Int = 60,
    val minEventsToBundle: Int = 2,
    val thumbnailPriority: ThumbnailPriority = ThumbnailPriority.PRIORITY_ORDER,
    val autoNotify: Boolean = true
)

@Entity(
    tableName = "alert_bundles",
    indices = [Index("ruleId"), Index("status"), Index("updatedAtMillis")]
)
data class AlertBundleEntity(
    @PrimaryKey val id: String,
    val ruleId: String,
    val appName: String,
    val packageName: String,
    val iconKey: AppIconKey = AppIconKey.EUFY,
    val accentHex: Long = 0xFFF5A623,
    val title: String,
    val movementSummary: String,
    val selectionRationale: String,
    val status: BundleStatus = BundleStatus.READY,
    val windowSeconds: Int = 60,
    val windowEndsAtMillis: Long = 0L,
    val startedAtMillis: Long,
    val updatedAtMillis: Long,
    val bestEventId: String? = null,
    val isManualCover: Boolean = false,
    val isExpanded: Boolean = false,
    val notificationId: Int = 0
)

@Entity(
    tableName = "camera_events",
    foreignKeys = [
        ForeignKey(
            entity = AlertBundleEntity::class,
            parentColumns = ["id"],
            childColumns = ["bundleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bundleId"), Index("capturedAtMillis")]
)
data class CameraEventEntity(
    @PrimaryKey val id: String,
    val bundleId: String,
    val cameraZone: String, // Notification title, e.g. "Walkway", "Doorbell", "Patio"
    val caption: String,
    val imageRef: String,
    val capturedAtMillis: Long,
    val priorityRank: Int = 0, // 1-based match position in user's camera title list; 0 = unmatched
    val matchLabel: String = ""
)

data class BundleWithEvents(
    @Embedded val bundle: AlertBundleEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "bundleId"
    )
    val events: List<CameraEventEntity>
) {
    val sortedEvents: List<CameraEventEntity>
        get() = events.sortedBy { it.capturedAtMillis }

    val bestEvent: CameraEventEntity?
        get() = sortedEvents.firstOrNull { it.id == bundle.bestEventId }
            ?: sortedEvents.filter { it.priorityRank > 0 }.minByOrNull { it.priorityRank }
            ?: sortedEvents.lastOrNull()

    val spanSeconds: Int
        get() {
            if (sortedEvents.size < 2) return 0
            val diff = sortedEvents.last().capturedAtMillis - sortedEvents.first().capturedAtMillis
            return (diff / 1000L).toInt().coerceAtLeast(1)
        }

    val routePath: String
        get() {
            val zones = sortedEvents.map { it.cameraZone }.distinct()
            return zones.joinToString(" → ")
        }
}

data class PrioritySelectionResult(
    val bestEventId: String,
    val movementSummary: String,
    val selectionRationale: String,
    val updatedEvents: List<CameraEventEntity>
)

object CameraPriorityMatcher {
    val defaultCameraTitles: List<String> = listOf(
        "Walkway",
        "Doorbell",
        "Front Yard",
        "Dining Room",
        "Patio",
        "Backyard",
        "Extra Camera"
    )

    fun defaultEntities(): List<CameraPriorityEntity> = defaultCameraTitles.mapIndexed { index, title ->
        CameraPriorityEntity(
            id = "cam_${title.lowercase().replace(" ", "_")}",
            title = title,
            sortOrder = index,
            enabled = true
        )
    }

    /**
     * Matches a notification title against the user's ordered enabled camera priorities.
     * Exact case-insensitive matches take precedence over substring matches.
     */
    fun findMatch(
        notificationTitle: String,
        orderedPriorities: List<CameraPriorityEntity>
    ): Pair<Int, CameraPriorityEntity>? {
        val normalized = notificationTitle.trim().lowercase()
        if (normalized.isEmpty()) return null

        val enabledSorted = orderedPriorities
            .filter { it.enabled }
            .sortedBy { it.sortOrder }

        // Pass 1: exact title match
        enabledSorted.forEachIndexed { index, priority ->
            if (normalized == priority.title.trim().lowercase()) {
                return (index + 1) to priority
            }
        }
        // Pass 2: notification title contains priority keyword (e.g. "Eufy Walkway Cam" -> "Walkway")
        enabledSorted.forEachIndexed { index, priority ->
            val key = priority.title.trim().lowercase()
            if (key.isNotEmpty() && normalized.contains(key)) {
                return (index + 1) to priority
            }
        }
        return null
    }

    fun selectCover(
        events: List<CameraEventEntity>,
        orderedPriorities: List<CameraPriorityEntity>,
        mode: ThumbnailPriority
    ): PrioritySelectionResult {
        val sorted = events.sortedBy { it.capturedAtMillis }
        val rankedEvents = sorted.map { ev ->
            val match = findMatch(ev.cameraZone, orderedPriorities)
            if (match != null) {
                val (rank, priority) = match
                ev.copy(
                    priorityRank = rank,
                    matchLabel = "#$rank · ${priority.title}"
                )
            } else {
                ev.copy(
                    priorityRank = 0,
                    matchLabel = "Unranked"
                )
            }
        }

        val route = rankedEvents.map { it.cameraZone }.distinct().joinToString(" → ")
        val spanSec = if (rankedEvents.size >= 2) {
            ((rankedEvents.last().capturedAtMillis - rankedEvents.first().capturedAtMillis) / 1000L)
                .toInt()
                .coerceAtLeast(1)
        } else 0
        val spanNote = if (spanSec > 0) " within ${spanSec}s" else ""
        val summary = "${rankedEvents.size} notifications from $route$spanNote."

        if (mode == ThumbnailPriority.LATEST) {
            val latest = rankedEvents.last()
            return PrioritySelectionResult(
                bestEventId = latest.id,
                movementSummary = summary,
                selectionRationale = "Most recent rule · Showing latest notification (${latest.cameraZone}).",
                updatedEvents = rankedEvents
            )
        }

        val winner = rankedEvents
            .filter { it.priorityRank > 0 }
            .sortedWith(compareBy<CameraEventEntity> { it.priorityRank }.thenByDescending { it.capturedAtMillis })
            .firstOrNull()

        return if (winner != null) {
            val others = rankedEvents
                .map { it.cameraZone }
                .distinct()
                .filterNot { it.equals(winner.cameraZone, ignoreCase = true) }
            val overNote = if (others.isNotEmpty()) {
                " over ${others.joinToString(", ")}"
            } else ""
            PrioritySelectionResult(
                bestEventId = winner.id,
                movementSummary = summary,
                selectionRationale = "Priority #${winner.priorityRank} · ${winner.cameraZone} chosen$overNote.",
                updatedEvents = rankedEvents
            )
        } else {
            val fallback = rankedEvents.last()
            PrioritySelectionResult(
                bestEventId = fallback.id,
                movementSummary = summary,
                selectionRationale = "No camera title matched your list · Showing latest (${fallback.cameraZone}).",
                updatedEvents = rankedEvents
            )
        }
    }
}

data class ScenarioFrame(
    val cameraZone: String,
    val caption: String,
    val imageRef: String,
    val delaySeconds: Int
)

data class BurstScenario(
    val id: String,
    val title: String,
    val subtitle: String,
    val tag: String,
    val ruleId: String,
    val appName: String,
    val previewImageRef: String,
    val frames: List<ScenarioFrame>
)

object SampleScenarios {
    val presets: List<BurstScenario> = listOf(
        BurstScenario(
            id = "scenario_walkway_wins",
            title = "Front Yard, Walkway & Doorbell",
            subtitle = "3 alerts arrive · tests #1 Walkway beating Doorbell and Front Yard",
            tag = "3 CAMERAS",
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            previewImageRef = "drawable:img_cam_walkway_side",
            frames = listOf(
                ScenarioFrame(
                    cameraZone = "Front Yard",
                    caption = "Motion detected near driveway",
                    imageRef = "drawable:img_cam_driveway_far",
                    delaySeconds = 0
                ),
                ScenarioFrame(
                    cameraZone = "Walkway",
                    caption = "Person walking past hedges",
                    imageRef = "drawable:img_cam_walkway_side",
                    delaySeconds = 1
                ),
                ScenarioFrame(
                    cameraZone = "Doorbell",
                    caption = "Person at front door",
                    imageRef = "drawable:img_cam_porch_clear",
                    delaySeconds = 2
                )
            )
        ),
        BurstScenario(
            id = "scenario_doorbell_wins",
            title = "Doorbell & Patio",
            subtitle = "Walkway unavailable · tests #2 Doorbell beating Patio",
            tag = "NO WALKWAY",
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            previewImageRef = "drawable:img_cam_porch_clear",
            frames = listOf(
                ScenarioFrame(
                    cameraZone = "Patio",
                    caption = "Motion detected near patio door",
                    imageRef = "drawable:img_cam_night_gate",
                    delaySeconds = 0
                ),
                ScenarioFrame(
                    cameraZone = "Doorbell",
                    caption = "Visitor rang doorbell",
                    imageRef = "drawable:img_cam_porch_clear",
                    delaySeconds = 2
                )
            )
        ),
        BurstScenario(
            id = "scenario_patio_wins",
            title = "Patio, Backyard & Extra Camera",
            subtitle = "Top 4 unavailable · tests #5 Patio beating Backyard and Extra Camera",
            tag = "BACK FALLBACK",
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            previewImageRef = "drawable:img_cam_night_gate",
            frames = listOf(
                ScenarioFrame(
                    cameraZone = "Extra Camera",
                    caption = "Motion detected on side fence",
                    imageRef = "drawable:img_cam_driveway_far",
                    delaySeconds = 0
                ),
                ScenarioFrame(
                    cameraZone = "Backyard",
                    caption = "Motion crossing lawn",
                    imageRef = "drawable:img_cam_walkway_side",
                    delaySeconds = 1
                ),
                ScenarioFrame(
                    cameraZone = "Patio",
                    caption = "Movement spotted on patio",
                    imageRef = "drawable:img_cam_night_gate",
                    delaySeconds = 2
                )
            )
        )
    )
}
