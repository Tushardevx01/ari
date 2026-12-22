package tech.tushardevx01.ari

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.tushardevx01.ari.ai.OkHttpAriBackendClient
import tech.tushardevx01.ari.ai.PresignUploadRequest
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.remote.AriFileTransferRepository
import tech.tushardevx01.ari.data.remote.LocalFileSourceResolver
import tech.tushardevx01.ari.data.remote.OkHttpR2TransferClient
import tech.tushardevx01.ari.data.remote.ResolvedLocalFile
import tech.tushardevx01.ari.data.security.InMemorySessionStore
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.domain.model.FileTransferPhase
import tech.tushardevx01.ari.domain.model.FileUploadStatus
import tech.tushardevx01.ari.domain.model.FileValidationRules
import tech.tushardevx01.ari.domain.model.UploadProgress
import tech.tushardevx01.ari.domain.model.UserPreferences
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FileTransferIntegrationTest {

    private val activeServers = mutableListOf<HttpServer>()

    @After
    fun tearDown() {
        activeServers.forEach { it.stop(0) }
        activeServers.clear()
    }

    private fun startServer(block: HttpServer.() -> Unit): String {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.block()
        server.start()
        activeServers.add(server)
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun validSession() = StoredSession(
        token = "ari-secret-bearer-jwt",
        expiresAtEpochSeconds = System.currentTimeMillis() / 1_000L + 3_600L,
    )

    @Test
    fun enforcesHttpsUrlValidationForPresignedStorageUrlsAndRejectsNonHttps() = runTest {
        val strictBackend = OkHttpAriBackendClient(allowDebugHttp = true, allowInsecureStorageUrlForTests = false)
        val backendUrl = startServer {
            createContext("/api/files/presign-upload") { ex ->
                val resp = """
                    {
                      "file": {
                        "id": "11111111-1111-4111-8111-111111111111",
                        "conversationId": null,
                        "messageId": null,
                        "filename": "notes.txt",
                        "mimeType": "text/plain",
                        "sizeBytes": 12,
                        "etag": null,
                        "status": "pending",
                        "uploadedAt": null,
                        "createdAt": "2026-12-21T16:00:00Z"
                      },
                      "upload": {
                        "url": "http://insecure-r2.example.com/put",
                        "method": "PUT",
                        "expiresAt": "2026-12-21T16:05:00Z",
                        "expiresInSeconds": 300,
                        "requiredHeaders": { "Content-Type": "text/plain" }
                      }
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(201, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files/11111111-1111-4111-8111-111111111111/download-url") { ex ->
                val resp = """
                    {
                      "fileId": "11111111-1111-4111-8111-111111111111",
                      "filename": "notes.txt",
                      "mimeType": "text/plain",
                      "sizeBytes": 12,
                      "downloadUrl": "http://insecure-r2.example.com/get",
                      "expiresAt": "2026-12-21T16:02:00Z",
                      "expiresInSeconds": 120
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
        }

        val presignRes = strictBackend.presignUpload(
            backendUrl,
            "tok",
            PresignUploadRequest("notes.txt", "text/plain", 12),
        )
        assertTrue(presignRes is AriResult.Failure)
        assertTrue((presignRes as AriResult.Failure).reason.contains("HTTPS"))

        val dlRes = strictBackend.getDownloadUrl(
            backendUrl,
            "tok",
            "11111111-1111-4111-8111-111111111111",
        )
        assertTrue(dlRes is AriResult.Failure)
        assertTrue((dlRes as AriResult.Failure).reason.contains("HTTPS"))

        val strictTransfer = OkHttpR2TransferClient(allowInsecureStorageUrlForTests = false)
        val directPut = strictTransfer.uploadToPresignedUrl(
            presignedUrl = "http://127.0.0.1:9999/put",
            requiredHeaders = mapOf("Content-Type" to "text/plain"),
            contentLength = 4,
            openStream = { ByteArrayInputStream("test".toByteArray()) },
        )
        assertTrue(directPut is AriResult.Failure)
    }

    @Test
    fun enforcesMimeAndFileSizePrechecksBeforeTouchingNetwork() = runTest {
        assertTrue(FileValidationRules.validateForUpload("bad.html", "text/html", 100) != null)
        assertTrue(FileValidationRules.validateForUpload("empty.txt", "text/plain", 0) != null)
        assertTrue(FileValidationRules.validateForUpload("  ", "text/plain", 10) != null)
        assertTrue(
            FileValidationRules.validateForUpload(
                "huge.pdf",
                "application/pdf",
                FileValidationRules.DEFAULT_MAX_FILE_SIZE_BYTES + 1L,
            ) != null,
        )
        assertNull(FileValidationRules.validateForUpload("good.pdf", "application/pdf", 1024))
    }

    @Test
    fun executesFullUploadLifecycleWithProgressAndNeverSendsBearerTokenToR2() = runTest {
        val fileBytes = ByteArray(40 * 1024) { (it % 251).toByte() }
        val fileId = "22222222-2222-4222-8222-222222222222"
        var capturedPresignBody = ""
        var capturedPresignAuth: String? = null
        var capturedR2PutAuth: String? = null
        var capturedR2ContentType: String? = null
        var capturedR2Checksum: String? = null
        var uploadedBody = ByteArray(0)
        var completeCallCount = 0

        lateinit var r2BaseUrl: String
        r2BaseUrl = startServer {
            createContext("/r2-put") { ex ->
                capturedR2PutAuth = ex.requestHeaders.getFirst("Authorization")
                capturedR2ContentType = ex.requestHeaders.getFirst("Content-Type")
                capturedR2Checksum = ex.requestHeaders.getFirst("x-amz-checksum-sha256")
                uploadedBody = ex.requestBody.readBytes()
                ex.responseHeaders.add("ETag", "\"r2-etag-123\"")
                ex.sendResponseHeaders(200, -1)
            }
            createContext("/r2-get") { ex ->
                ex.responseHeaders.add("Content-Type", "application/pdf")
                ex.sendResponseHeaders(200, fileBytes.size.toLong())
                ex.responseBody.use { it.write(fileBytes) }
            }
        }

        val apiBaseUrl = startServer {
            createContext("/api/health") { ex ->
                val resp = """
                    {
                      "status": "ok",
                      "providers": { "gemini": true, "groq": true },
                      "storage": { "r2": true },
                      "database": true,
                      "authConfigured": true,
                      "defaults": { "geminiModel": "gemini-3.6-flash", "groqModel": "openai/gpt-oss-120b" }
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files/presign-upload") { ex ->
                capturedPresignAuth = ex.requestHeaders.getFirst("Authorization")
                capturedPresignBody = ex.requestBody.readBytes().toString(Charsets.UTF_8)
                val resp = """
                    {
                      "file": {
                        "id": "$fileId",
                        "conversationId": "33333333-3333-4333-8333-333333333333",
                        "messageId": null,
                        "filename": "design.pdf",
                        "mimeType": "application/pdf",
                        "sizeBytes": ${fileBytes.size},
                        "etag": null,
                        "status": "pending",
                        "uploadedAt": null,
                        "createdAt": "2026-12-21T16:00:00Z"
                      },
                      "upload": {
                        "url": "$r2BaseUrl/r2-put?X-Amz-Signature=abc",
                        "method": "PUT",
                        "expiresAt": "2026-12-21T16:05:00Z",
                        "expiresInSeconds": 300,
                        "requiredHeaders": {
                          "Content-Type": "application/pdf",
                          "Content-Length": "${fileBytes.size}",
                          "x-amz-checksum-sha256": "checksum-val"
                        }
                      }
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(201, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files/$fileId/complete") { ex ->
                completeCallCount++
                val resp = """
                    {
                      "file": {
                        "id": "$fileId",
                        "conversationId": "33333333-3333-4333-8333-333333333333",
                        "messageId": null,
                        "filename": "design.pdf",
                        "mimeType": "application/pdf",
                        "sizeBytes": ${fileBytes.size},
                        "etag": "\"r2-etag-123\"",
                        "status": "ready",
                        "uploadedAt": "2026-12-21T16:00:05Z",
                        "createdAt": "2026-12-21T16:00:00Z"
                      }
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files/$fileId/download-url") { ex ->
                val resp = """
                    {
                      "fileId": "$fileId",
                      "filename": "design.pdf",
                      "mimeType": "application/pdf",
                      "sizeBytes": ${fileBytes.size},
                      "downloadUrl": "$r2BaseUrl/r2-get?X-Amz-Signature=dl",
                      "expiresAt": "2026-12-21T16:02:00Z",
                      "expiresInSeconds": 120
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files") { ex ->
                val resp = """
                    {
                      "files": [
                        {
                          "id": "$fileId",
                          "conversationId": null,
                          "messageId": null,
                          "filename": "design.pdf",
                          "mimeType": "application/pdf",
                          "sizeBytes": ${fileBytes.size},
                          "etag": "\"r2-etag-123\"",
                          "status": "ready",
                          "uploadedAt": "2026-12-21T16:00:05Z",
                          "createdAt": "2026-12-21T16:00:00Z"
                        }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files/$fileId") { ex ->
                val resp = """{"deleted":true,"id":"$fileId","status":"deleted"}""".toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
        }

        val backendClient = OkHttpAriBackendClient(allowDebugHttp = true, allowInsecureStorageUrlForTests = true)
        val r2Client = OkHttpR2TransferClient(allowInsecureStorageUrlForTests = true)
        val resolver = LocalFileSourceResolver {
            AriResult.Success(
                ResolvedLocalFile(
                    filename = "design.pdf",
                    mimeType = "application/pdf",
                    sizeBytes = fileBytes.size.toLong(),
                    sha256Base64 = "checksum-val",
                    openStream = { ByteArrayInputStream(fileBytes) },
                ),
            )
        }
        val repo = AriFileTransferRepository(
            backendApi = backendClient,
            r2TransferClient = r2Client,
            localFileResolver = resolver,
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(
                UserPreferences(backendUrl = apiBaseUrl),
            ),
            sessionStore = InMemorySessionStore(validSession()),
        )

        val caps = backendClient.checkHealth(apiBaseUrl) as AriResult.Success
        assertTrue(caps.data.r2Available)

        val progressEvents = CopyOnWriteArrayList<UploadProgress>()
        val uploadResult = repo.uploadFile(
            uri = "content://ari/test/design.pdf",
            conversationId = "33333333-3333-4333-8333-333333333333",
            onProgress = { progressEvents.add(it) },
        )

        assertTrue(uploadResult is AriResult.Success)
        val uploaded = (uploadResult as AriResult.Success).data
        assertEquals(FileUploadStatus.READY, uploaded.file.status)
        assertEquals(fileBytes.size.toLong(), uploaded.bytesUploaded)
        assertEquals(1, completeCallCount)
        assertArrayEquals(fileBytes, uploadedBody)

        // Backend received Bearer token + serialized payload, while R2 NEVER received Bearer token.
        assertEquals("Bearer ari-secret-bearer-jwt", capturedPresignAuth)
        assertTrue(capturedPresignBody.contains("\"filename\":\"design.pdf\""))
        assertTrue(capturedPresignBody.contains("\"conversationId\":\"33333333-3333-4333-8333-333333333333\""))
        assertNull(capturedR2PutAuth)
        assertEquals("application/pdf", capturedR2ContentType)
        assertEquals("checksum-val", capturedR2Checksum)

        // Progress spans PREPARING -> PRESIGNING -> multiple TRANSFERRING -> COMPLETING -> COMPLETED.
        assertTrue(progressEvents.any { it.phase == FileTransferPhase.PREPARING })
        assertTrue(progressEvents.any { it.phase == FileTransferPhase.PRESIGNING })
        val transferSteps = progressEvents.filter { it.phase == FileTransferPhase.TRANSFERRING }
        assertTrue(transferSteps.size >= 2)
        assertTrue(transferSteps.last().bytesTransferred == fileBytes.size.toLong())
        assertEquals(FileTransferPhase.COMPLETED, progressEvents.last().phase)

        // List, duplicate complete, download streaming, and delete.
        val listed = repo.listFiles() as AriResult.Success
        assertEquals(1, listed.data.size)
        val dupComplete = backendClient.completeUpload(apiBaseUrl, "ari-secret-bearer-jwt", fileId)
        assertTrue(dupComplete is AriResult.Success)

        val tempDir = File(System.getProperty("java.io.tmpdir"), "ari-dl-test-${System.nanoTime()}")
        val destFile = File(tempDir, "design.pdf")
        try {
            val dlProgress = CopyOnWriteArrayList<UploadProgress>()
            val dlRes = repo.downloadFile(fileId, destFile) { dlProgress.add(it) }
            assertTrue(dlRes is AriResult.Success)
            assertArrayEquals(fileBytes, destFile.readBytes())
            assertTrue(dlProgress.any { it.phase == FileTransferPhase.TRANSFERRING })
            assertEquals(FileTransferPhase.COMPLETED, dlProgress.last().phase)
            // No leftover .part files.
            assertEquals(listOf("design.pdf"), tempDir.list()?.toList())
        } finally {
            destFile.delete()
            tempDir.delete()
        }

        val delRes = repo.deleteFile(fileId)
        assertTrue(delRes is AriResult.Success && delRes.data)
    }

    @Test
    fun doesNotCompleteUploadWhenDirectR2PutFailsAndMapsBackendErrorCodes() = runTest {
        val fileId = "44444444-4444-4444-8444-444444444444"
        var completeCalled = false
        val r2Url = startServer {
            createContext("/fail-put") { ex ->
                ex.requestBody.readBytes()
                ex.sendResponseHeaders(403, -1)
            }
        }
        val apiUrl = startServer {
            createContext("/api/files/presign-upload") { ex ->
                val resp = """
                    {
                      "file": {
                        "id": "$fileId",
                        "filename": "note.txt",
                        "mimeType": "text/plain",
                        "sizeBytes": 5,
                        "status": "pending",
                        "createdAt": "2026-12-21T16:00:00Z"
                      },
                      "upload": {
                        "url": "$r2Url/fail-put",
                        "method": "PUT",
                        "expiresAt": "2026-12-21T16:05:00Z",
                        "expiresInSeconds": 300,
                        "requiredHeaders": { "Content-Type": "text/plain" }
                      }
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(201, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files/$fileId/complete") { ex ->
                completeCalled = true
                ex.sendResponseHeaders(200, -1)
            }
            createContext("/api/files/55555555-5555-4555-8555-555555555555/complete") { ex ->
                val body = """{"error":{"code":"UPLOAD_VERIFICATION_FAILED","message":"Size mismatch"}}""".toByteArray()
                ex.sendResponseHeaders(422, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            createContext("/api/files") { ex ->
                val body = """{"error":{"code":"RATE_LIMITED","message":"Slow down"}}""".toByteArray()
                ex.responseHeaders.add("Retry-After", "9")
                ex.sendResponseHeaders(429, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }

        val backendClient = OkHttpAriBackendClient(allowDebugHttp = true, allowInsecureStorageUrlForTests = true)
        val repo = AriFileTransferRepository(
            backendApi = backendClient,
            r2TransferClient = OkHttpR2TransferClient(allowInsecureStorageUrlForTests = true),
            localFileResolver = {
                AriResult.Success(
                    ResolvedLocalFile("note.txt", "text/plain", 5L) { ByteArrayInputStream("hello".toByteArray()) },
                )
            },
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(
                UserPreferences(backendUrl = apiUrl),
            ),
            sessionStore = InMemorySessionStore(validSession()),
        )

        val failedUpload = repo.uploadFile("content://ari/note.txt")
        assertTrue(failedUpload is AriResult.Failure)
        assertFalse(completeCalled)

        val mapped422 = backendClient.completeUpload(apiUrl, "tok", "55555555-5555-4555-8555-555555555555")
        assertTrue(mapped422 is AriResult.Failure && mapped422.reason.contains("Size mismatch"))

        val mapped429 = backendClient.listFiles(apiUrl, "tok")
        assertTrue(mapped429 is AriResult.Failure && mapped429.reason.contains("9 seconds"))
    }

    @Test
    fun propagatesCoroutineCancellationDuringDownloadWithoutLeavingPartialFile() = runTest {
        val startedLatch = CountDownLatch(1)
        val r2Url = startServer {
            createContext("/slow-get") { ex ->
                ex.responseHeaders.add("Content-Type", "application/pdf")
                ex.sendResponseHeaders(200, 1024L * 1024L)
                startedLatch.countDown()
                try {
                    val chunk = ByteArray(4096)
                    repeat(256) {
                        ex.responseBody.write(chunk)
                        ex.responseBody.flush()
                        Thread.sleep(25)
                    }
                } catch (_: Exception) {
                    // Client closed stream on cancellation.
                }
            }
        }

        val r2Client = OkHttpR2TransferClient(allowInsecureStorageUrlForTests = true)
        val tempDir = File(System.getProperty("java.io.tmpdir"), "ari-dl-cancel-${System.nanoTime()}")
        val destFile = File(tempDir, "cancelled.pdf")

        try {
            val job = async(Dispatchers.IO) {
                r2Client.downloadFromPresignedUrl(
                    presignedUrl = "$r2Url/slow-get?X-Amz-Signature=dl",
                    expectedSizeBytes = 1024L * 1024L,
                    destination = destFile,
                )
            }
            assertTrue(startedLatch.await(3, TimeUnit.SECONDS))
            delay(50)
            job.cancel()
            val cancelled = try {
                job.await()
                false
            } catch (_: CancellationException) {
                true
            }
            assertTrue(cancelled)
            assertFalse(destFile.exists())
            assertTrue(tempDir.list()?.isEmpty() ?: true)
        } finally {
            destFile.delete()
            tempDir.delete()
        }
    }

    @Test
    fun propagatesCoroutineCancellationDuringUpload() = runTest {
        val startedLatch = CountDownLatch(1)
        val r2Url = startServer {
            createContext("/slow-put") { ex ->
                try {
                    ex.requestBody.readBytes()
                    ex.sendResponseHeaders(200, -1)
                } catch (_: Exception) {
                    // Client aborted upload stream.
                }
            }
        }

        val slowStream = object : InputStream() {
            var remaining = 512 * 1024
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0) return -1
                startedLatch.countDown()
                Thread.sleep(30)
                val count = minOf(len, 4096, remaining)
                remaining -= count
                return count
            }
        }

        val r2Client = OkHttpR2TransferClient(allowInsecureStorageUrlForTests = true)
        val job = async(Dispatchers.IO) {
            r2Client.uploadToPresignedUrl(
                presignedUrl = "$r2Url/slow-put?X-Amz-Signature=up",
                requiredHeaders = mapOf("Content-Type" to "application/pdf"),
                contentLength = 512L * 1024L,
                openStream = { slowStream },
            )
        }
        assertTrue(startedLatch.await(3, TimeUnit.SECONDS))
        delay(50)
        job.cancel()
        val cancelled = try {
            job.await()
            false
        } catch (_: CancellationException) {
            true
        }
        assertTrue(cancelled)
    }

    @Test
    fun parsesAllFileUploadStatusesCleanly() {
        assertEquals(FileUploadStatus.PENDING, FileUploadStatus.fromApiValue("pending"))
        assertEquals(FileUploadStatus.READY, FileUploadStatus.fromApiValue("ready"))
        assertEquals(FileUploadStatus.FAILED, FileUploadStatus.fromApiValue("failed"))
        assertEquals(FileUploadStatus.DELETED, FileUploadStatus.fromApiValue("deleted"))
        assertEquals(FileUploadStatus.PENDING_DELETE, FileUploadStatus.fromApiValue("pending_delete"))
        assertEquals(FileUploadStatus.UNKNOWN, FileUploadStatus.fromApiValue("other"))
    }

    @Test
    fun notifiesSessionUnauthorizedCallbackOn401FromConversationsAndStorage() = runTest {
        var unauthorizedCount = 0
        val apiUrl = startServer {
            createContext("/api/conversations") { ex ->
                val resp = """{"error":{"code":"TOKEN_REVOKED","message":"Session has been signed out."}}""".toByteArray()
                ex.sendResponseHeaders(401, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            createContext("/api/files") { ex ->
                val resp = """{"error":{"code":"TOKEN_EXPIRED","message":"Expired."}}""".toByteArray()
                ex.sendResponseHeaders(401, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
        }
        val client = OkHttpAriBackendClient(
            allowDebugHttp = true,
            allowInsecureStorageUrlForTests = true,
            onSessionUnauthorized = { unauthorizedCount++ },
        )

        val convRes = client.listConversations(apiUrl, "revoked-tok")
        val filesRes = client.listFiles(apiUrl, "expired-tok")

        assertTrue(convRes is AriResult.Failure)
        assertTrue(filesRes is AriResult.Failure)
        assertEquals(2, unauthorizedCount)
    }
}
