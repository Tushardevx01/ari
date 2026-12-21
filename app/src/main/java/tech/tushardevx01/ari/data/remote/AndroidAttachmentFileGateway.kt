package tech.tushardevx01.ari.data.remote

import android.content.Context
import androidx.core.content.FileProvider
import tech.tushardevx01.ari.domain.model.StoredFile
import java.io.File

interface AttachmentFileGateway {
    fun destinationFor(file: StoredFile): File
    fun toShareableContentUri(file: File): String?
}

class AndroidAttachmentFileGateway(
    context: Context,
) : AttachmentFileGateway {

    private val appContext = context.applicationContext

    override fun destinationFor(file: StoredFile): File {
        val attachmentsDir = File(appContext.filesDir, "attachments").apply {
            if (!exists()) mkdirs()
        }
        val cleanName = file.filename
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.')
            .ifEmpty { "attachment" }
            .take(120)
        return File(attachmentsDir, "${file.id}_$cleanName")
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
}
