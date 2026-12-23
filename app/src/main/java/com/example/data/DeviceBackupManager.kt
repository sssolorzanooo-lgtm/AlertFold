package com.example.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "DeviceBackupManager"
private const val BACKUP_FOLDER_NAME = "EufyAlert"
private const val BACKUP_FILE_NAME = "devices_backup.json"
private const val BACKUP_DISPLAY_PATH = "Documents/$BACKUP_FOLDER_NAME/$BACKUP_FILE_NAME"

sealed interface BackupResult {
    data class Success(val count: Int, val location: String) : BackupResult
    data class Error(val message: String) : BackupResult
}

sealed interface RestoreResult {
    data class Success(val devices: List<CameraPriorityEntity>, val location: String) : RestoreResult
    data object NeedsPicker : RestoreResult
    data class Error(val message: String) : RestoreResult
}

object DeviceBackupManager {

    const val DISPLAY_PATH = BACKUP_DISPLAY_PATH

    fun backupDevices(context: Context, devices: List<CameraPriorityEntity>): BackupResult {
        val sorted = devices.sortedBy { it.sortOrder }
        val json = encodeDevicesJson(sorted)
        val bytes = json.toByteArray(Charsets.UTF_8)

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeViaMediaStore(context, bytes)
            } else {
                writeViaLegacyFile(context, bytes)
            }
            BackupResult.Success(count = sorted.size, location = BACKUP_DISPLAY_PATH)
        } catch (e: Exception) {
            Log.e(TAG, "Backup failed", e)
            BackupResult.Error(e.message ?: "Could not save backup to $BACKUP_DISPLAY_PATH")
        }
    }

    fun restoreFromDocumentsFolder(context: Context): RestoreResult {
        return try {
            val content = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                readViaMediaStore(context)
            } else {
                readViaLegacyFile(context)
            }
            if (content == null) {
                RestoreResult.NeedsPicker
            } else {
                val parsed = decodeDevicesJson(content)
                if (parsed.isEmpty()) {
                    RestoreResult.Error("Backup file contains no devices.")
                } else {
                    RestoreResult.Success(devices = parsed, location = BACKUP_DISPLAY_PATH)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Direct restore failed; offering file picker", e)
            RestoreResult.NeedsPicker
        }
    }

    fun restoreFromUri(context: Context, uri: Uri): RestoreResult {
        return try {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return RestoreResult.Error("Could not read selected file.")
            val parsed = decodeDevicesJson(content)
            if (parsed.isEmpty()) {
                RestoreResult.Error("Selected file contains no valid EufyAlert devices.")
            } else {
                RestoreResult.Success(devices = parsed, location = uri.lastPathSegment ?: BACKUP_FILE_NAME)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Restore from URI failed", e)
            RestoreResult.Error("Invalid backup file format.")
        }
    }

    private fun writeViaMediaStore(context: Context, bytes: ByteArray) {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_FOLDER_NAME/"

        // Remove any previous backup file created by this app so we overwrite cleanly.
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val selectionArgs = arrayOf(relativePath, BACKUP_FILE_NAME)
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                while (cursor.moveToNext()) {
                    val existingId = cursor.getLong(idCol)
                    val existingUri = ContentUris.withAppendedId(collection, existingId)
                    resolver.delete(existingUri, null, null)
                }
            }
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, BACKUP_FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collection, values)
            ?: error("MediaStore could not create $BACKUP_DISPLAY_PATH")

        resolver.openOutputStream(itemUri, "w")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Could not open output stream for $BACKUP_DISPLAY_PATH")

        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(itemUri, values, null, null)
    }

    private fun readViaMediaStore(context: Context): String? {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_FOLDER_NAME/"
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val selectionArgs = arrayOf(relativePath, BACKUP_FILE_NAME)

        resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            selection,
            selectionArgs,
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                val uri = ContentUris.withAppendedId(collection, id)
                return resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun writeViaLegacyFile(context: Context, bytes: ByteArray) {
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val folder = File(docsDir, BACKUP_FOLDER_NAME)
        val created = folder.exists() || folder.mkdirs()
        val targetFile = if (created && folder.canWrite()) {
            File(folder, BACKUP_FILE_NAME)
        } else {
            val fallbackDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), BACKUP_FOLDER_NAME)
            fallbackDir.mkdirs()
            File(fallbackDir, BACKUP_FILE_NAME)
        }
        FileOutputStream(targetFile, false).use { out ->
            out.write(bytes)
            out.flush()
        }
    }

    @Suppress("DEPRECATION")
    private fun readViaLegacyFile(context: Context): String? {
        val publicFile = File(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), BACKUP_FOLDER_NAME),
            BACKUP_FILE_NAME
        )
        if (publicFile.exists() && publicFile.canRead()) {
            return publicFile.readText(Charsets.UTF_8)
        }
        val appFile = File(
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), BACKUP_FOLDER_NAME),
            BACKUP_FILE_NAME
        )
        return if (appFile.exists() && appFile.canRead()) {
            appFile.readText(Charsets.UTF_8)
        } else null
    }

    private fun encodeDevicesJson(devices: List<CameraPriorityEntity>): String {
        val root = JSONObject().apply {
            put("app", "EufyAlert")
            put("version", 1)
            put("exportedAtMillis", System.currentTimeMillis())
            val array = JSONArray()
            devices.forEachIndexed { index, device ->
                array.put(
                    JSONObject().apply {
                        put("id", device.id)
                        put("title", device.title)
                        put("sortOrder", index)
                        put("enabled", device.enabled)
                    }
                )
            }
            put("devices", array)
        }
        return root.toString(2)
    }

    private fun decodeDevicesJson(raw: String): List<CameraPriorityEntity> {
        val root = JSONObject(raw)
        val array = root.optJSONArray("devices") ?: return emptyList()
        val result = mutableListOf<CameraPriorityEntity>()
        val seenTitles = mutableSetOf<String>()

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            if (title.isEmpty()) continue
            val dedupeKey = title.lowercase()
            if (!seenTitles.add(dedupeKey)) continue
            val id = obj.optString("id").trim().ifBlank { "cam_${UUID.randomUUID().toString().take(8)}" }
            val enabled = obj.optBoolean("enabled", true)
            result.add(
                CameraPriorityEntity(
                    id = id,
                    title = title,
                    sortOrder = result.size,
                    enabled = enabled
                )
            )
        }
        return result
    }
}
