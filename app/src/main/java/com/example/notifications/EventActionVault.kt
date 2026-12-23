package com.example.notifications

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "EventActionVault"

enum class EventLaunchResult {
    OPENED_EVENT,
    FALLBACK_APP_LAUNCHED,
    UNAVAILABLE
}

/**
 * In-memory vault holding copied notification PendingIntents so EufyAlert can replay the
 * exact original camera event action from both the notification drawer and the in-app timeline,
 * even after the original source notification has been dismissed.
 *
 * Note: PendingIntent tokens cannot be persisted to SQLite/Room by Android design.
 */
object EventActionVault {

    private data class StoredAction(
        val contentIntent: PendingIntent,
        val packageName: String,
        val storedAtMillis: Long = System.currentTimeMillis()
    )

    private val actionsByEventId = ConcurrentHashMap<String, StoredAction>()
    private val actionsBySourceKey = ConcurrentHashMap<String, StoredAction>()

    fun putForSourceKey(sourceKey: String, contentIntent: PendingIntent?, packageName: String) {
        if (sourceKey.isBlank() || contentIntent == null) return
        actionsBySourceKey[sourceKey] = StoredAction(
            contentIntent = contentIntent,
            packageName = packageName
        )
    }

    fun bindToEventId(
        eventId: String,
        sourceKey: String,
        contentIntent: PendingIntent?,
        packageName: String
    ) {
        if (eventId.isBlank()) return
        val resolved = contentIntent?.let {
            StoredAction(contentIntent = it, packageName = packageName)
        } ?: if (sourceKey.isNotBlank()) actionsBySourceKey[sourceKey] else null

        if (resolved != null) {
            actionsByEventId[eventId] = resolved
            if (sourceKey.isNotBlank()) {
                actionsBySourceKey[sourceKey] = resolved
            }
        }
    }

    fun getPendingIntent(eventId: String, sourceKey: String = ""): PendingIntent? {
        return actionsByEventId[eventId]?.contentIntent
            ?: sourceKey.takeIf { it.isNotBlank() }?.let { actionsBySourceKey[it]?.contentIntent }
    }

    fun hasAction(eventId: String, sourceKey: String = ""): Boolean {
        return getPendingIntent(eventId, sourceKey) != null
    }

    fun launchEventAction(
        context: Context,
        eventId: String,
        sourceKey: String,
        fallbackPackageName: String
    ): EventLaunchResult {
        val pendingIntent = getPendingIntent(eventId, sourceKey)
        if (pendingIntent != null) {
            val sent = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val options = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                        .toBundle()
                    pendingIntent.send(context, 0, null, null, null, null, options)
                } else {
                    pendingIntent.send()
                }
                true
            }.onFailure { err ->
                Log.w(TAG, "Copied PendingIntent expired/failed for eventId=$eventId", err)
                actionsByEventId.remove(eventId)
                if (sourceKey.isNotBlank()) actionsBySourceKey.remove(sourceKey)
            }.getOrDefault(false)

            if (sent) {
                return EventLaunchResult.OPENED_EVENT
            }
        }

        // Graceful fallback: open source app directly if installed.
        val launchIntent = context.packageManager.getLaunchIntentForPackage(fallbackPackageName)
        if (launchIntent != null) {
            launchIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
            if (launched) {
                return EventLaunchResult.FALLBACK_APP_LAUNCHED
            }
        }
        return EventLaunchResult.UNAVAILABLE
    }

    fun pruneTo(activeEventIds: Set<String>, activeSourceKeys: Set<String>) {
        actionsByEventId.keys.retainAll(activeEventIds)
        actionsBySourceKey.keys.retainAll(activeSourceKeys)
    }
}
