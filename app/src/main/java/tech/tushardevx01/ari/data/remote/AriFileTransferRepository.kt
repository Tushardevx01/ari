package tech.tushardevx01.ari.data.remote

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.PresignUploadRequest
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.security.SessionStore
import tech.tushardevx01.ari.domain.model.DownloadResult
import tech.tushardevx01.ari.domain.model.FileTransferPhase
import tech.tushardevx01.ari.domain.model.FileValidationRules
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.UploadProgress
import tech.tushardevx01.ari.domain.model.UploadResult
import tech.tushardevx01.ari.domain.repository.FileTransferRepository
import tech.tushardevx01.ari.domain.repository.PreferencesRepository
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

data class ResolvedLocalFile(
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Base64: String? = null,
    val openStream: () -> InputStream?,
)

fun interface LocalFileSourceResolver {
    fun resolve(uri: String): AriResult<ResolvedLocalFile>
}

class AndroidContentResolverSource(
    context: Context,
) : LocalFileSourceResolver {

    private val appContext = context.applicationContext

    override fun resolve(uri: String): AriResult<ResolvedLocalFile> {
        val parsedUri = runCatching { Uri.parse(uri) }.getOrNull()
            ?: return AriResult.Failure("Invalid file URI.")

        val resolver = appContext.contentResolver
        var displayName: String? = null
        var queriedSize: Long = -1L

        resolver.query(parsedUri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) queriedSize = cursor.getLong(sizeIdx)
                }
            }

        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: parsedUri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "attachment"

        val mimeType = resolver.getType(parsedUri)?.trim()?.lowercase()
            ?: guessMimeFromFilename(resolvedName)

        // Compute SHA-256 and exact byte count in O(1) memory using streaming chunks.
        val digest = MessageDigest.getInstance("SHA-256")
        var countedBytes = 0L
        val buffer = ByteArray(8 * 1024)
        val streamOpened = runCatching {
            resolver.openInputStream(parsedUri)?.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                    countedBytes += read
                }
                true
            } ?: false
        }.getOrElse { err ->
            return AriResult.Failure("Unable to inspect selected file: ${err.message ?: "I/O error"}.", err)
        }

        if (!streamOpened) {
            return AriResult.Failure("Selected file could not be opened.")
        }

        val finalSize = if (countedBytes > 0L) countedBytes else queriedSize
        val sha256Base64 = Base64.encodeToString(digest.digest(), Base64.NO_WRAP)

        return AriResult.Success(
            ResolvedLocalFile(
                filename = resolvedName,
                mimeType = mimeType,
                sizeBytes = finalSize,
                sha256Base64 = sha256Base64,
                openStream = { resolver.openInputStream(parsedUri) },
            ),
        )
    }

    private fun guessMimeFromFilename(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            "md", "markdown" -> "text/markdown"
            "m4a", "mp4" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "webm" -> "audio/webm"
            else -> "application/octet-stream"
        }
    }
}

class AriFileTransferRepository(
    private val backendApi: AriBackendApi,
    private val r2TransferClient: R2TransferClient,
    private val localFileResolver: LocalFileSourceResolver,
    private val preferencesRepository: PreferencesRepository,
    private val sessionStore: SessionStore,
    private val maxFileSizeBytes: Long = FileValidationRules.DEFAULT_MAX_FILE_SIZE_BYTES,
    private val allowedMimeTypes: Set<String> = FileValidationRules.DEFAULT_ALLOWED_MIME_TYPES,
) : FileTransferRepository {

    override suspend fun uploadFile(
        uri: String,
        conversationId: String?,
        onProgress: (UploadProgress) -> Unit,
    ): AriResult<UploadResult> {
        val (baseUrl, token) = requireAuthSession() ?: return authFailure()

        onProgress(UploadProgress(bytesTransferred = 0L, totalBytes = 0L, phase = FileTransferPhase.PREPARING))
        val resolved = when (val meta = localFileResolver.resolve(uri)) {
            is AriResult.Success -> meta.data
            is AriResult.Failure -> return meta
        }

        val validationError = FileValidationRules.validateForUpload(
            filename = resolved.filename,
            mimeType = resolved.mimeType,
            sizeBytes = resolved.sizeBytes,
            maxFileSizeBytes = maxFileSizeBytes,
            allowedMimeTypes = allowedMimeTypes,
        )
        if (validationError != null) {
            return AriResult.Failure(validationError)
        }

        onProgress(
            UploadProgress(
                bytesTransferred = 0L,
                totalBytes = resolved.sizeBytes,
                phase = FileTransferPhase.PRESIGNING,
            ),
        )
        val presigned = when (
            val presignResult = backendApi.presignUpload(
                baseUrl = baseUrl,
                token = token,
                request = PresignUploadRequest(
                    filename = resolved.filename,
                    mimeType = resolved.mimeType,
                    sizeBytes = resolved.sizeBytes,
                    sha256Base64 = resolved.sha256Base64,
                    conversationId = conversationId,
                ),
            )
        ) {
            is AriResult.Success -> presignResult.data
            is AriResult.Failure -> return presignResult
        }

        val transferResult = r2TransferClient.uploadToPresignedUrl(
            presignedUrl = presigned.upload.url,
            requiredHeaders = presigned.upload.requiredHeaders,
            contentLength = resolved.sizeBytes,
            openStream = resolved.openStream,
            onProgress = { uploaded, total ->
                onProgress(
                    UploadProgress(
                        bytesTransferred = uploaded,
                        totalBytes = total,
                        phase = FileTransferPhase.TRANSFERRING,
                    ),
                )
            },
        )
        if (transferResult is AriResult.Failure) {
            // Do not call completeUpload when direct R2 upload fails.
            return transferResult
        }

        onProgress(
            UploadProgress(
                bytesTransferred = resolved.sizeBytes,
                totalBytes = resolved.sizeBytes,
                phase = FileTransferPhase.COMPLETING,
            ),
        )
        val completedFile = when (
            val completeResult = backendApi.completeUpload(
                baseUrl = baseUrl,
                token = token,
                fileId = presigned.file.id,
            )
        ) {
            is AriResult.Success -> completeResult.data
            is AriResult.Failure -> return completeResult
        }

        onProgress(
            UploadProgress(
                bytesTransferred = completedFile.sizeBytes,
                totalBytes = completedFile.sizeBytes,
                phase = FileTransferPhase.COMPLETED,
            ),
        )
        return AriResult.Success(UploadResult(file = completedFile, bytesUploaded = completedFile.sizeBytes))
    }

    override suspend fun listFiles(conversationId: String?): AriResult<List<StoredFile>> {
        val (baseUrl, token) = requireAuthSession() ?: return authFailure()
        return backendApi.listFiles(baseUrl = baseUrl, token = token, conversationId = conversationId)
    }

    override suspend fun getDownloadUrl(fileId: String): AriResult<String> {
        val (baseUrl, token) = requireAuthSession() ?: return authFailure()
        return when (val result = backendApi.getDownloadUrl(baseUrl, token, fileId)) {
            is AriResult.Success -> AriResult.Success(result.data.downloadUrl)
            is AriResult.Failure -> result
        }
    }

    override suspend fun downloadFile(
        fileId: String,
        destination: File,
        onProgress: (UploadProgress) -> Unit,
    ): AriResult<DownloadResult> {
        val (baseUrl, token) = requireAuthSession() ?: return authFailure()

        onProgress(UploadProgress(bytesTransferred = 0L, totalBytes = 0L, phase = FileTransferPhase.PRESIGNING))
        val downloadInfo = when (val result = backendApi.getDownloadUrl(baseUrl, token, fileId)) {
            is AriResult.Success -> result.data
            is AriResult.Failure -> return result
        }

        val downloadedBytes = when (
            val transfer = r2TransferClient.downloadFromPresignedUrl(
                presignedUrl = downloadInfo.downloadUrl,
                expectedSizeBytes = downloadInfo.sizeBytes,
                destination = destination,
                onProgress = { read, total ->
                    onProgress(
                        UploadProgress(
                            bytesTransferred = read,
                            totalBytes = total,
                            phase = FileTransferPhase.TRANSFERRING,
                        ),
                    )
                },
            )
        ) {
            is AriResult.Success -> transfer.data
            is AriResult.Failure -> return transfer
        }

        onProgress(
            UploadProgress(
                bytesTransferred = downloadedBytes,
                totalBytes = downloadedBytes,
                phase = FileTransferPhase.COMPLETED,
            ),
        )
        return AriResult.Success(
            DownloadResult(
                file = StoredFile(
                    id = downloadInfo.fileId,
                    filename = downloadInfo.filename,
                    mimeType = downloadInfo.mimeType,
                    sizeBytes = downloadInfo.sizeBytes,
                    status = tech.tushardevx01.ari.domain.model.FileUploadStatus.READY,
                    createdAtIso = "",
                ),
                destinationPath = destination.absolutePath,
                bytesDownloaded = downloadedBytes,
            ),
        )
    }

    override suspend fun deleteFile(fileId: String): AriResult<Boolean> {
        val (baseUrl, token) = requireAuthSession() ?: return authFailure()
        return backendApi.deleteFile(baseUrl = baseUrl, token = token, fileId = fileId)
    }

    private fun requireAuthSession(): Pair<String, String>? {
        val baseUrl = preferencesRepository.preferences.value.backendUrl.trim()
        val session = sessionStore.getValidSession()
        if (baseUrl.isEmpty() || session == null) return null
        return baseUrl to session.token
    }

    private fun authFailure(): AriResult.Failure {
        val baseUrl = preferencesRepository.preferences.value.backendUrl.trim()
        return if (baseUrl.isEmpty()) {
            AriResult.Failure("Backend URL is not configured in Settings.")
        } else {
            AriResult.Failure("Authentication required. Please sign in with your ARI access code.")
        }
    }
}
