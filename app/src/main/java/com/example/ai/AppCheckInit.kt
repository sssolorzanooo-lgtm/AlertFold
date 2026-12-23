package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

// App Check contract keys. Do not rename.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private fun Context.getStringResourceOrNull(name: String): String? {
    val resId = resources.getIdentifier(name, "string", packageName)
    if (resId == 0) return null
    return runCatching { getString(resId) }.getOrNull()?.takeIf { it.isNotBlank() }
}

/**
 * Ensures the default [FirebaseApp] is initialized before accessing Firebase APIs.
 * Uses standard google-services auto-initialization first, with a fallback that reads
 * the generated google-services string resources directly via this package's Resources.
 * Returns null if google-services.json was omitted from this APK build.
 */
fun ensureFirebaseAppInitialized(context: Context): FirebaseApp? {
    val appContext = context.applicationContext
    if (FirebaseApp.getApps(appContext).isNotEmpty()) {
        return FirebaseApp.getInstance()
    }

    FirebaseApp.initializeApp(appContext)?.let { return it }

    val appId = appContext.getStringResourceOrNull("google_app_id")
    val apiKey = appContext.getStringResourceOrNull("google_api_key")
    val projectId = appContext.getStringResourceOrNull("project_id")

    if (appId != null && apiKey != null && projectId != null) {
        val options = FirebaseOptions.Builder()
            .setApplicationId(appId)
            .setApiKey(apiKey)
            .setProjectId(projectId)
            .apply {
                appContext.getStringResourceOrNull("gcm_defaultSenderId")?.let { setGcmSenderId(it) }
                appContext.getStringResourceOrNull("google_storage_bucket")?.let { setStorageBucket(it) }
            }
            .build()
        Log.d(TAG, "Initializing FirebaseApp via explicit resource-backed FirebaseOptions.")
        return FirebaseApp.initializeApp(appContext, options)
    }

    Log.e(
        TAG,
        "FirebaseApp could not initialize: google-services.json resources " +
            "(google_app_id, google_api_key, project_id) are missing from package ${appContext.packageName}."
    )
    return null
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val firebaseApp = ensureFirebaseAppInitialized(context) ?: run {
            Log.e(TAG, "Skipping App Check setup because FirebaseApp is not initialized.")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = firebaseApp.persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() is required before DebugAppCheckProviderFactory reads it.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val siteKey = context.getStringResourceOrNull(RECAPTCHA_SITE_KEY_RES)
            if (siteKey != null) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found or blank in package.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
