package com.example.ui.components

import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.AppIconKey
import com.example.data.CameraEventEntity
import com.example.data.ImageUtils
import com.example.ui.theme.ClearEmerald
import com.example.ui.theme.ElevatedContainer
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun iconForKey(iconKey: AppIconKey): ImageVector = when (iconKey) {
    AppIconKey.EUFY -> Icons.Rounded.Security
    AppIconKey.RING -> Icons.Rounded.NotificationsActive
    AppIconKey.ARLO -> Icons.Rounded.Videocam
    AppIconKey.GOOGLE_HOME -> Icons.Rounded.Home
    AppIconKey.MESSAGES -> Icons.Rounded.ChatBubble
}

@Composable
fun AppIconBadge(
    iconKey: AppIconKey,
    accentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    showBorder: Boolean = true
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(accentColor.copy(alpha = 0.2f))
            .then(
                if (showBorder) {
                    Modifier.border(
                        width = 1.5.dp,
                        color = accentColor.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(size * 0.3f)
                    )
                } else Modifier
            )
    ) {
        Icon(
            imageVector = iconForKey(iconKey),
            contentDescription = "${iconKey.displayName} icon",
            tint = accentColor,
            modifier = Modifier.size(size * 0.54f)
        )
    }
}

@Composable
fun CameraThumbnail(
    imageRef: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val drawableId = ImageUtils.resolveDrawableId(imageRef)
    if (drawableId != null) {
        Image(
            painter = painterResource(id = drawableId),
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier.background(ElevatedContainer)
        )
    } else if (imageRef.isNotBlank()) {
        AsyncImage(
            model = Uri.parse(imageRef),
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier.background(ElevatedContainer)
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.background(ElevatedContainer)
        ) {
            Icon(
                imageVector = Icons.Rounded.PhotoCamera,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun PriorityPill(
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrameInspectorSheet(
    event: CameraEventEntity,
    isBestCover: Boolean,
    isManualCover: Boolean,
    hasCopiedAction: Boolean,
    onOpenEvent: () -> Unit,
    onSetAsCover: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SlateSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = event.cameraZone,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${formatExactTime(event.capturedAtMillis)} · ${event.caption}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("inspector_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close frame preview",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, SteelBorder, RoundedCornerShape(16.dp))
            ) {
                CameraThumbnail(
                    imageRef = event.imageRef,
                    contentDescription = "${event.cameraZone} snapshot",
                    modifier = Modifier.fillMaxSize()
                )
                if (isBestCover) {
                    Surface(
                        color = (if (isManualCover) SignalAmber else ClearEmerald).copy(alpha = 0.92f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = if (isManualCover) Icons.Rounded.PushPin else Icons.Rounded.FormatListNumbered,
                                contentDescription = null,
                                tint = ObsidianCanvas,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isManualCover) {
                                    stringResource(R.string.badge_manual_cover)
                                } else {
                                    com.example.data.CameraPriorityMatcher.stripRankPrefix(
                                        com.example.data.CameraPriorityMatcher.stripAnkerEufy(event.matchLabel)
                                    ).ifBlank { "Priority Cover" }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = ObsidianCanvas,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                color = ElevatedContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Notification Title",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = com.example.data.CameraPriorityMatcher.stripAnkerEufy(event.cameraZone)
                                .ifBlank { event.cameraZone },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (event.priorityRank == 1) {
                        PriorityPill(
                            label = "Top Priority",
                            accent = ClearEmerald
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedButton(
                onClick = onOpenEvent,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_event_from_inspector_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = SignalAmber,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (hasCopiedAction) "Open Event Clip" else "Open Source App",
                    style = MaterialTheme.typography.labelLarge,
                    color = SignalAmber
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = onSetAsCover,
                enabled = !isBestCover,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalAmber,
                    contentColor = ObsidianCanvas,
                    disabledContainerColor = ElevatedContainer,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("set_cover_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isBestCover) "Current Cover Thumbnail" else stringResource(R.string.action_set_cover),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

fun formatRelativeTime(timestampMillis: Long, nowMillis: Long): String {
    val diff = nowMillis - timestampMillis
    return if (diff < 45_000L) {
        "Just now"
    } else {
        DateUtils.getRelativeTimeSpanString(
            timestampMillis,
            nowMillis,
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
        ).toString()
    }
}

fun formatExactTime(timestampMillis: Long): String {
    val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return fmt.format(Date(timestampMillis))
}

fun formatWindowDuration(seconds: Int): String = when {
    seconds < 60 -> "${seconds}s"
    seconds % 60 == 0 -> "${seconds / 60}m"
    else -> "${seconds / 60}m ${seconds % 60}s"
}
