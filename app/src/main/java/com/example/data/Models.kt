package com.example.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

enum class ThumbnailPriority(val label: String, val shortLabel: String, val description: String) {
    FACE_AND_BODY(
        label = "Face & Body First",
        shortLabel = "Face & Body",
        description = "Promote the frame showing the clearest face and most visible body."
    ),
    SHARPEST(
        label = "Sharpest Frame",
        shortLabel = "Sharpest",
        description = "Favor crisp focus and minimal motion blur regardless of pose."
    ),
    LATEST(
        label = "Most Recent Alert",
        shortLabel = "Latest",
        description = "Always display the newest frame captured in the bundling window."
    )
}

enum class BundleStatus {
    COLLECTING,
    ANALYZING,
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
    val thumbnailPriority: ThumbnailPriority = ThumbnailPriority.FACE_AND_BODY,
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
    val aiAnalyzed: Boolean = false,
    val aiModelUsed: String? = null,
    val aiErrorMessage: String? = null,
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
    val cameraZone: String,
    val caption: String,
    val imageRef: String, // e.g., "drawable:img_cam_porch_clear" or "content://..."
    val capturedAtMillis: Long,
    val faceScore: Int = 0,     // 0..100
    val bodyScore: Int = 0,     // 0..100
    val sharpnessScore: Int = 0, // 0..100
    val overallScore: Int = 0,  // 0..100
    val aiNote: String = ""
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
            ?: sortedEvents.maxByOrNull { it.overallScore }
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
            id = "scenario_porch_delivery",
            title = "Front Door Approach",
            subtitle = "Driveway → Walkway → Porch · mixed back, profile, and full-front shots",
            tag = "3 CAMERAS",
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            previewImageRef = "drawable:img_cam_porch_clear",
            frames = listOf(
                ScenarioFrame(
                    cameraZone = "Driveway Cam",
                    caption = "Person detected walking past SUV",
                    imageRef = "drawable:img_cam_driveway_far",
                    delaySeconds = 0
                ),
                ScenarioFrame(
                    cameraZone = "Side Walkway",
                    caption = "Motion detected carrying parcel",
                    imageRef = "drawable:img_cam_walkway_side",
                    delaySeconds = 1
                ),
                ScenarioFrame(
                    cameraZone = "Front Porch",
                    caption = "Person standing at front door",
                    imageRef = "drawable:img_cam_porch_clear",
                    delaySeconds = 2
                )
            )
        ),
        BurstScenario(
            id = "scenario_night_perimeter",
            title = "Night Gate & Approach",
            subtitle = "Driveway → Side Gate · low-light infrared face and silhouette comparison",
            tag = "NIGHT IR",
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            previewImageRef = "drawable:img_cam_night_gate",
            frames = listOf(
                ScenarioFrame(
                    cameraZone = "Driveway Cam",
                    caption = "Figure crossing driveway",
                    imageRef = "drawable:img_cam_driveway_far",
                    delaySeconds = 0
                ),
                ScenarioFrame(
                    cameraZone = "Side Gate IR",
                    caption = "Gate opened · person stepped inside",
                    imageRef = "drawable:img_cam_night_gate",
                    delaySeconds = 2
                ),
                ScenarioFrame(
                    cameraZone = "Side Walkway",
                    caption = "Hooded motion along hedge",
                    imageRef = "drawable:img_cam_walkway_side",
                    delaySeconds = 3
                )
            )
        ),
        BurstScenario(
            id = "scenario_full_sweep",
            title = "4-Camera Rapid Sweep",
            subtitle = "Heavy alert storm across every exterior camera within seconds",
            tag = "4 ALERTS",
            ruleId = "rule_eufy",
            appName = "Eufy Security",
            previewImageRef = "drawable:img_cam_walkway_side",
            frames = listOf(
                ScenarioFrame(
                    cameraZone = "Driveway Cam",
                    caption = "Motion alert · vehicle zone",
                    imageRef = "drawable:img_cam_driveway_far",
                    delaySeconds = 0
                ),
                ScenarioFrame(
                    cameraZone = "Side Gate IR",
                    caption = "Gate entry motion detected",
                    imageRef = "drawable:img_cam_night_gate",
                    delaySeconds = 1
                ),
                ScenarioFrame(
                    cameraZone = "Side Walkway",
                    caption = "Person moving toward porch",
                    imageRef = "drawable:img_cam_walkway_side",
                    delaySeconds = 2
                ),
                ScenarioFrame(
                    cameraZone = "Front Porch",
                    caption = "Clear subject facing doorbell",
                    imageRef = "drawable:img_cam_porch_clear",
                    delaySeconds = 3
                )
            )
        )
    )
}
