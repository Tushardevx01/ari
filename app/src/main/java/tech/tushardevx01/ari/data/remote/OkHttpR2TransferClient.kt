package tech.tushardevx01.ari.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import tech.tushardevx01.ari.ai.OkHttpAriBackendClient
import tech.tushardevx01.ari.core.result.AriResult
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

interface R2TransferClient {
    suspend fun uploadToPresignedUrl(
        presignedUrl: String,
        requiredHeaders: Map<String, String>,
        contentLength: Long,
        openStream: () -> InputStream?,
        onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): AriResult<String?>

    suspend fun downloadFromPresignedUrl(
        presignedUrl: String,
        expectedSizeBytes: Long,
        destination: File,
        onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): AriResult<Long>
}

/**
 * Dedicated OkHttp client for direct Android <-> R2 presigned transfers.
 * Never attaches ARI Bearer authorization tokens and never logs presigned URLs.
 */
class OkHttpR2TransferClient(
    private val httpClient: OkHttpClient = defaultTransferClient(),
    private val allowInsecureStorageUrlForTests: Boolean = false,
) : R2TransferClient {

    override suspend fun uploadToPresignedUrl(
        presignedUrl: String,
        requiredHeaders: Map<String, String>,
        contentLength: Long,
        openStream: () -> InputStream?,
        onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit,
    ): AriResult<String?> = withContext(Dispatchers.IO) {
        val validUrl = OkHttpAriBackendClient.normalizePresignedStorageUrl(
            presignedUrl,
            allowInsecureStorageUrlForTests,
        ) ?: return@withContext AriResult.Failure("Rejected non-HTTPS R2 upload URL.")

        if (contentLength <= 0L) {
            return@withContext AriResult.Failure("Cannot upload an empty file.")
        }

        val contentType = requiredHeaders.entries
            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
            ?.value
            ?.toMediaTypeOrNull()

        val requestBuilder = Request.Builder().url(validUrl)
        for ((key, value) in requiredHeaders) {
            if (
                key.equals("authorization", ignoreCase = true) ||
                key.equals("content-length", ignoreCase = true) ||
                key.equals("content-type", ignoreCase = true) ||
                key.equals("host", ignoreCase = true)
            ) {
                continue
            }
            requestBuilder.header(key, value)
        }

        val transferJob = coroutineContext[Job]
        val callHolder = arrayOfNulls<okhttp3.Call>(1)
        val streamingBody = StreamingInputRequestBody(
            mediaType = contentType,
            expectedLength = contentLength,
            openStream = openStream,
            isCancelled = { transferJob?.isActive == false || callHolder[0]?.isCanceled() == true },
            onProgress = onProgress,
        )

        val request = requestBuilder.put(streamingBody).build()
        val call = httpClient.newCall(request)
        callHolder[0] = call
        val cancelHook = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null && !call.isCanceled()) {
                call.cancel()
            }
        }

        try {
            call.execute().use { response ->
                currentCoroutineContext().ensureActive()
                if (!response.isSuccessful) {
                    return@withContext AriResult.Failure(
                        "Direct R2 upload failed (HTTP ${response.code}).",
                    )
                }
                AriResult.Success(response.header("ETag"))
            }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            if (!coroutineContext.isActive || call.isCanceled()) {
                throw CancellationException("Upload cancelled.", err)
            }
            AriResult.Failure(friendlyTransferError(err, "Upload"), err)
        } finally {
            cancelHook?.dispose()
        }
    }

    override suspend fun downloadFromPresignedUrl(
        presignedUrl: String,
        expectedSizeBytes: Long,
        destination: File,
        onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit,
    ): AriResult<Long> = withContext(Dispatchers.IO) {
        val validUrl = OkHttpAriBackendClient.normalizePresignedStorageUrl(
            presignedUrl,
            allowInsecureStorageUrlForTests,
        ) ?: return@withContext AriResult.Failure("Rejected non-HTTPS R2 download URL.")

        val parentDir = destination.parentFile ?: return@withContext AriResult.Failure(
            "Invalid download destination path.",
        )
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            return@withContext AriResult.Failure("Unable to create download directory.")
        }

        val request = Request.Builder().url(validUrl).get().build()
        val call = httpClient.newCall(request)
        val cancelHook = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null && !call.isCanceled()) {
                call.cancel()
            }
        }

        val downloadJob = coroutineContext[Job]
        var tempFile: File? = null
        try {
            call.execute().use { response ->
                currentCoroutineContext().ensureActive()
                if (!response.isSuccessful) {
                    return@withContext AriResult.Failure(
                        "Direct R2 download failed (HTTP ${response.code}).",
                    )
                }

                val body = response.body ?: return@withContext AriResult.Failure(
                    "R2 returned an empty download body.",
                )
                val bodyLength = body.contentLength()
                val totalBytes = when {
                    bodyLength > 0L -> bodyLength
                    expectedSizeBytes > 0L -> expectedSizeBytes
                    else -> -1L
                }

                tempFile = File.createTempFile("ari_dl_", ".part", parentDir)
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(TRANSFER_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (call.isCanceled()) {
                                throw CancellationException("Download cancelled.")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, totalBytes)
                        }
                        output.fd.sync()
                    }
                }

                if (bodyLength >= 0L && downloaded != bodyLength) {
                    return@withContext AriResult.Failure(
                        "Downloaded file was incomplete ($downloaded of $bodyLength bytes).",
                    )
                }

                if (destination.exists() && !destination.delete()) {
                    return@withContext AriResult.Failure("Unable to replace existing destination file.")
                }
                if (!tempFile.renameTo(destination)) {
                    return@withContext AriResult.Failure("Unable to finalize downloaded file.")
                }
                tempFile = null
                AriResult.Success(downloaded)
            }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            if (downloadJob?.isActive == false || call.isCanceled()) {
                throw CancellationException("Download cancelled.", err)
            }
            AriResult.Failure(friendlyTransferError(err, "Download"), err)
        } finally {
            cancelHook?.dispose()
            tempFile?.delete()
        }
    }

    private fun friendlyTransferError(err: Throwable, operation: String): String = when (err) {
        is SocketTimeoutException -> "$operation timed out. Check your connection and retry."
        is IOException -> "$operation failed: ${err.message ?: "I/O error"}."
        else -> "$operation failed."
    }

    private class StreamingInputRequestBody(
        private val mediaType: MediaType?,
        private val expectedLength: Long,
        private val openStream: () -> InputStream?,
        private val isCancelled: () -> Boolean,
        private val onProgress: (bytesTransferred: Long, totalBytes: Long) -> Unit,
    ) : RequestBody() {

        override fun contentType(): MediaType? = mediaType

        override fun contentLength(): Long = expectedLength

        override fun isOneShot(): Boolean = false

        override fun writeTo(sink: BufferedSink) {
            val stream = openStream() ?: throw IOException("Unable to open source file stream.")
            var totalWritten = 0L
            stream.use { input ->
                val buffer = ByteArray(TRANSFER_BUFFER_SIZE)
                while (true) {
                    if (isCancelled()) {
                        throw IOException("Upload cancelled.")
                    }
                    val read = input.read(buffer)
                    if (read == -1) break
                    sink.write(buffer, 0, read)
                    totalWritten += read
                    onProgress(totalWritten, expectedLength)
                }
                sink.flush()
            }
            if (totalWritten != expectedLength) {
                throw IOException("Source stream length ($totalWritten) did not match declared size ($expectedLength).")
            }
        }
    }

    companion object {
        private const val TRANSFER_BUFFER_SIZE = 8 * 1024

        fun defaultTransferClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(300, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
