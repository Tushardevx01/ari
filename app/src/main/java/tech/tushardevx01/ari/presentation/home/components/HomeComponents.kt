package tech.tushardevx01.ari.presentation.home.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.tushardevx01.ari.core.ui.components.AriBrandMark
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.presentation.assistant.components.StateIndicatorRow
import tech.tushardevx01.ari.presentation.assistant.components.VoiceOrbButton
import tech.tushardevx01.ari.presentation.assistant.components.openAppSettingsScreen
import tech.tushardevx01.ari.presentation.home.AriCapabilityItem
import tech.tushardevx01.ari.presentation.home.AriFeatureCatalog
import tech.tushardevx01.ari.presentation.home.formatConversationTimestamp

/**
 * Original geometric companion emblem rendered natively in Compose for the Meet ARI hero banner.
 */
@Composable
fun AriCompanionArt(
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val center = Offset(w * 0.54f, h * 0.52f)
        val radius = size.minDimension * 0.42f

        // Layered frosted outer glow halo
        drawCircle(
            color = Color.White.copy(alpha = 0.14f),
            radius = radius * 1.18f,
            center = center,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.22f),
            radius = radius * 0.90f,
            center = center,
        )

        // Luminous pearl-blue 3D sphere core
        val sphereHighlight = Offset(center.x - radius * 0.24f, center.y - radius * 0.28f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White,
                    Color(0xFFE0F2FE),
                    Color(0xFF93D5FF),
                ),
                center = sphereHighlight,
                radius = radius * 1.15f,
            ),
            radius = radius * 0.72f,
            center = center,
        )

        val arcSize = Size(radius * 1.62f, radius * 1.62f)
        val arcTopLeft = Offset(center.x - arcSize.width / 2f, center.y - arcSize.height / 2f)

        drawArc(
            color = Color.White.copy(alpha = 0.92f),
            startAngle = -55f,
            sweepAngle = 240f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = size.minDimension * 0.055f, cap = StrokeCap.Round),
        )
        drawArc(
            color = Color(0xFFBAE6FD),
            startAngle = 212f,
            sweepAngle = 62f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = size.minDimension * 0.055f, cap = StrokeCap.Round),
        )

        // Inner aperture node & visor accent
        drawCircle(
            color = Color(0xFF0F294A),
            radius = radius * 0.34f,
            center = center,
        )
        drawCircle(
            color = Color(0xFF38BDF8),
            radius = radius * 0.14f,
            center = Offset(center.x - radius * 0.12f, center.y),
        )
        drawCircle(
            color = Color(0xFF38BDF8),
            radius = radius * 0.14f,
            center = Offset(center.x + radius * 0.12f, center.y),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = radius * 0.09f,
            center = Offset(w * 0.14f, h * 0.22f),
        )
    }
}

@Composable
fun MeetAriBanner(
    onExploreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors
    val shape = RoundedCornerShape(24.dp)
    val gradient = Brush.linearGradient(
        colors = listOf(colors.gradientStart, colors.gradientEnd),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 10.dp, shape = shape, clip = false)
            .clip(shape)
            .background(gradient)
            .clickable(role = Role.Button, onClick = onExploreClick),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                color = Color.White.copy(alpha = 0.10f),
                radius = size.height * 0.76f,
                center = Offset(size.width * 0.88f, size.height * 0.20f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.07f),
                radius = size.height * 0.56f,
                center = Offset(size.width * 0.10f, size.height * 1.05f),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Meet ARI",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = Color.White,
                )
                Text(
                    text = "One intelligent assistant. Gemini, Groq & private files ready.",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = Color.White.copy(alpha = 0.92f),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .shadow(elevation = 3.dp, shape = RoundedCornerShape(50), clip = false)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                        .clickable(role = Role.Button, onClick = onExploreClick)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Explore ARI",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.gradientStart,
                    )
                }
            }

            AriCompanionArt(
                modifier = Modifier.size(102.dp),
            )
        }
    }
}

@Composable
fun QuickAccessCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    featuredGradient: Boolean,
    iconTintBg: Color,
    iconTintColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "quickCardScale",
    )
    val shape = RoundedCornerShape(22.dp)

    val cardModifier = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .heightIn(min = 140.dp)
        .shadow(
            elevation = if (featuredGradient) 10.dp else 4.dp,
            shape = shape,
            clip = false,
        )
        .clip(shape)
        .then(
            if (featuredGradient) {
                Modifier.background(
                    Brush.linearGradient(colors = listOf(colors.gradientStart, colors.gradientEnd)),
                )
            } else {
                Modifier
                    .background(colors.surface)
                    .border(width = 1.dp, color = colors.border, shape = shape)
            },
        )
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClick = onClick,
        )
        .semantics(mergeDescendants = true) {
            contentDescription = "$title. $subtitle"
        }
        .padding(15.dp)

    Column(
        modifier = cardModifier,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (featuredGradient) Color.White else iconTintBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (featuredGradient) colors.gradientStart else iconTintColor,
                    modifier = Modifier.size(19.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (featuredGradient) Color.White else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                    lineHeight = 16.sp,
                ),
                color = if (featuredGradient) Color.White.copy(alpha = 0.92f) else colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (featuredGradient) Color.White else colors.cardTintBlue),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AriIcons.ArrowUpRight,
                    contentDescription = null,
                    tint = if (featuredGradient) colors.gradientStart else colors.textPrimary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
fun RecentConversationCard(
    summary: ConversationSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors
    val shape = RoundedCornerShape(20.dp)
    val timestampLabel = formatConversationTimestamp(summary.updatedAtIso)
    val subtitle = when {
        timestampLabel != null -> "$timestampLabel · ${summary.messageCount} msgs"
        else -> "${summary.messageCount} messages"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 3.dp, shape = shape, clip = false)
            .clip(shape)
            .background(colors.surface)
            .border(width = 1.dp, color = colors.border, shape = shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "Open conversation ${summary.title}"
            }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.cardTintBlue),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AriIcons.ChatBubble,
                contentDescription = null,
                tint = colors.accentPrimary,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = summary.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(colors.cardTintBlue),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AriIcons.ArrowUpRight,
                contentDescription = null,
                tint = colors.textPrimary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
fun RecentConversationsEmptyCard(
    isSignedIn: Boolean,
    isLoading: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors
    val shape = RoundedCornerShape(20.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 3.dp, shape = shape, clip = false)
            .clip(shape)
            .background(colors.surface)
            .border(width = 1.dp, color = colors.border, shape = shape)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.cardTintBlue),
            contentAlignment = Alignment.Center,
        ) {
            AriBrandMark(modifier = Modifier.size(24.dp))
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = if (isLoading) "Syncing conversations…" else "No recent conversations yet",
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
            )
            Text(
                text = when {
                    isLoading -> "Loading saved cloud history from ARI."
                    isSignedIn -> "Tap Start New Chat below to begin your first thread."
                    else -> "Start locally below or sign in via Settings to sync history."
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        if (!isSignedIn && !isLoading) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(colors.cardTintBlue)
                    .clickable(role = Role.Button, onClick = onOpenSettings)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentPrimary,
                )
            }
        }
    }
}

@Composable
fun StartNewChatBar(
    onStartNewChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors
    val pillShape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colors.background.copy(alpha = 0f),
                        colors.background.copy(alpha = 0.92f),
                        colors.background,
                    ),
                ),
            )
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .shadow(elevation = 10.dp, shape = pillShape, clip = false)
                .clip(pillShape)
                .background(colors.surface)
                .border(width = 1.dp, color = colors.border, shape = pillShape)
                .clickable(role = Role.Button, onClick = onStartNewChat)
                .semantics { contentDescription = "Start New Chat" }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .shadow(elevation = 4.dp, shape = CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(colors.gradientStart, colors.gradientEnd),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AriIcons.ChevronRight,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }

            Text(
                text = "Start New Chat",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.textPrimary,
            )

            Row(
                modifier = Modifier.padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((-6).dp),
            ) {
                Icon(
                    imageVector = AriIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textTertiary.copy(alpha = 0.40f),
                    modifier = Modifier.size(16.dp),
                )
                Icon(
                    imageVector = AriIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textTertiary.copy(alpha = 0.65f),
                    modifier = Modifier.size(16.dp),
                )
                Icon(
                    imageVector = AriIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AriCapabilitiesSheet(
    onDismiss: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenVoice: () -> Unit,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AriBrandMark(modifier = Modifier.size(28.dp))
                    Column {
                        Text(
                            text = "ARI Capabilities",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Current functionality and upcoming roadmap",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textTertiary,
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "avail_hdr") {
                    Text(
                        text = "AVAILABLE NOW",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.success,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                items(
                    items = AriFeatureCatalog.availableFeatures,
                    key = { "avail_${it.title}" },
                ) { item ->
                    CapabilityRow(
                        item = item,
                        onClick = when (item.title) {
                            "Gemini & Groq Chat", "Auto Mode & Fallback" -> {
                                {
                                    onDismiss()
                                    onOpenChat()
                                }
                            }
                            "Private File Attachments" -> {
                                {
                                    onDismiss()
                                    onOpenFiles()
                                }
                            }
                            "Explicit Voice Input & Speech" -> {
                                {
                                    onDismiss()
                                    onOpenVoice()
                                }
                            }
                            "Local Offline Commands" -> {
                                {
                                    onDismiss()
                                    onOpenChat()
                                }
                            }
                            else -> null
                        },
                    )
                }

                item(key = "plan_hdr") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "PLANNED (NOT ACTIVE YET)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textTertiary,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                items(
                    items = AriFeatureCatalog.plannedFeatures,
                    key = { "plan_${it.title}" },
                ) { item ->
                    CapabilityRow(
                        item = item,
                        onClick = null,
                    )
                }
            }
        }
    }
}

@Composable
private fun CapabilityRow(
    item: AriCapabilityItem,
    onClick: (() -> Unit)?,
) {
    val colors = AriTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val badgeBg = if (item.isAvailable) colors.success.copy(alpha = 0.14f) else colors.surfaceElevated
    val badgeText = if (item.isAvailable) colors.success else colors.textTertiary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(elevation = 2.dp, shape = RoundedCornerShape(18.dp), clip = false)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
            )
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(badgeBg)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = if (item.isAvailable) "Ready" else "Planned",
                style = MaterialTheme.typography.labelSmall,
                color = badgeText,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoicePreviewSheet(
    assistantState: AssistantState,
    hapticsEnabled: Boolean,
    partialTranscript: String? = null,
    voiceError: String? = null,
    isPermissionPermanentlyDenied: Boolean = false,
    onVoiceButtonTapped: () -> Unit,
    onDismissVoiceError: () -> Unit = {},
    onStateSelected: (AssistantState) -> Unit,
    onOpenChat: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AriTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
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
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Voice Assistant",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Explicit-permission voice input · Wake-word disabled",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textTertiary,
                    )
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

            VoiceOrbButton(
                state = assistantState,
                hapticsEnabled = hapticsEnabled,
                onClick = onVoiceButtonTapped,
                size = 148.dp,
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = assistantState.displayLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = partialTranscript?.let { "Heard: \"$it\"" }
                        ?: voiceError
                        ?: assistantState.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (voiceError != null) colors.danger else colors.textSecondary,
                )
            }

            if (voiceError != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (isPermissionPermanentlyDenied) {
                        Text(
                            text = "Open App Settings",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accentPrimary,
                            modifier = Modifier.clickable { openAppSettingsScreen(context) },
                        )
                    }
                    Text(
                        text = "Dismiss",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.clickable(onClick = onDismissVoiceError),
                    )
                }
            }

            StateIndicatorRow(
                selectedState = assistantState,
                onStateSelected = onStateSelected,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .shadow(elevation = 6.dp, shape = RoundedCornerShape(50), clip = false)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.linearGradient(colors = listOf(colors.gradientStart, colors.gradientEnd)),
                    )
                    .clickable(role = Role.Button) {
                        onDismiss()
                        onOpenChat()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Open Chat Workspace",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White,
                )
            }
        }
    }
}
