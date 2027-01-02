package com.kannu.paymentsoundbox.data.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

enum class AudioSlot(
    val prefix: String,
    val maxBytes: Int,
    val label: String,
) {
    CHIME(
        prefix = "custom_chime",
        maxBytes = 1 * 1024 * 1024, // 1 MB max for quick start chime
        label = "Start Chime",
    ),
    CUSTOM_END(
        prefix = "custom_end",
        maxBytes = 2 * 1024 * 1024, // 2 MB max for custom end audio
        label = "Custom End Audio",
    ),
}

data class AudioImportResult(
    val fileName: String,
    val displayName: String,
    val sizeBytes: Long,
)

/**
 * Manages app-private audio clips for custom start chime and custom end message,
 * plus Base64 serialization for complete offline JSON backup & restore.
 *
 * Files live under filesDir/soundbox_audio/ so they continue working even if the
 * original file is deleted or moved from Downloads (no storage permission needed).
 */
class SoundboxAudioStorage(context: Context) {

    private val appContext = context.applicationContext
    private val ioLock = Any()

    private val audioDir: File
        get() = File(appContext.filesDir, AUDIO_DIR_NAME).also { dir ->
            if (!dir.exists()) {
                dir.mkdirs()
            }
        }

    fun copyFromUri(
        slot: AudioSlot,
        uri: Uri,
    ): Result<AudioImportResult> = runCatching {
        val resolver = appContext.contentResolver
        val mimeType = resolver.getType(uri)?.lowercase(Locale.ROOT)
        if (!isAllowedMimeType(mimeType)) {
            throw IllegalArgumentException("Please pick a valid audio file (MP3, WAV, OGG, M4A, AAC).")
        }

        val (rawDisplayName, reportedSize) = queryDisplayNameAndSize(uri)
        if (reportedSize != null && reportedSize > slot.maxBytes) {
            val maxMb = slot.maxBytes / (1024 * 1024)
            throw IllegalArgumentException("${slot.label} file is too large (max $maxMb MB).")
        }

        val extension = resolveExtension(rawDisplayName, mimeType)
        val cleanDisplayName = rawDisplayName
            ?.trim()
            ?.take(60)
            ?.ifEmpty { "${slot.label}.$extension" }
            ?: "${slot.label}.$extension"

        val inputStream = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to read selected audio file.")

        synchronized(ioLock) {
            val dir = audioDir
            val tempFile = File(dir, "${slot.prefix}_tmp_${UUID.randomUUID()}.$extension")
            var totalBytes = 0L

            try {
                inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            totalBytes += read
                            if (totalBytes > slot.maxBytes) {
                                val maxMb = slot.maxBytes / (1024 * 1024)
                                throw IllegalArgumentException("${slot.label} file is too large (max $maxMb MB).")
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }

                if (totalBytes <= 0L) {
                    throw IllegalArgumentException("Selected audio file is empty.")
                }

                val finalName = "${slot.prefix}_${UUID.randomUUID().toString().take(8)}.$extension"
                val finalFile = File(dir, finalName)
                moveAtomically(tempFile, finalFile)
                deleteOtherFilesForSlot(slot, keepFileName = finalName)

                AudioImportResult(
                    fileName = finalName,
                    displayName = cleanDisplayName,
                    sizeBytes = totalBytes,
                )
            } catch (e: Exception) {
                if (tempFile.exists()) tempFile.delete()
                throw e
            }
        }
    }

    fun resolveAudioFile(fileName: String?): File? {
        if (fileName.isNullOrBlank()) return null
        if (!isSafeFileName(fileName)) return null
        return try {
            val dir = audioDir
            val file = File(dir, fileName)
            val isInsideDir = file.canonicalFile.parentFile == dir.canonicalFile
            if (isInsideDir && file.exists() && file.isFile && file.length() > 0L) {
                file
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun deleteSlotFiles(slot: AudioSlot) {
        synchronized(ioLock) {
            deleteOtherFilesForSlot(slot, keepFileName = null)
        }
    }

    fun exportSlotToJson(
        slot: AudioSlot,
        fileName: String?,
        displayName: String?,
    ): JSONObject? {
        val file = resolveAudioFile(fileName) ?: return null
        if (file.length() > slot.maxBytes) return null

        val bytes = try {
            file.readBytes()
        } catch (_: Exception) {
            return null
        }
        if (bytes.isEmpty()) return null

        val ext = file.extension.lowercase(Locale.ROOT).takeIf { it in ALLOWED_EXTENSIONS } ?: "mp3"
        val cleanName = displayName?.trim()?.take(60)?.ifEmpty { "${slot.label}.$ext" }
            ?: "${slot.label}.$ext"

        return JSONObject().apply {
            put("displayName", cleanName)
            put("extension", ext)
            put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
    }

    fun importSlotFromJson(
        slot: AudioSlot,
        jsonObject: JSONObject?,
    ): AudioImportResult? {
        if (jsonObject == null) return null
        val encoded = jsonObject.optString("base64").trim()
        if (encoded.isEmpty()) return null

        val decodedBytes = try {
            Base64.decode(encoded, Base64.DEFAULT)
        } catch (_: Exception) {
            return null
        }

        if (decodedBytes.isEmpty() || decodedBytes.size > slot.maxBytes) {
            return null
        }

        val rawExt = jsonObject.optString("extension").trim().lowercase(Locale.ROOT)
        val extension = rawExt.takeIf { it in ALLOWED_EXTENSIONS } ?: "mp3"
        val cleanDisplayName = jsonObject.optString("displayName")
            .trim()
            .take(60)
            .ifEmpty { "${slot.label}.$extension" }

        return synchronized(ioLock) {
            val dir = audioDir
            val finalName = "${slot.prefix}_${UUID.randomUUID().toString().take(8)}.$extension"
            val tempFile = File(dir, "${slot.prefix}_restore_${UUID.randomUUID()}.$extension")
            val finalFile = File(dir, finalName)

            try {
                FileOutputStream(tempFile).use { output ->
                    output.write(decodedBytes)
                    output.flush()
                }
                moveAtomically(tempFile, finalFile)
                deleteOtherFilesForSlot(slot, keepFileName = finalName)

                AudioImportResult(
                    fileName = finalName,
                    displayName = cleanDisplayName,
                    sizeBytes = decodedBytes.size.toLong(),
                )
            } catch (_: Exception) {
                if (tempFile.exists()) tempFile.delete()
                null
            }
        }
    }

    private fun deleteOtherFilesForSlot(slot: AudioSlot, keepFileName: String?) {
        try {
            val prefixWithSep = "${slot.prefix}_"
            audioDir.listFiles { file ->
                file.isFile &&
                    file.name.startsWith(prefixWithSep) &&
                    (keepFileName == null || file.name != keepFileName)
            }?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun moveAtomically(tempFile: File, targetFile: File) {
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String?, Long?> {
        return try {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null to null
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    cursor.getString(nameIndex)
                } else {
                    null
                }
                val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    cursor.getLong(sizeIndex).takeIf { it > 0L }
                } else {
                    null
                }
                name to size
            } ?: (null to null)
        } catch (_: Exception) {
            null to null
        }
    }

    private fun isAllowedMimeType(mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return true
        return mimeType.startsWith("audio/") ||
            mimeType == "application/ogg" ||
            mimeType == "application/octet-stream"
    }

    private fun resolveExtension(displayName: String?, mimeType: String?): String {
        val fromName = displayName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.trim()
            ?.lowercase(Locale.ROOT)
        if (!fromName.isNullOrEmpty() && fromName in ALLOWED_EXTENSIONS) {
            return fromName
        }

        val fromMime = when (mimeType) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/aac" -> "aac"
            "audio/opus" -> "opus"
            "audio/flac" -> "flac"
            else -> mimeType?.let {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(it)?.lowercase(Locale.ROOT)
            }
        }
        return fromMime?.takeIf { it in ALLOWED_EXTENSIONS } ?: "mp3"
    }

    private fun isSafeFileName(fileName: String): Boolean {
        return !fileName.contains('/') &&
            !fileName.contains('\\') &&
            !fileName.contains("..") &&
            fileName.length <= 120
    }

    companion object {
        private const val AUDIO_DIR_NAME = "soundbox_audio"
        private val ALLOWED_EXTENSIONS = setOf(
            "mp3",
            "wav",
            "ogg",
            "m4a",
            "aac",
            "opus",
            "flac",
            "3gp",
            "amr",
            "webm",
        )
    }
}
