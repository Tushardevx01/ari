package tech.tushardevx01.ari.domain.model

enum class FileUploadStatus(val apiValue: String) {
    PENDING("pending"),
    READY("ready"),
    FAILED("failed"),
    DELETED("deleted"),
    PENDING_DELETE("pending_delete"),
    UNKNOWN("unknown");

    companion object {
        fun fromApiValue(raw: String?): FileUploadStatus =
            entries.firstOrNull { it.apiValue == raw?.trim()?.lowercase() } ?: UNKNOWN
    }
}

enum class FileTransferPhase {
    PREPARING,
    PRESIGNING,
    TRANSFERRING,
    COMPLETING,
    COMPLETED,
}

data class StoredFile(
    val id: String,
    val conversationId: String? = null,
    val messageId: String? = null,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val etag: String? = null,
    val status: FileUploadStatus,
    val uploadedAtIso: String? = null,
    val createdAtIso: String,
)

data class UploadProgress(
    val bytesTransferred: Long,
    val totalBytes: Long,
    val phase: FileTransferPhase,
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

data class UploadResult(
    val file: StoredFile,
    val bytesUploaded: Long,
)

data class DownloadResult(
    val file: StoredFile,
    val destinationPath: String,
    val bytesDownloaded: Long,
)

object FileValidationRules {
    const val DEFAULT_MAX_FILE_SIZE_BYTES: Long = 26_214_400L // 25 MiB

    val DEFAULT_ALLOWED_MIME_TYPES: Set<String> = setOf(
        "image/jpeg",
        "image/png",
        "image/webp",
        "application/pdf",
        "text/plain",
        "text/markdown",
        "audio/mp4",
        "audio/mpeg",
        "audio/wav",
        "audio/webm",
    )

    private val MIME_FORMAT_REGEX = Regex("^[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+$")

    fun validateForUpload(
        filename: String,
        mimeType: String,
        sizeBytes: Long,
        maxFileSizeBytes: Long = DEFAULT_MAX_FILE_SIZE_BYTES,
        allowedMimeTypes: Set<String> = DEFAULT_ALLOWED_MIME_TYPES,
    ): String? {
        val cleanName = filename.trim()
        if (cleanName.isEmpty()) {
            return "Selected file must have a valid filename."
        }
        val normalizedMime = mimeType.trim().lowercase()
        if (!MIME_FORMAT_REGEX.matches(normalizedMime) || normalizedMime !in allowedMimeTypes) {
            return "File type '$normalizedMime' is not supported for upload."
        }
        if (sizeBytes <= 0L) {
            return "Cannot upload an empty file."
        }
        if (sizeBytes > maxFileSizeBytes) {
            return "File exceeds maximum allowed upload size of $maxFileSizeBytes bytes."
        }
        return null
    }
}
