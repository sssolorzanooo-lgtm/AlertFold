package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BundleStatus
import com.example.data.BundleWithEvents
import com.example.data.CameraEventEntity
import com.example.ui.ActiveSimulationState
import com.example.ui.components.AppIconBadge
import com.example.ui.components.CameraThumbnail
import com.example.ui.components.PriorityPill
import com.example.ui.components.formatExactTime
import com.example.ui.components.formatRelativeTime
import com.example.ui.components.formatWindowDuration
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.ClearEmerald
import com.example.ui.theme.CoralContainer
import com.example.ui.theme.ElevatedContainer
import com.example.ui.theme.GraphiteContainer
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BundlesScreen(
    bundles: List<BundleWithEvents>,
    activeRulesCount: Int,
    totalAlertsFolded: Int,
    notificationsSaved: Int,
    hasNotificationPermission: Boolean,
    hasNotificationAccess: Boolean,
    cameraOrderPreview: String,
    nowMillis: Long,
    activeSimulation: ActiveSimulationState?,
    onPermissionResult: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onToggleExpand: (bundleId: String, currentlyExpanded: Boolean) -> Unit,
    onDismissBundle: (bundleId: String, title: String) -> Unit,
    onOpenApp: (packageName: String, appName: String) -> Unit,
    onReapplyPriority: (bundleId: String) -> Unit,
    onInspectEvent: (bundleId: String, event: CameraEventEntity) -> Unit,
    onOpenEvent: (event: CameraEventEntity, fallbackPackageName: String, appName: String) -> Unit,
    onGoToRules: () -> Unit,
    onGoToSimulate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val amberGlow = SignalAmber.copy(alpha = 0.14f)

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(amberGlow, Color.Transparent),
                        center = Offset(size.width * 0.85f, 0f),
                        radius = size.width * 0.9f
                    ),
                    radius = size.width * 0.9f,
                    center = Offset(size.width * 0.85f, 0f)
                )
            }
            .testTag("bundles_list")
    ) {
        item(key = "header") {
            BundlesHeader(
                activeRulesCount = activeRulesCount,
                bundleCount = bundles.size,
                totalAlertsFolded = totalAlertsFolded,
                notificationsSaved = notificationsSaved,
                activeSimulation = activeSimulation,
                onGoToSimulate = onGoToSimulate
            )
        }

        if (bundles.isEmpty()) {
            item(key = "empty_state") {
                FreshSetupCard(
                    hasNotificationPermission = hasNotificationPermission,
                    hasNotificationAccess = hasNotificationAccess,
                    activeRulesCount = activeRulesCount,
                    cameraOrderPreview = cameraOrderPreview,
                    onPermissionResult = onPermissionResult,
                    onOpenNotificationAccess = onOpenNotificationAccess,
                    onGoToRules = onGoToRules
                )
            }
        } else {
            items(
                items = bundles,
                key = { it.bundle.id }
            ) { item ->
                val dismissState = rememberSwipeToDismissBoxState()
                LaunchedEffect(dismissState.currentValue) {
                    if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart ||
                        dismissState.currentValue == SwipeToDismissBoxValue.StartToEnd
                    ) {
                        onDismissBundle(item.bundle.id, item.bundle.title)
                    }
                }

                SwipeToDismissBox(
                    state = dismissState,
                    backgroundContent = {
                        val isDismissing = dismissState.targetValue != SwipeToDismissBoxValue.Settled
                        val alignment = if (dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                            Alignment.CenterStart
                        } else Alignment.CenterEnd
                        Box(
                            contentAlignment = alignment,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (isDismissing) CoralContainer else GraphiteContainer)
                                .padding(horizontal = 24.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = "Swipe to dismiss bundle",
                                    tint = AlertCoral
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Dismiss bundle",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AlertCoral
                                )
                            }
                        }
                    },
                    content = {
                        AlertBundleCard(
                            item = item,
                            nowMillis = nowMillis,
                            onToggleExpand = { onToggleExpand(item.bundle.id, item.bundle.isExpanded) },
                            onOpenApp = { onOpenApp(item.bundle.packageName, item.bundle.appName) },
                            onReapplyPriority = { onReapplyPriority(item.bundle.id) },
                            onInspectEvent = { ev -> onInspectEvent(item.bundle.id, ev) },
                            onOpenEvent = { ev -> onOpenEvent(ev, item.bundle.packageName, item.bundle.appName) }
                        )
                    }
                )
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun BundlesHeader(
    activeRulesCount: Int,
    bundleCount: Int,
    totalAlertsFolded: Int,
    notificationsSaved: Int,
    activeSimulation: ActiveSimulationState?,
    onGoToSimulate: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Surface(
                        color = AmberContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(SignalAmber)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "$activeRulesCount ACTIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.bundles_header_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = onGoToSimulate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalAmber,
                    contentColor = ObsidianCanvas
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("header_simulate_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = "Test", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (bundleCount > 0) {
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricPill(
                    label = "Bundles",
                    value = bundleCount.toString(),
                    accent = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    label = "Folded Alerts",
                    value = totalAlertsFolded.toString(),
                    accent = SignalAmber,
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    label = "Clutter Saved",
                    value = notificationsSaved.toString(),
                    accent = ClearEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        AnimatedVisibility(visible = activeSimulation != null) {
            activeSimulation?.let { sim ->
                Surface(
                    color = AmberContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .border(1.dp, SignalAmber.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    color = SignalAmber,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Burst streaming · ${sim.scenarioTitle}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "${sim.framesSent}/${sim.totalFrames}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalAmber
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { sim.framesSent.toFloat() / sim.totalFrames.coerceAtLeast(1) },
                            color = SignalAmber,
                            trackColor = SlateSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SlateSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AlertBundleCard(
    item: BundleWithEvents,
    nowMillis: Long,
    onToggleExpand: () -> Unit,
    onOpenApp: () -> Unit,
    onReapplyPriority: () -> Unit,
    onInspectEvent: (CameraEventEntity) -> Unit,
    onOpenEvent: (CameraEventEntity) -> Unit
) {
    val bundle = item.bundle
    val events = item.sortedEvents
    val best = item.bestEvent
    val appAccent = Color(bundle.accentHex)
    val isCollecting = bundle.status == BundleStatus.COLLECTING
    val borderColor = when {
        isCollecting -> SignalAmber.copy(alpha = 0.65f)
        bundle.isExpanded -> appAccent.copy(alpha = 0.45f)
        else -> SteelBorder
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (bundle.isExpanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "timeline_chevron"
    )

    Surface(
        color = SlateSurface,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(20.dp))
            .testTag("bundle_card_${bundle.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Hero winning thumbnail selected by device title priority order
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clickable(enabled = best != null) {
                        best?.let { onInspectEvent(it) }
                    }
            ) {
                CameraThumbnail(
                    imageRef = best?.imageRef.orEmpty(),
                    contentDescription = best?.let { "${it.cameraZone} thumbnail" } ?: bundle.title,
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to ObsidianCanvas.copy(alpha = 0.55f),
                                0.32f to Color.Transparent,
                                0.58f to Color.Transparent,
                                1.0f to ObsidianCanvas.copy(alpha = 0.9f)
                            )
                        )
                )

                // Source app icon badge
                Surface(
                    color = ObsidianCanvas.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 5.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        AppIconBadge(
                            iconKey = bundle.iconKey,
                            accentColor = appAccent,
                            size = 24.dp,
                            showBorder = false
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = bundle.appName,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Winning device title priority badge
                val (badgeText, badgeColor, badgeIcon) = when {
                    isCollecting -> Triple(
                        stringResource(R.string.badge_collecting),
                        SignalAmber,
                        Icons.Rounded.NotificationsActive
                    )
                    bundle.isManualCover -> Triple(
                        stringResource(R.string.badge_manual_cover),
                        SignalAmber,
                        Icons.Rounded.PushPin
                    )
                    best != null && com.example.data.CameraPriorityMatcher.isRingingEvent(best) -> Triple(
                        com.example.data.CameraPriorityMatcher.formatEventLabel(best),
                        SignalAmber,
                        Icons.Rounded.NotificationsActive
                    )
                    best != null && best.priorityRank > 0 -> Triple(
                        com.example.data.CameraPriorityMatcher.formatEventLabel(best),
                        ClearEmerald,
                        Icons.Rounded.FormatListNumbered
                    )
                    else -> Triple(
                        best?.cameraZone ?: "Latest",
                        SignalAmber,
                        Icons.Rounded.NotificationsActive
                    )
                }

                Surface(
                    color = badgeColor.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = ObsidianCanvas,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianCanvas,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = bundle.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitleText = best?.caption?.trim().orEmpty()
                        if (subtitleText.isNotEmpty()) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = ObsidianCanvas.copy(alpha = 0.82f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.border(
                            1.dp,
                            Color.White.copy(alpha = 0.16f),
                            RoundedCornerShape(10.dp)
                        )
                    ) {
                        val spanLabel = if (item.spanSeconds > 0) " · ${item.spanSeconds}s" else ""
                        Text(
                            text = "${events.size} alerts$spanLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalAmber,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Summary body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatRelativeTime(bundle.updatedAtMillis, nowMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (best != null && best.priorityRank > 0) {
                        PriorityPill(
                            label = "Cover: ${best.matchLabel}",
                            accent = ClearEmerald
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = bundle.movementSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(5.dp))

                Text(
                    text = bundle.selectionRationale,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isCollecting) {
                    val remainingSec = ((bundle.windowEndsAtMillis - nowMillis) / 1000L)
                        .toInt()
                        .coerceAtLeast(0)
                    val progress = 1f - (remainingSec.toFloat() / bundle.windowSeconds.coerceAtLeast(1))
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Window closes in ${formatWindowDuration(remainingSec)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalAmber
                        )
                        Text(
                            text = "${events.size} queued",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        color = SignalAmber,
                        trackColor = ElevatedContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onOpenApp,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberContainer,
                            contentColor = SignalAmber
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_app_${bundle.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_open_app),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onReapplyPriority,
                        border = BorderStroke(1.dp, SteelBorder),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reapply_priority_${bundle.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatListNumbered,
                            contentDescription = null,
                            tint = SignalAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isCollecting) {
                                stringResource(R.string.action_summarize_now)
                            } else {
                                stringResource(R.string.action_reapply_priority)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = SteelBorder)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onToggleExpand() }
                        .padding(horizontal = 4.dp)
                        .testTag("expand_timeline_${bundle.id}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (bundle.isExpanded) {
                            stringResource(R.string.action_collapse_timeline)
                        } else {
                            "${stringResource(R.string.action_expand_timeline)} (${events.size} alerts)"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = SignalAmber
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (bundle.isExpanded) "Collapse timeline" else "Expand timeline",
                        tint = SignalAmber,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(chevronRotation)
                    )
                }

                AnimatedVisibility(
                    visible = bundle.isExpanded,
                    enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 4.dp)
                    ) {
                        events.forEachIndexed { index, event ->
                            TimelineEventRow(
                                event = event,
                                isBest = event.id == best?.id,
                                isManual = bundle.isManualCover && event.id == best?.id,
                                isFirst = index == 0,
                                isLast = index == events.lastIndex,
                                onOpenEvent = { onOpenEvent(event) },
                                onInspectThumbnail = { onInspectEvent(event) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineEventRow(
    event: CameraEventEntity,
    isBest: Boolean,
    isManual: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onOpenEvent: () -> Unit,
    onInspectThumbnail: () -> Unit
) {
    val nodeColor = when {
        isBest && isManual -> SignalAmber
        isBest -> ClearEmerald
        else -> MaterialTheme.colorScheme.outline
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onOpenEvent() }
            .padding(vertical = 6.dp)
            .testTag("timeline_event_${event.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(22.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(16.dp)
                    .background(if (isFirst) Color.Transparent else SteelBorder)
            )
            Box(
                modifier = Modifier
                    .size(if (isBest) 11.dp else 8.dp)
                    .clip(CircleShape)
                    .background(nodeColor)
            )
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(28.dp)
                    .background(if (isLast) Color.Transparent else SteelBorder)
            )
        }

        Spacer(modifier = Modifier.width(6.dp))

        Box(
            modifier = Modifier
                .width(86.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(
                    width = if (isBest) 1.5.dp else 1.dp,
                    color = if (isBest) nodeColor else SteelBorder,
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable { onInspectThumbnail() }
                .testTag("inspect_thumb_${event.id}")
        ) {
            CameraThumbnail(
                imageRef = event.imageRef,
                contentDescription = "Inspect ${event.cameraZone} thumbnail",
                modifier = Modifier.fillMaxSize()
            )
            if (isBest) {
                Surface(
                    color = nodeColor,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(3.dp)
                ) {
                    Text(
                        text = if (isManual) "PIN" else "COVER",
                        style = MaterialTheme.typography.labelSmall,
                        color = ObsidianCanvas,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = event.cameraZone,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isBest) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = formatExactTime(event.capturedAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = event.caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                PriorityPill(
                    label = if (event.priorityRank > 0) "Priority #${event.priorityRank}" else "Unranked",
                    accent = when {
                        isBest -> ClearEmerald
                        event.priorityRank > 0 -> SignalAmber
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Open clip",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalAmber
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open ${event.cameraZone} event",
                        tint = SignalAmber,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FreshSetupCard(
    hasNotificationPermission: Boolean,
    hasNotificationAccess: Boolean,
    activeRulesCount: Int,
    cameraOrderPreview: String,
    onPermissionResult: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onGoToRules: () -> Unit
) {
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onPermissionResult()
    }

    Surface(
        color = SlateSurface,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .border(1.dp, SteelBorder, RoundedCornerShape(22.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(AmberContainer)
                        .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = SignalAmber,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.bundles_empty_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.bundles_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            SetupStepRow(
                icon = if (hasNotificationPermission) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive,
                title = "System Notifications",
                subtitle = if (hasNotificationPermission) {
                    "Ready to post folded summaries"
                } else {
                    "Allow EufyAlert to post summary alerts"
                },
                isComplete = hasNotificationPermission,
                actionLabel = if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Allow" else null,
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            SetupStepRow(
                icon = if (hasNotificationAccess) Icons.Rounded.CheckCircle else Icons.Rounded.Shield,
                title = "Notification Access",
                subtitle = if (hasNotificationAccess) {
                    "Keeps originals until bundled summary posts"
                } else {
                    "Grant access so EufyAlert can read & bundle Eufy alerts"
                },
                isComplete = hasNotificationAccess,
                actionLabel = if (hasNotificationAccess) "Manage" else "Allow",
                onAction = onOpenNotificationAccess
            )

            Spacer(modifier = Modifier.height(10.dp))

            SetupStepRow(
                icon = Icons.Rounded.FormatListNumbered,
                title = "Device Title Order",
                subtitle = cameraOrderPreview.ifBlank { "Add your device notification titles" },
                isComplete = cameraOrderPreview.isNotBlank(),
                actionLabel = "Edit",
                onAction = onGoToRules
            )

            Spacer(modifier = Modifier.height(10.dp))

            SetupStepRow(
                icon = Icons.Rounded.Tune,
                title = "App Bundling Rules",
                subtitle = if (activeRulesCount > 0) {
                    "$activeRulesCount active rule${if (activeRulesCount == 1) "" else "s"} ready"
                } else {
                    "Enable Eufy Security or another app rule"
                },
                isComplete = activeRulesCount > 0,
                actionLabel = "Set Up",
                onAction = onGoToRules
            )

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = onGoToRules,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalAmber,
                    contentColor = ObsidianCanvas
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("empty_open_rules_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.bundles_empty_cta),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun SetupStepRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isComplete: Boolean,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Surface(
        color = ElevatedContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (isComplete) ClearEmerald.copy(alpha = 0.25f) else SteelBorder,
                RoundedCornerShape(14.dp)
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isComplete) ClearEmerald else SignalAmber,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (actionLabel != null) {
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onAction,
                    border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.45f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = SignalAmber
                    )
                }
            }
        }
    }
}
