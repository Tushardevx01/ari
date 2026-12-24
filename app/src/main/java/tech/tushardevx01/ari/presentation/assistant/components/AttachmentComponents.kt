package tech.tushardevx01.ari.presentation.assistant.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.presentation.assistant.AttachmentUploadStage
import tech.tushardevx01.ari.presentation.assistant.ConversationAttachmentUiState
import tech.tushardevx01.ari.presentation.assistant.PendingAttachmentUiState
import tech.tushardevx01.ari.presentation.assistant.RemoteFileDownloadStage
import java.util.Locale

fun attachmentIconForMime(mimeType: String): ImageVector {
    val lower = mimeType.lowercase(Locale.US)
    return when {
        lower.startsWith("image/") -> AriIcons.ImageFile
        lower.startsWith("audio/") -> AriIcons.AudioFile
        else -> AriIcons.FileText
    }
}

fun formatHumanFileSize(bytes: Long): String {
    if (bytes < 1_024L) return "$bytes B"
    val kb = bytes / 1_024.0
    if (kb < 1_024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1_024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

@Composable
fun AttachmentPreviewStrip(
    items: List<PendingAttachmentUiState>,
    bannerError: String?,
    uploadableCount: Int,
    onUploadAll: () -> Unit,
    onClearCompleted: () -> Unit,
    onRemove: (String) -> Unit,
    onRetry: (String) -> Unit,
    onCancelUpload: (String) -> Unit,
    onDismissBannerError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors
    if (items.isEmpty() && bannerError == null) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (bannerError != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.danger.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = bannerError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.danger,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDismissBannerError)
                        .semantics { contentDescription = "Dismiss attachment notice" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AriIcons.Close,
                        contentDescription = null,
                        tint = colors.danger,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        if (items.isNotEmpty()) {
            val hasCompleted = items.any { it.status == AttachmentUploadStage.COMPLETED }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Attachments (${items.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasCompleted) {
                        Text(
                            text = "Clear done",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textTertiary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClick = onClearCompleted)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                    if (uploadableCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accentMuted)
                                .border(
                                    1.dp,
                                    colors.accentPrimary.copy(alpha = 0.45f),
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable(role = Role.Button, onClick = onUploadAll)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Upload ($uploadableCount)",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accentPrimary,
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 176.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(items = items, key = { it.localId }) { item ->
                    PendingAttachmentRow(
                        item = item,
                        onRemove = { onRemove(item.localId) },
                        onRetry = { onRetry(item.localId) },
                        onCancel = { onCancelUpload(item.localId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PendingAttachmentRow(
    item: PendingAttachmentUiState,
    onRemove: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = AriTheme.colors
    val statusText = when (item.status) {
        AttachmentUploadStage.PENDING -> "Pending"
        AttachmentUploadStage.UPLOADING -> "Uploading ${(item.progressFraction * 100).toInt()}%"
        AttachmentUploadStage.COMPLETED -> "Uploaded"
        AttachmentUploadStage.FAILED -> "Failed"
        AttachmentUploadStage.CANCELLED -> "Cancelled"
    }
    val statusColor = when (item.status) {
        AttachmentUploadStage.COMPLETED -> colors.success
        AttachmentUploadStage.FAILED -> colors.danger
        AttachmentUploadStage.CANCELLED -> colors.warning
        AttachmentUploadStage.UPLOADING -> colors.accentPrimary
        AttachmentUploadStage.PENDING -> colors.textTertiary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.background)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = attachmentIconForMime(item.mimeType),
                contentDescription = null,
                tint = colors.accentPrimary,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.filename,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${formatHumanFileSize(item.sizeBytes)} · $statusText",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                )
            }
            if (item.canRetry &&
                (item.status == AttachmentUploadStage.FAILED || item.status == AttachmentUploadStage.CANCELLED)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .clickable(role = Role.Button, onClick = onRetry)
                        .semantics { contentDescription = "Retry upload" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AriIcons.Refresh,
                        contentDescription = null,
                        tint = colors.accentPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (item.status == AttachmentUploadStage.UPLOADING) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .clickable(role = Role.Button, onClick = onCancel)
                        .semantics { contentDescription = "Cancel upload" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AriIcons.Stop,
                        contentDescription = null,
                        tint = colors.danger,
                        modifier = Modifier.size(14.dp),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onRemove)
                        .semantics { contentDescription = "Remove attachment" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AriIcons.Close,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        if (item.status == AttachmentUploadStage.UPLOADING) {
            LinearProgressIndicator(
                progress = { item.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = colors.accentPrimary,
                trackColor = colors.surfaceSubtle,
            )
        }

        if (item.errorMessage != null) {
            Text(
                text = item.errorMessage,
                style = MaterialTheme.typography.labelSmall,
                color = colors.danger,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationAttachmentsSheet(
    attachments: List<ConversationAttachmentUiState>,
    activeConversationId: String?,
    isSignedIn: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onAddAttachments: () -> Unit,
    onRefresh: () -> Unit,
    onDownload: (String) -> Unit,
    onRequestDelete: (StoredFile) -> Unit,
    pendingAttachments: List<PendingAttachmentUiState> = emptyList(),
    attachmentBannerError: String? = null,
    uploadableCount: Int = 0,
    onUploadAllPending: () -> Unit = {},
    onClearCompletedPending: () -> Unit = {},
    onRemovePending: (String) -> Unit = {},
    onRetryPending: (String) -> Unit = {},
    onCancelPending: (String) -> Unit = {},
    onDismissAttachmentBannerError: () -> Unit = {},
) {
    val colors = AriTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Attachments",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = when {
                            !isSignedIn -> "Sign in via Settings to access cloud attachments"
                            activeConversationId != null -> "Files in this conversation"
                            else -> "Your uploaded files"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textTertiary,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isSignedIn) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceElevated)
                                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button, onClick = onRefresh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = AriIcons.Refresh,
                                contentDescription = "Refresh attachments",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.accentMuted)
                            .border(
                                1.dp,
                                colors.accentPrimary.copy(alpha = 0.4f),
                                RoundedCornerShape(10.dp),
                            )
                            .clickable(role = Role.Button) {
                                onAddAttachments()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = AriIcons.Plus,
                            contentDescription = null,
                            tint = colors.accentPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Attach",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accentPrimary,
                        )
                    }
                }
            }

            if (pendingAttachments.isNotEmpty() || attachmentBannerError != null) {
                AttachmentPreviewStrip(
                    items = pendingAttachments,
                    bannerError = attachmentBannerError,
                    uploadableCount = uploadableCount,
                    onUploadAll = onUploadAllPending,
                    onClearCompleted = onClearCompletedPending,
                    onRemove = onRemovePending,
                    onRetry = onRetryPending,
                    onCancelUpload = onCancelPending,
                    onDismissBannerError = onDismissAttachmentBannerError,
                )
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.danger,
                )
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

            when {
                isLoading && attachments.isEmpty() -> {
                    Text(
                        text = "Loading attachments…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }

                attachments.isEmpty() -> {
                    Text(
                        text = if (isSignedIn) {
                            "No attachments uploaded yet. Tap Attach or the paperclip button to select files."
                        } else {
                            "Sign in with your ARI access code in Settings to upload and manage files."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(items = attachments, key = { it.file.id }) { item ->
                            val file = item.file
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(elevation = 2.dp, shape = RoundedCornerShape(18.dp), clip = false)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(colors.surface)
                                    .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(colors.cardTintBlue),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = attachmentIconForMime(file.mimeType),
                                            contentDescription = null,
                                            tint = colors.accentPrimary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.filename,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "${formatHumanFileSize(file.sizeBytes)} · ${file.mimeType}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    val downloadEnabled =
                                        item.downloadStage != RemoteFileDownloadStage.DOWNLOADING && !item.isDeleting
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.surfaceElevated)
                                            .clickable(enabled = downloadEnabled, role = Role.Button) {
                                                onDownload(file.id)
                                            }
                                            .semantics {
                                                contentDescription = if (item.downloadStage == RemoteFileDownloadStage.DOWNLOADED) {
                                                    "Open ${file.filename}"
                                                } else {
                                                    "Download ${file.filename}"
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (item.downloadStage == RemoteFileDownloadStage.DOWNLOADED) {
                                                AriIcons.Check
                                            } else {
                                                AriIcons.Download
                                            },
                                            contentDescription = null,
                                            tint = if (item.downloadStage == RemoteFileDownloadStage.DOWNLOADED) {
                                                colors.success
                                            } else {
                                                colors.accentPrimary
                                            },
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = !item.isDeleting, role = Role.Button) {
                                                onRequestDelete(file)
                                            }
                                            .semantics { contentDescription = "Delete ${file.filename}" },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = AriIcons.Trash,
                                            contentDescription = null,
                                            tint = if (item.isDeleting) colors.textTertiary.copy(alpha = 0.4f) else colors.textTertiary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }

                                if (item.downloadStage == RemoteFileDownloadStage.DOWNLOADING) {
                                    LinearProgressIndicator(
                                        progress = { item.downloadProgress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = colors.accentPrimary,
                                        trackColor = colors.surfaceSubtle,
                                    )
                                }

                                if (item.errorMessage != null) {
                                    Text(
                                        text = item.errorMessage,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.danger,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DeleteAttachmentDialog(
    file: StoredFile,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AriTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Text(
                text = "Delete attachment?",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = "Delete \"${file.filename}\"? This permanently removes the stored attachment from ARI cloud storage.",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = "Delete",
                    color = colors.danger,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Cancel",
                    color = colors.textSecondary,
                )
            }
        },
    )
}
