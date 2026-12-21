package tech.tushardevx01.ari.domain.repository

import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.domain.model.DownloadResult
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.UploadProgress
import tech.tushardevx01.ari.domain.model.UploadResult
import java.io.File

interface FileTransferRepository {
    suspend fun uploadFile(
        uri: String,
        conversationId: String? = null,
        onProgress: (UploadProgress) -> Unit = {},
    ): AriResult<UploadResult>

    suspend fun listFiles(conversationId: String? = null): AriResult<List<StoredFile>>

    suspend fun getDownloadUrl(fileId: String): AriResult<String>

    suspend fun downloadFile(
        fileId: String,
        destination: File,
        onProgress: (UploadProgress) -> Unit = {},
    ): AriResult<DownloadResult>

    suspend fun deleteFile(fileId: String): AriResult<Boolean>
}
