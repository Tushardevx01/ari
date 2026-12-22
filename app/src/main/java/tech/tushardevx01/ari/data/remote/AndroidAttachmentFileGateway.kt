package tech.tushardevx01.ari.data.remote

import android.content.Context
import androidx.core.content.FileProvider
import tech.tushardevx01.ari.domain.model.StoredFile
import java.io.File
import java.nio.file.Files

interface AttachmentFileGateway {
    fun destinationFor(file: StoredFile): File
    fun toShareableContentUri(file: File): String?
    fun deleteCachedFile(file: StoredFile): Boolean = false
}

class AndroidAttachmentFileGateway(
    context: Context,
) : AttachmentFileGateway {

    private val appContext = context.applicationContext

    override fun destinationFor(file: StoredFile): File {
        val attachmentsDir = File(appContext.filesDir, "attachments").apply {
            if (!exists()) mkdirs()
        }
        val cleanName = sanitizeCachedFilename(file.filename)
        val safeId = if (isSafeAttachmentId(file.id)) file.id else "invalid"
        return File(attachmentsDir, "${safeId}_$cleanName")
    }

    override fun toShareableContentUri(file: File): String? {
        return runCatching {
            FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file,
            ).toString()
        }.getOrNull()
    }

    override fun deleteCachedFile(file: StoredFile): Boolean {
        if (!isSafeAttachmentId(file.id)) return false
        val attachmentsDir = File(appContext.filesDir, "attachments")
        if (!attachmentsDir.exists() || !attachmentsDir.isDirectory) return false
        val expected = File(attachmentsDir, "${file.id}_${sanitizeCachedFilename(file.filename)}")
        return deleteCachedAttachmentFiles(
            attachmentsDir = attachmentsDir,
            fileId = file.id,
            expectedDestination = expected,
        )
    }

    companion object {
        private val SAFE_ATTACHMENT_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

        internal fun isSafeAttachmentId(id: String): Boolean {
            return SAFE_ATTACHMENT_ID_REGEX.matches(id) && !id.contains("..")
        }

        internal fun sanitizeCachedFilename(filename: String): String {
            return filename
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('.')
                .ifEmpty { "attachment" }
                .take(120)
        }

        /**
         * Safely deletes any cached file matching `<fileId>_*` strictly inside [attachmentsDir].
         * Blocks path traversal, symlink escapes outside [attachmentsDir], and sibling deletions.
         */
        internal fun deleteCachedAttachmentFiles(
            attachmentsDir: File,
            fileId: String,
            expectedDestination: File? = null,
        ): Boolean {
            if (!isSafeAttachmentId(fileId)) return false
            if (!attachmentsDir.exists() || !attachmentsDir.isDirectory) return false
            if (runCatching { Files.isSymbolicLink(attachmentsDir.toPath()) }.getOrDefault(false)) {
                return false
            }
            val canonicalRoot = runCatching { attachmentsDir.canonicalFile }.getOrNull() ?: return false
            val prefix = "${fileId}_"

            val candidates = linkedSetOf<File>()
            if (expectedDestination != null && expectedDestination.name.startsWith(prefix)) {
                candidates += expectedDestination
            }
            attachmentsDir.listFiles()?.forEach { child ->
                if (child.name.startsWith(prefix)) {
                    candidates += child
                }
            }

            var deletedAny = false
            for (candidate in candidates) {
                if (runCatching { Files.isSymbolicLink(candidate.toPath()) }.getOrDefault(false)) {
                    continue
                }
                if (!candidate.exists() || !candidate.isFile) continue
                val canonicalCandidate = runCatching { candidate.canonicalFile }.getOrNull() ?: continue
                if (canonicalCandidate.parentFile != canonicalRoot) continue
                if (!canonicalCandidate.name.startsWith(prefix)) continue
                if (candidate.delete()) {
                    deletedAny = true
                }
            }
            return deletedAny
        }
    }
}
