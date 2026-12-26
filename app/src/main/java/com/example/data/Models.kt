package com.example.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

enum class ThumbnailPriority(val label: String, val shortLabel: String, val description: String) {
    PRIORITY_ORDER(
        label = "Device Title Order",
        shortLabel = "Device Order",
        description = "Pick the notification thumbnail matching the highest-ranked device title in your list (cameras, door sensors, alarms, etc.)."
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
    val accentHex: Long = 0xFF14C8F8,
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
    val accentHex: Long = 0xFF14C8F8,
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
    val isShadeExpanded: Boolean = false,
    val notificationId: Int = 0,
    val extendUntilMillis: Long = 0L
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
    val priorityRank: Int = 0, // 1-based match position in user's device title list; 0 = unmatched
    val matchLabel: String = "",
    val sourceKey: String = "", // System StatusBarNotification key for update deduplication
    val searchText: String = "", // Full combined notification text (title, body, big text, subtext, lines)
    val waveNumber: Int = 0 // Monotonic burst/wave counter so follow-up bursts never collapse into earlier ones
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

    /**
     * Groups alerts into burst waves (separating explicit follow-up waves first by waveNumber,
     * and also splitting whenever consecutive alerts within the same wave are separated by more
     * than the bundle's base window, minimum 60s). Orders waves newest-first and sorts events
     * inside each wave strictly newest-first (the cover remains the #1 priority pick).
     */
    fun eventWaves(waveGapMillis: Long = defaultWaveGapMillis()): List<EventWave> {
        if (events.isEmpty()) return emptyList()
        val gap = waveGapMillis.coerceAtLeast(60_000L)
        val groupedByWave = events.groupBy { it.waveNumber }
        val resultWaves = mutableListOf<Triple<Int, Long, EventWave>>()

        for ((waveNum, waveGroupEvents) in groupedByWave) {
            val chronological = waveGroupEvents.sortedBy { it.capturedAtMillis }
            val subWaves = mutableListOf<MutableList<CameraEventEntity>>()
            for (ev in chronological) {
                val currentWave = subWaves.lastOrNull()
                if (currentWave == null || ev.capturedAtMillis - currentWave.last().capturedAtMillis > gap) {
                    subWaves.add(mutableListOf(ev))
                } else {
                    currentWave.add(ev)
                }
            }
            for (waveEvents in subWaves) {
                val latestAt = waveEvents.maxOf { it.capturedAtMillis }
                val sortedInWave = waveEvents.sortedByDescending { it.capturedAtMillis }
                resultWaves.add(
                    Triple(
                        waveNum,
                        latestAt,
                        EventWave(
                            startedAtMillis = waveEvents.minOf { it.capturedAtMillis },
                            latestAtMillis = latestAt,
                            events = sortedInWave
                        )
                    )
                )
            }
        }
        return resultWaves
            .sortedWith(compareByDescending<Triple<Int, Long, EventWave>> { it.first }.thenByDescending { it.second })
            .map { it.third }
    }

    fun waveSortedEvents(waveGapMillis: Long = defaultWaveGapMillis()): List<CameraEventEntity> =
        events.sortedByDescending { it.capturedAtMillis }

    fun waveSortedOtherEvents(waveGapMillis: Long = defaultWaveGapMillis()): List<CameraEventEntity> {
        val winnerId = bestEvent?.id
        return events
            .filterNot { it.id == winnerId }
            .sortedByDescending { it.capturedAtMillis }
    }

    private fun defaultWaveGapMillis(): Long =
        bundle.windowSeconds.coerceAtLeast(60) * 1000L
}

data class EventWave(
    val startedAtMillis: Long,
    val latestAtMillis: Long,
    val events: List<CameraEventEntity>
)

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

    private val whitespaceRegex = Regex("\\s+")
    private val ankerEufyRegex = Regex(
        "(?:\\s*[-–—·•|:,]\\s*)?\\banker\\s+eufy\\b(?:\\s*[-–—·•|:,]\\s*)?",
        RegexOption.IGNORE_CASE
    )
    private val edgeSeparatorsRegex = Regex("^[\\s\\-–—·•|:,]+|[\\s\\-–—·•|:,]+$")
    private val rankTokenRegex = Regex("#\\d+\\s*(?:[·•:-]\\s*)?")

    private fun normalizeText(value: String): String =
        value.trim().lowercase(java.util.Locale.ROOT).replace(whitespaceRegex, " ")

    fun stripAnkerEufy(value: String): String {
        if (value.isBlank()) return ""
        return ankerEufyRegex.replace(value, " ")
            .replace(whitespaceRegex, " ")
            .replace(edgeSeparatorsRegex, "")
            .trim()
    }

    fun stripRankPrefix(value: String): String {
        if (value.isBlank()) return ""
        return rankTokenRegex.replace(value, "")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    fun isRinging(title: String, caption: String, searchText: String): Boolean {
        val combined = normalizeText("$title $caption $searchText")
        return combined.contains("ringing")
    }

    fun isRingingEvent(event: CameraEventEntity): Boolean =
        isRinging(event.cameraZone, event.caption, event.searchText)

    private fun extractMatchedTitle(matchLabel: String): String? {
        if (matchLabel.isBlank()) return null
        return when {
            matchLabel.contains(" · ") -> matchLabel.substringAfter(" · ").trim().takeIf { it.isNotEmpty() }
            matchLabel.startsWith("Ringing #1 ", ignoreCase = true) ->
                matchLabel.substringAfter("Ringing #1 ").trim().takeIf { it.isNotEmpty() }
            matchLabel.startsWith("Ringing ", ignoreCase = true) ->
                matchLabel.substringAfter("Ringing ").trim().takeIf { it.isNotEmpty() }
            else -> stripRankPrefix(matchLabel).takeIf { it.isNotEmpty() && !it.equals("Unranked", ignoreCase = true) }
        }
    }

    /**
     * Formats the concise headline for a winning or listed event, e.g.
     * "Walkway" or "Ringing Doorbell" when a notification contains "ringing".
     */
    fun formatEventLabel(event: CameraEventEntity, matchedTitle: String? = null): String {
        val cleanMatched = matchedTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractMatchedTitle(event.matchLabel)
        if (isRingingEvent(event)) {
            val ringLabel = if (cleanMatched != null && cleanMatched.contains("doorbell", ignoreCase = true)) {
                cleanMatched
            } else {
                "Doorbell"
            }
            return "Ringing $ringLabel"
        }
        return stripAnkerEufy(cleanMatched ?: event.cameraZone).ifEmpty {
            stripRankPrefix(event.cameraZone).ifEmpty { "Alert" }
        }
    }

    fun formatHeadlineForBest(event: CameraEventEntity?): String {
        if (event == null) return ""
        return formatEventLabel(event)
    }

    /**
     * Matches enabled device priority titles case-insensitively across the entire notification
     * (title, body text, expanded big text, subtext, summary text, and text lines).
     * Exact title matches take precedence, then highest-priority match anywhere inside the text.
     */
    fun findMatch(
        notificationTitle: String,
        fullNotificationText: String,
        orderedPriorities: List<CameraPriorityEntity>
    ): Pair<Int, CameraPriorityEntity>? {
        val normTitle = normalizeText(notificationTitle)
        val normFull = normalizeText("$notificationTitle $fullNotificationText")
        if (normTitle.isEmpty() && normFull.isEmpty()) return null

        val enabledSorted = orderedPriorities
            .filter { it.enabled }
            .sortedBy { it.sortOrder }

        // Pass 1: exact case-insensitive title match
        if (normTitle.isNotEmpty()) {
            enabledSorted.forEachIndexed { index, priority ->
                val key = normalizeText(priority.title)
                if (key.isNotEmpty() && normTitle == key) {
                    return (index + 1) to priority
                }
            }
        }

        // Pass 2: case-insensitive substring match anywhere inside the entire notification
        // (title, body sentence, big text, subtext, summary, multi-line extras), checked in priority order.
        enabledSorted.forEachIndexed { index, priority ->
            val key = normalizeText(priority.title)
            if (key.isNotEmpty() && normFull.contains(key)) {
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
        val matchedTitlesByEventId = mutableMapOf<String, String>()
        val rankedEvents = sorted.map { ev ->
            val fullText = buildString {
                if (ev.caption.isNotBlank()) append(ev.caption).append(' ')
                if (ev.searchText.isNotBlank()) append(ev.searchText)
            }
            val match = findMatch(ev.cameraZone, fullText, orderedPriorities)
            if (match != null) {
                val (rank, priority) = match
                matchedTitlesByEventId[ev.id] = priority.title
                ev.copy(
                    priorityRank = rank,
                    matchLabel = priority.title
                )
            } else {
                ev.copy(
                    priorityRank = 0,
                    matchLabel = "Unranked"
                )
            }
        }

        fun displayName(ev: CameraEventEntity): String =
            matchedTitlesByEventId[ev.id] ?: ev.cameraZone

        val route = rankedEvents.map(::displayName).distinct().joinToString(" → ")
        val spanSec = if (rankedEvents.size >= 2) {
            ((rankedEvents.last().capturedAtMillis - rankedEvents.first().capturedAtMillis) / 1000L)
                .toInt()
                .coerceAtLeast(1)
        } else 0
        val spanNote = if (spanSec > 0) " within ${spanSec}s" else ""
        val summary = "${rankedEvents.size} notifications from $route$spanNote."

        // Automatic override: if any notification contains the word "Ringing", promote it to #1
        // and label it "Ringing #1 Doorbell" (preferring an explicit Doorbell match when multiple exist).
        val ringingCandidates = rankedEvents.filter(::isRingingEvent)
        if (ringingCandidates.isNotEmpty()) {
            val ringingWinner = ringingCandidates
                .sortedWith(
                    compareByDescending<CameraEventEntity> { ev ->
                        val text = normalizeText("${ev.cameraZone} ${ev.caption} ${ev.searchText} ${displayName(ev)}")
                        text.contains("doorbell")
                    }
                        .thenBy { if (it.priorityRank > 0) it.priorityRank else Int.MAX_VALUE }
                        .thenByDescending { it.capturedAtMillis }
                )
                .first()
            val matchedForWinner = matchedTitlesByEventId[ringingWinner.id]
            val ringLabel = if (matchedForWinner != null && matchedForWinner.contains("doorbell", ignoreCase = true)) {
                matchedForWinner
            } else {
                "Doorbell"
            }
            val headline = "Ringing $ringLabel"
            val promotedEvents = rankedEvents.map { ev ->
                if (ev.id == ringingWinner.id) {
                    ev.copy(
                        priorityRank = 1,
                        matchLabel = headline
                    )
                } else {
                    ev
                }
            }
            val others = rankedEvents
                .filterNot { it.id == ringingWinner.id }
                .map(::displayName)
                .distinct()
            val overNote = if (others.isNotEmpty()) {
                " over ${others.joinToString(", ")}"
            } else ""
            return PrioritySelectionResult(
                bestEventId = ringingWinner.id,
                movementSummary = summary,
                selectionRationale = "Ringing alert · $headline chosen$overNote.",
                updatedEvents = promotedEvents
            )
        }

        if (mode == ThumbnailPriority.LATEST) {
            val latest = rankedEvents.last()
            return PrioritySelectionResult(
                bestEventId = latest.id,
                movementSummary = summary,
                selectionRationale = "Most recent rule · Showing latest notification (${displayName(latest)}).",
                updatedEvents = rankedEvents
            )
        }

        val winner = rankedEvents
            .filter { it.priorityRank > 0 }
            .sortedWith(compareBy<CameraEventEntity> { it.priorityRank }.thenByDescending { it.capturedAtMillis })
            .firstOrNull()

        return if (winner != null) {
            val winnerLabel = displayName(winner)
            val others = rankedEvents
                .map(::displayName)
                .distinct()
                .filterNot { it.equals(winnerLabel, ignoreCase = true) }
            val overNote = if (others.isNotEmpty()) {
                " over ${others.joinToString(", ")}"
            } else ""
            PrioritySelectionResult(
                bestEventId = winner.id,
                movementSummary = summary,
                selectionRationale = "$winnerLabel chosen$overNote.",
                updatedEvents = rankedEvents
            )
        } else {
            val fallback = rankedEvents.last()
            PrioritySelectionResult(
                bestEventId = fallback.id,
                movementSummary = summary,
                selectionRationale = "No device title matched your list · Showing latest (${fallback.cameraZone}).",
                updatedEvents = rankedEvents
            )
        }
    }
}
