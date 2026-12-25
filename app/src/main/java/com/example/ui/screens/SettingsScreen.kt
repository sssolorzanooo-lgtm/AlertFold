package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CameraPriorityEntity
import com.example.data.UserPreferences
import com.example.ui.components.formatWindowDuration
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.ClearEmerald
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBorder

private val DEFAULT_WINDOW_PRESETS = listOf(15, 30, 45, 60, 120, 300)
private val SETTLE_DELAY_PRESETS = listOf(2, 3, 5, 8)
private val AUTO_DELETE_DAY_PRESETS = listOf(1, 2, 3, 7, 14, 30, 0)

@Composable
fun SettingsScreen(
    hasNotificationPermission: Boolean,
    hasNotificationAccess: Boolean,
    preferences: UserPreferences,
    cameraPriorities: List<CameraPriorityEntity>,
    dismissedCount: Int,
    onPermissionResult: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onToggleAutoNotify: (Boolean) -> Unit,
    onToggleAutoDismissOriginals: (Boolean) -> Unit,
    onSelectSettleDelay: (Int) -> Unit,
    onSelectDefaultWindow: (Int) -> Unit,
    onChangeContinueWindow: (Int) -> Unit,
    onChangeMaxShadeRows: (Int) -> Unit,
    onToggleOverflowLink: (Boolean) -> Unit,
    onSendShadePreview: () -> Unit,
    onEditCameraOrder: () -> Unit,
    onBackupDevices: () -> Unit,
    onRestoreDevices: () -> Unit,
    onSelectAutoDeleteDays: (Int) -> Unit,
    onClearDismissed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onPermissionResult()
    }

    val enabledOrder = cameraPriorities.filter { it.enabled }.sortedBy { it.sortOrder }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen")
    ) {
        item(key = "settings_header") {
            Column {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.settings_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Notification Access & Auto-Dismiss card
        item(key = "listener_access_card") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (hasNotificationAccess) ClearEmerald.copy(alpha = 0.4f) else SignalAmber.copy(alpha = 0.45f),
                        RoundedCornerShape(20.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (hasNotificationAccess) EmeraldContainer else AmberContainer)
                        ) {
                            Icon(
                                imageVector = if (hasNotificationAccess) Icons.Rounded.CheckCircle else Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = if (hasNotificationAccess) ClearEmerald else SignalAmber,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Notification Access",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (hasNotificationAccess) {
                                    "Enabled — watching apps active in Rules"
                                } else {
                                    "Required to read & dismiss Eufy alerts"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasNotificationAccess) ClearEmerald else SignalAmber
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-dismiss original alerts",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Clear originals only after EufyAlert posts the bundled summary",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.autoDismissOriginals,
                            onCheckedChange = onToggleAutoDismissOriginals,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianCanvas,
                                checkedTrackColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("settings_autodismiss_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Thumbnail settle wait (early exit on image)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Waits up to ${preferences.thumbnailSettleSeconds}s per alert for a picture before adding it to the bundle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        SETTLE_DELAY_PRESETS.forEach { sec ->
                            val selected = preferences.thumbnailSettleSeconds == sec
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectSettleDelay(sec) },
                                label = { Text("${sec}s") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmberContainer,
                                    selectedLabelColor = SignalAmber
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("settle_delay_${sec}s")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = onOpenNotificationAccess,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasNotificationAccess) AmberContainer else SignalAmber,
                            contentColor = if (hasNotificationAccess) SignalAmber else ObsidianCanvas
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_notification_access_button")
                    ) {
                        Text(
                            text = if (hasNotificationAccess) "Manage Notification Access" else "Enable Notification Access"
                        )
                    }
                }
            }
        }

        // System notification status & shade preview
        item(key = "notifications_card") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SteelBorder, RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (hasNotificationPermission) EmeraldContainer else AmberContainer)
                        ) {
                            Icon(
                                imageVector = if (hasNotificationPermission) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = if (hasNotificationPermission) ClearEmerald else SignalAmber,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.settings_notif_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (hasNotificationPermission) "Ready to post grouped previews" else "Permission needed for shade alerts",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasNotificationPermission) ClearEmerald else SignalAmber
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-post summarized notifications",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Mirror completed bundles into your Android drawer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.autoNotifyEnabled,
                            onCheckedChange = onToggleAutoNotify,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianCanvas,
                                checkedTrackColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("settings_autonotify_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Button(
                            onClick = {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalAmber,
                                contentColor = ObsidianCanvas
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("grant_notification_permission_button")
                        ) {
                            Text(stringResource(R.string.settings_grant_permission))
                        }
                    } else {
                        Button(
                            onClick = onSendShadePreview,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AmberContainer,
                                contentColor = SignalAmber
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("send_shade_preview_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_send_test))
                        }
                    }
                }
            }
        }

        // Device Title Priority summary card
        item(key = "priority_info_card") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SignalAmber.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AmberContainer)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FormatListNumbered,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_priority_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.settings_priority_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (enabledOrder.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = enabledOrder.joinToString(" → ") { it.title },
                            style = MaterialTheme.typography.labelMedium,
                            color = ClearEmerald
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onEditCameraOrder,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_edit_order_button")
                    ) {
                        Text(
                            text = "Edit Device Order",
                            color = SignalAmber
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onBackupDevices,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_backup_devices_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Backup",
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        OutlinedButton(
                            onClick = onRestoreDevices,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_restore_devices_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.UploadFile,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Restore",
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Backup location: ${com.example.data.DeviceBackupManager.DISPLAY_PATH}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Default bundling window
        item(key = "default_window_card") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SteelBorder, RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Default Eufy Bundling Window",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Alerts arriving inside this window fold into a single expandable summary.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        DEFAULT_WINDOW_PRESETS.forEach { sec ->
                            val selected = preferences.defaultWindowSeconds == sec
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectDefaultWindow(sec) },
                                label = { Text(formatWindowDuration(sec)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmberContainer,
                                    selectedLabelColor = SignalAmber
                                ),
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                }
            }
        }

        // Follow-up keep-adding window (1.0m to 10.0m in 0.5m increments)
        item(key = "continue_bundle_window_card") {
            val currentSec = preferences.continueBundleWindowSeconds.coerceIn(60, 600)
            val currentMin = currentSec / 60f
            val formattedMin = formatHalfMinutes(currentSec)

            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SignalAmber.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Keep-Adding Window",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = AmberContainer,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.border(
                                1.dp,
                                SignalAmber.copy(alpha = 0.45f),
                                RoundedCornerShape(999.dp)
                            )
                        ) {
                            Text(
                                text = formattedMin,
                                style = MaterialTheme.typography.labelLarge,
                                color = SignalAmber,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "After a bundle completes, new alerts within $formattedMin keep adding to the same notification (great for yard work). After $formattedMin of quiet—or if you swipe it away—the next alert starts fresh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalIconButton(
                            onClick = { onChangeContinueWindow((currentSec - 30).coerceAtLeast(60)) },
                            enabled = currentSec > 60,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = AmberContainer,
                                contentColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("continue_window_minus")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Decrease keep-adding window by 0.5 minutes",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Slider(
                            value = currentMin,
                            onValueChange = { rawMin ->
                                val snappedHalfSteps = Math.round(rawMin * 2f).coerceIn(2, 20)
                                onChangeContinueWindow(snappedHalfSteps * 30)
                            },
                            valueRange = 1f..10f,
                            steps = 17,
                            colors = SliderDefaults.colors(
                                thumbColor = SignalAmber,
                                activeTrackColor = SignalAmber,
                                inactiveTrackColor = SteelBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("continue_window_slider")
                        )

                        FilledTonalIconButton(
                            onClick = { onChangeContinueWindow((currentSec + 30).coerceAtMost(600)) },
                            enabled = currentSec < 600,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = AmberContainer,
                                contentColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("continue_window_plus")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Increase keep-adding window by 0.5 minutes",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = "1.0 min",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "0.5 min steps",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "10.0 min",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Expanded notification shade rows & overflow link
        item(key = "max_shade_rows_card") {
            val currentRows = preferences.maxShadeExtraRows.coerceIn(2, 12)

            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SignalAmber.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Notification Shade Rows",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = AmberContainer,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.border(
                                1.dp,
                                SignalAmber.copy(alpha = 0.45f),
                                RoundedCornerShape(999.dp)
                            )
                        ) {
                            Text(
                                text = "$currentRows rows",
                                style = MaterialTheme.typography.labelLarge,
                                color = SignalAmber,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Shows up to $currentRows extra alerts underneath the #1 cover card when expanded. Android may visually clip very tall custom notifications depending on screen size and font scale.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalIconButton(
                            onClick = { onChangeMaxShadeRows((currentRows - 1).coerceAtLeast(2)) },
                            enabled = currentRows > 2,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = AmberContainer,
                                contentColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("shade_rows_minus")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Decrease expanded notification rows",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Slider(
                            value = currentRows.toFloat(),
                            onValueChange = { rawRows ->
                                onChangeMaxShadeRows(Math.round(rawRows).coerceIn(2, 12))
                            },
                            valueRange = 2f..12f,
                            steps = 9,
                            colors = SliderDefaults.colors(
                                thumbColor = SignalAmber,
                                activeTrackColor = SignalAmber,
                                inactiveTrackColor = SteelBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shade_rows_slider")
                        )

                        FilledTonalIconButton(
                            onClick = { onChangeMaxShadeRows((currentRows + 1).coerceAtMost(12)) },
                            enabled = currentRows < 12,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = AmberContainer,
                                contentColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("shade_rows_plus")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Increase expanded notification rows",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = "2 rows",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "12 rows max",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Text(
                                text = "Show overflow link",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Displays \"+N more · View full timeline in EufyAlert\" when a bundle exceeds $currentRows extra rows.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.showNotifOverflowLink,
                            onCheckedChange = onToggleOverflowLink,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianCanvas,
                                checkedTrackColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("settings_overflow_link_switch")
                        )
                    }
                }
            }
        }

        // Creator Program compliance transparency card
        item(key = "compliance_card") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ClearEmerald.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(EmeraldContainer)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = ClearEmerald,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_compliance_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = ClearEmerald,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.settings_compliance_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // History / data management
        item(key = "history_card") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SteelBorder, RoundedCornerShape(20.dp))
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "Bundle History & Storage",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (preferences.autoDeleteDays == 0) {
                            "Auto-delete is off. Old bundles and thumbnails stay until you clear them."
                        } else {
                            "Automatically delete finished bundles and saved thumbnails older than ${preferences.autoDeleteDays} day${if (preferences.autoDeleteDays == 1) "" else "s"}."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        AUTO_DELETE_DAY_PRESETS.forEach { days ->
                            val selected = preferences.autoDeleteDays == days
                            val label = if (days == 0) "Never" else "${days}d"
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectAutoDeleteDays(days) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmberContainer,
                                    selectedLabelColor = SignalAmber
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("auto_delete_${if (days == 0) "never" else "${days}d"}")
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onClearDismissed,
                        enabled = dismissedCount > 0,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("clear_dismissed_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            tint = if (dismissedCount > 0) AlertCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${stringResource(R.string.settings_clear_history)} ($dismissedCount)",
                            color = if (dismissedCount > 0) AlertCoral else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item(key = "settings_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private fun formatHalfMinutes(seconds: Int): String {
    val tenths = (seconds.coerceIn(60, 600) * 10) / 60
    val whole = tenths / 10
    val frac = tenths % 10
    return if (frac == 0) "$whole.0 min" else "$whole.$frac min"
}
