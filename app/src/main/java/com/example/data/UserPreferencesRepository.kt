package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.alertFoldDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "alertfold_prefs"
)

data class UserPreferences(
    val defaultWindowSeconds: Int = 60,
    val autoNotifyEnabled: Boolean = true,
    val hasRequestedNotificationPermission: Boolean = false,
    val thumbnailSettleSeconds: Int = 5,
    val autoDismissOriginals: Boolean = true,
    val continueBundleWindowSeconds: Int = 180,
    val autoDeleteDays: Int = 7,
    val maxShadeExtraRows: Int = 6,
    val showNotifOverflowLink: Boolean = true
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val DEFAULT_WINDOW_SECONDS = intPreferencesKey("default_window_seconds")
        val AUTO_NOTIFY_ENABLED = booleanPreferencesKey("auto_notify_enabled")
        val HAS_REQUESTED_NOTIF_PERM = booleanPreferencesKey("has_requested_notif_perm")
        val THUMBNAIL_SETTLE_SECONDS = intPreferencesKey("thumbnail_settle_seconds")
        val AUTO_DISMISS_ORIGINALS = booleanPreferencesKey("auto_dismiss_originals")
        val CONTINUE_BUNDLE_WINDOW_SECONDS = intPreferencesKey("continue_bundle_window_seconds")
        val AUTO_DELETE_DAYS = intPreferencesKey("auto_delete_days")
        val MAX_SHADE_EXTRA_ROWS = intPreferencesKey("max_shade_extra_rows")
        val SHOW_NOTIF_OVERFLOW_LINK = booleanPreferencesKey("show_notif_overflow_link")
    }

    val preferences: Flow<UserPreferences> = context.alertFoldDataStore.data.map { prefs ->
        UserPreferences(
            defaultWindowSeconds = prefs[Keys.DEFAULT_WINDOW_SECONDS] ?: 60,
            autoNotifyEnabled = prefs[Keys.AUTO_NOTIFY_ENABLED] ?: true,
            hasRequestedNotificationPermission = prefs[Keys.HAS_REQUESTED_NOTIF_PERM] ?: false,
            thumbnailSettleSeconds = prefs[Keys.THUMBNAIL_SETTLE_SECONDS] ?: 5,
            autoDismissOriginals = prefs[Keys.AUTO_DISMISS_ORIGINALS] ?: true,
            continueBundleWindowSeconds = (prefs[Keys.CONTINUE_BUNDLE_WINDOW_SECONDS] ?: 180)
                .coerceIn(60, 600),
            autoDeleteDays = (prefs[Keys.AUTO_DELETE_DAYS] ?: 7).coerceAtLeast(0),
            maxShadeExtraRows = (prefs[Keys.MAX_SHADE_EXTRA_ROWS] ?: 6).coerceIn(2, 12),
            showNotifOverflowLink = prefs[Keys.SHOW_NOTIF_OVERFLOW_LINK] ?: true
        )
    }

    suspend fun setDefaultWindowSeconds(seconds: Int) {
        context.alertFoldDataStore.edit { it[Keys.DEFAULT_WINDOW_SECONDS] = seconds }
    }

    suspend fun setAutoNotifyEnabled(enabled: Boolean) {
        context.alertFoldDataStore.edit { it[Keys.AUTO_NOTIFY_ENABLED] = enabled }
    }

    suspend fun setHasRequestedNotificationPermission(requested: Boolean) {
        context.alertFoldDataStore.edit { it[Keys.HAS_REQUESTED_NOTIF_PERM] = requested }
    }

    suspend fun setThumbnailSettleSeconds(seconds: Int) {
        context.alertFoldDataStore.edit { it[Keys.THUMBNAIL_SETTLE_SECONDS] = seconds }
    }

    suspend fun setAutoDismissOriginals(enabled: Boolean) {
        context.alertFoldDataStore.edit { it[Keys.AUTO_DISMISS_ORIGINALS] = enabled }
    }

    suspend fun setContinueBundleWindowSeconds(seconds: Int) {
        val snapped = ((seconds.coerceIn(60, 600) + 15) / 30) * 30
        context.alertFoldDataStore.edit {
            it[Keys.CONTINUE_BUNDLE_WINDOW_SECONDS] = snapped.coerceIn(60, 600)
        }
    }

    suspend fun setAutoDeleteDays(days: Int) {
        context.alertFoldDataStore.edit {
            it[Keys.AUTO_DELETE_DAYS] = days.coerceAtLeast(0)
        }
    }

    suspend fun setMaxShadeExtraRows(rows: Int) {
        context.alertFoldDataStore.edit {
            it[Keys.MAX_SHADE_EXTRA_ROWS] = rows.coerceIn(2, 12)
        }
    }

    suspend fun setShowNotifOverflowLink(enabled: Boolean) {
        context.alertFoldDataStore.edit {
            it[Keys.SHOW_NOTIF_OVERFLOW_LINK] = enabled
        }
    }
}
