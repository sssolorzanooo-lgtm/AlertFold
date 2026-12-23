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
    val autoDismissOriginals: Boolean = true
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val DEFAULT_WINDOW_SECONDS = intPreferencesKey("default_window_seconds")
        val AUTO_NOTIFY_ENABLED = booleanPreferencesKey("auto_notify_enabled")
        val HAS_REQUESTED_NOTIF_PERM = booleanPreferencesKey("has_requested_notif_perm")
        val THUMBNAIL_SETTLE_SECONDS = intPreferencesKey("thumbnail_settle_seconds")
        val AUTO_DISMISS_ORIGINALS = booleanPreferencesKey("auto_dismiss_originals")
    }

    val preferences: Flow<UserPreferences> = context.alertFoldDataStore.data.map { prefs ->
        UserPreferences(
            defaultWindowSeconds = prefs[Keys.DEFAULT_WINDOW_SECONDS] ?: 60,
            autoNotifyEnabled = prefs[Keys.AUTO_NOTIFY_ENABLED] ?: true,
            hasRequestedNotificationPermission = prefs[Keys.HAS_REQUESTED_NOTIF_PERM] ?: false,
            thumbnailSettleSeconds = prefs[Keys.THUMBNAIL_SETTLE_SECONDS] ?: 5,
            autoDismissOriginals = prefs[Keys.AUTO_DISMISS_ORIGINALS] ?: true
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
}
