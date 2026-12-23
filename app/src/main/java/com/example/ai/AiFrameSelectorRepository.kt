package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.R
import com.example.data.CameraEventEntity
import com.example.data.ThumbnailPriority
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiFrameSelector"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_INLINE_EDGE_PX = 768

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class FrameScore(
    val index: Int,
    val faceScore: Int,
    val bodyScore: Int,
    val sharpnessScore: Int,
    val overallScore: Int,
    val note: String
)

data class BurstAnalysisResult(
    val bestEventId: String,
    val movementSummary: String,
    val selectionRationale: String,
    val modelUsed: String,
    val updatedEvents: List<CameraEventEntity>
)

sealed interface AiAnalysisOutcome {
    data class Success(val result: BurstAnalysisResult) : AiAnalysisOutcome
    data class Failure(val message: String) : AiAnalysisOutcome
}

class AiFrameSelectorRepository(private val context: Context) {

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "bestFrameIndex" to Schema.integer(
                description = "Zero-based index of the single best frame to use as the main notification thumbnail."
            ),
            "movementSummary" to Schema.string(
                description = "One concise natural-language sentence summarizing what happened across the camera burst so the homeowner can quickly decide whether to ignore or open live view."
            ),
            "selectionRationale" to Schema.string(
                description = "One short phrase explaining why bestFrameIndex won (for example, clearest front-facing face and full body with minimal blur)."
            ),
            "frames" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "index" to Schema.integer(description = "Zero-based frame index."),
                        "faceScore" to Schema.integer(description = "0 to 100 score for how clearly and fully the person's face is visible."),
                        "bodyScore" to Schema.integer(description = "0 to 100 score for how much of the person's body/torso is clearly framed."),
                        "sharpnessScore" to Schema.integer(description = "0 to 100 score for image sharpness, lighting, and lack of motion blur."),
                        "overallScore" to Schema.integer(description = "0 to 100 weighted overall score matching the user's priority."),
                        "note" to Schema.string(description = "Short 6-14 word reason describing visibility and blur in this frame.")
                    )
                ),
                description = "Per-frame evaluation for every input frame in order."
            )
        )
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = this@AiFrameSelectorRepository.responseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    suspend fun analyzeBurst(
        appName: String,
        events: List<CameraEventEntity>,
        priority: ThumbnailPriority
    ): AiAnalysisOutcome {
        if (events.isEmpty()) {
            return AiAnalysisOutcome.Failure("No frames available to analyze.")
        }

        // Handle "Most Recent Alert" shortcut directly without unnecessary AI call
        if (priority == ThumbnailPriority.LATEST) {
            val latest = events.maxByOrNull { it.capturedAtMillis } ?: events.last()
            val zones = events.map { it.cameraZone }.distinct().joinToString(" → ")
            return AiAnalysisOutcome.Success(
                BurstAnalysisResult(
                    bestEventId = latest.id,
                    movementSummary = "${events.size} alerts grouped across $zones. Showing the newest frame per your rule.",
                    selectionRationale = "Latest Frame priority · ${latest.cameraZone} selected.",
                    modelUsed = "Rule: Latest",
                    updatedEvents = events.map { ev ->
                        ev.copy(
                            overallScore = if (ev.id == latest.id) 100 else 50,
                            aiNote = if (ev.id == latest.id) "Most recent alert in burst." else "Earlier frame in window."
                        )
                    }
                )
            )
        }

        if (ensureFirebaseAppInitialized(context) == null) {
            return AiAnalysisOutcome.Failure(
                "Firebase is not configured in this APK build (missing app/google-services.json). " +
                    "Commit app/google-services.json or set the GOOGLE_SERVICES_JSON secret in GitHub Actions, then rebuild."
            )
        }

        val bitmaps = withContext(Dispatchers.IO) {
            events.mapNotNull { event ->
                decodeScaledBitmap(context, event.imageRef, MAX_INLINE_EDGE_PX)?.let { bmp ->
                    event to bmp
                }
            }
        }

        if (bitmaps.isEmpty()) {
            return AiAnalysisOutcome.Failure("Could not decode alert thumbnails for analysis.")
        }

        val priorityRule = when (priority) {
            ThumbnailPriority.FACE_AND_BODY ->
                "Prioritize showing MORE of the person's face AND full body clearly (roughly 50% face clarity/front angle, 35% body/torso visibility, 15% sharpness/low motion blur). A blurry back-of-head shot or obscured hood must score low."
            ThumbnailPriority.SHARPEST ->
                "Prioritize crisp optical sharpness, balanced lighting, and minimal motion blur first (60% sharpness, 25% body visibility, 15% face clarity)."
            ThumbnailPriority.LATEST ->
                "Pick the latest frame."
        }

        val promptContent = content {
            text(
                """
                You are an alert summarization assistant for $appName home security notifications.
                Compare the ${bitmaps.size} chronological camera alert frames below and pick the single best thumbnail so the homeowner can instantly tell if it's a family member, delivery driver, or stranger without opening multiple alerts.

                Ranking rule: $priorityRule

                Return strict JSON matching the schema. Use 0-based frame indices matching the order shown below.
                """.trimIndent()
            )
            bitmaps.forEachIndexed { idx, (event, bitmap) ->
                text("Frame $idx — Camera: ${event.cameraZone}. Alert text: ${event.caption}")
                image(bitmap)
            }
        }

        return try {
            val (jsonText, modelName) = runWithFallback { model, name ->
                val buffer = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString() to name
            }

            if (jsonText.isBlank()) {
                return AiAnalysisOutcome.Failure("AI model returned an empty response. Please retry.")
            }

            val parsed = parseAnalysisJson(jsonText, bitmaps.map { it.first }, events, modelName)
            AiAnalysisOutcome.Success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI frame scoring timed out after fallback attempt", e)
            AiAnalysisOutcome.Failure("AI frame analysis timed out. Tap Retry AI to try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI frame scoring failed", e)
            AiAnalysisOutcome.Failure(
                e.localizedMessage?.take(180) ?: "AI frame analysis failed. Please try again."
            )
        } finally {
            bitmaps.forEach { (_, bmp) ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                block(primaryModel, PRIMARY_MODEL)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) {
            block(fallbackModel, FALLBACK_MODEL)
        }
    }

    private fun parseAnalysisJson(
        rawJson: String,
        scoredOrder: List<CameraEventEntity>,
        allEvents: List<CameraEventEntity>,
        modelUsed: String
    ): BurstAnalysisResult {
        val json = JSONObject(rawJson)
        val bestIndex = json.optInt("bestFrameIndex", scoredOrder.lastIndex)
            .coerceIn(0, scoredOrder.lastIndex)
        val movementSummary = json.optString("movementSummary")
            .ifBlank { "Grouped ${allEvents.size} camera alerts into one summary." }
        val selectionRationale = json.optString("selectionRationale")
            .ifBlank { "Selected ${scoredOrder[bestIndex].cameraZone} for clearest face and body visibility." }

        val framesArray = json.optJSONArray("frames")
        val scoreMap = mutableMapOf<String, FrameScore>()
        if (framesArray != null) {
            for (i in 0 until framesArray.length()) {
                val obj = framesArray.optJSONObject(i) ?: continue
                val idx = obj.optInt("index", i)
                if (idx in scoredOrder.indices) {
                    val event = scoredOrder[idx]
                    scoreMap[event.id] = FrameScore(
                        index = idx,
                        faceScore = obj.optInt("faceScore", 0).coerceIn(0, 100),
                        bodyScore = obj.optInt("bodyScore", 0).coerceIn(0, 100),
                        sharpnessScore = obj.optInt("sharpnessScore", 0).coerceIn(0, 100),
                        overallScore = obj.optInt("overallScore", 0).coerceIn(0, 100),
                        note = obj.optString("note", "").trim()
                    )
                }
            }
        }

        val updatedEvents = allEvents.map { ev ->
            val score = scoreMap[ev.id]
            if (score != null) {
                ev.copy(
                    faceScore = score.faceScore,
                    bodyScore = score.bodyScore,
                    sharpnessScore = score.sharpnessScore,
                    overallScore = score.overallScore,
                    aiNote = score.note
                )
            } else ev
        }

        val bestEventId = scoredOrder[bestIndex].id
        return BurstAnalysisResult(
            bestEventId = bestEventId,
            movementSummary = movementSummary,
            selectionRationale = selectionRationale,
            modelUsed = modelUsed,
            updatedEvents = updatedEvents
        )
    }

    companion object {
        fun resolveDrawableId(imageRef: String): Int? = when (imageRef) {
            "drawable:img_cam_driveway_far" -> R.drawable.img_cam_driveway_far
            "drawable:img_cam_walkway_side" -> R.drawable.img_cam_walkway_side
            "drawable:img_cam_porch_clear" -> R.drawable.img_cam_porch_clear
            "drawable:img_cam_night_gate" -> R.drawable.img_cam_night_gate
            else -> null
        }

        fun decodeScaledBitmap(context: Context, imageRef: String, maxEdgePx: Int): Bitmap? {
            return try {
                val drawableId = resolveDrawableId(imageRef)
                val raw = if (drawableId != null) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeResource(context.resources, drawableId, bounds)
                    val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
                    BitmapFactory.decodeResource(
                        context.resources,
                        drawableId,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                } else {
                    val uri = Uri.parse(imageRef)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, bounds)
                    }
                    val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(
                            stream,
                            null,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                    }
                } ?: return null

                val longest = maxOf(raw.width, raw.height)
                if (longest > maxEdgePx) {
                    val scale = maxEdgePx.toFloat() / longest.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * scale).toInt().coerceAtLeast(1),
                        (raw.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled !== raw) raw.recycle()
                    scaled
                } else {
                    raw
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed decoding imageRef=$imageRef", e)
                null
            }
        }

        private fun calculateSampleSize(width: Int, height: Int, reqMaxEdge: Int): Int {
            var inSampleSize = 1
            val longest = maxOf(width, height)
            if (longest > reqMaxEdge) {
                var half = longest / 2
                while (half / inSampleSize >= reqMaxEdge) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize
        }
    }
}
