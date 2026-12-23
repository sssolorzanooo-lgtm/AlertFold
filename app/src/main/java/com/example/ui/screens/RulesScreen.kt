package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppIconKey
import com.example.data.AppRuleEntity
import com.example.data.CameraPriorityEntity
import com.example.data.ThumbnailPriority
import com.example.ui.components.AppIconBadge
import com.example.ui.components.formatWindowDuration
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.ClearEmerald
import com.example.ui.theme.ElevatedContainer
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBorder
import java.util.UUID

private val WINDOW_OPTIONS = listOf(15, 30, 60, 120, 300, 600)
private val ACCENT_OPTIONS = listOf(0xFF14C8F8L, 0xFF60B5FAL, 0xFF34D399L, 0xFFF87171L, 0xFFA78BFAL)

private enum class RulesSection(val label: String) {
    DEVICE_ORDER("Device Order"),
    APP_RULES("App Rules")
}

@Composable
fun RulesScreen(
    rules: List<AppRuleEntity>,
    cameraPriorities: List<CameraPriorityEntity>,
    onToggleRule: (AppRuleEntity) -> Unit,
    onSaveRule: (AppRuleEntity) -> Unit,
    onDeleteRule: (ruleId: String, appName: String) -> Unit,
    onAddCameraTitle: (String) -> Unit,
    onToggleCameraTitle: (CameraPriorityEntity) -> Unit,
    onMoveCameraTitle: (id: String, moveUp: Boolean) -> Unit,
    onDeleteCameraTitle: (CameraPriorityEntity) -> Unit,
    onResetCameraTitles: () -> Unit,
    onBackupDevices: () -> Unit,
    onRestoreDevices: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSection by remember { mutableStateOf(RulesSection.DEVICE_ORDER) }
    var editingRule by remember { mutableStateOf<AppRuleEntity?>(null) }
    var isCreatingNewRule by remember { mutableStateOf(false) }
    var showAddDeviceDialog by remember { mutableStateOf(false) }

    val sortedPriorities = remember(cameraPriorities) {
        cameraPriorities.sortedBy { it.sortOrder }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("rules_screen")
    ) {
        item(key = "rules_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.rules_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.rules_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Button(
                    onClick = {
                        if (activeSection == RulesSection.DEVICE_ORDER) {
                            showAddDeviceDialog = true
                        } else {
                            isCreatingNewRule = true
                            editingRule = AppRuleEntity(
                                id = "rule_${UUID.randomUUID().toString().take(8)}",
                                appName = "",
                                packageName = "",
                                iconKey = AppIconKey.GOOGLE_HOME,
                                accentHex = 0xFF14C8F8L,
                                enabled = true,
                                windowSeconds = 60,
                                minEventsToBundle = 2,
                                thumbnailPriority = ThumbnailPriority.PRIORITY_ORDER,
                                autoNotify = true
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalAmber,
                        contentColor = ObsidianCanvas
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(if (activeSection == RulesSection.DEVICE_ORDER) "add_device_button" else "add_rule_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (activeSection == RulesSection.DEVICE_ORDER) "Device" else "Rule",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Clean segmented pill switcher between Device Order and App Rules
        item(key = "section_switcher") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RulesSection.entries.forEach { section ->
                        val selected = section == activeSection
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) AmberContainer else Color.Transparent)
                                .clickable { activeSection = section }
                                .testTag("rules_section_${section.name.lowercase()}")
                        ) {
                            Text(
                                text = section.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) SignalAmber else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (activeSection == RulesSection.DEVICE_ORDER) {
            item(key = "priority_hint") {
                Surface(
                    color = SlateSurface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                ) {
                    Text(
                        text = "The first matching device title (cameras, door sensors, motion sensors, alarms, etc.) becomes the bundle thumbnail. If #1 isn't in the burst, #2 is chosen, and so on.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            itemsIndexed(
                items = sortedPriorities,
                key = { _, item -> item.id }
            ) { index, item ->
                CameraPriorityRow(
                    rank = index + 1,
                    item = item,
                    canMoveUp = index > 0,
                    canMoveDown = index < sortedPriorities.lastIndex,
                    onMoveUp = { onMoveCameraTitle(item.id, true) },
                    onMoveDown = { onMoveCameraTitle(item.id, false) },
                    onToggle = { onToggleCameraTitle(item) },
                    onDelete = { onDeleteCameraTitle(item) }
                )
            }

            item(key = "add_device_inline") {
                Button(
                    onClick = { showAddDeviceDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmberContainer,
                        contentColor = SignalAmber
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .testTag("add_device_inline_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.rules_add_camera),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            item(key = "backup_restore_devices") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                .testTag("rules_backup_devices_button")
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
                                .testTag("rules_restore_devices_button")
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
                    Text(
                        text = "Saves to ${com.example.data.DeviceBackupManager.DISPLAY_PATH}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item(key = "reset_priorities") {
                OutlinedButton(
                    onClick = onResetCameraTitles,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reset_camera_order_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        tint = SignalAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Restore Default 7-Device Order",
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        } else {
            items(items = rules, key = { it.id }) { rule ->
                RuleCard(
                    rule = rule,
                    onToggle = { onToggleRule(rule) },
                    onEdit = {
                        isCreatingNewRule = false
                        editingRule = rule
                    }
                )
            }
        }

        item(key = "rules_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showAddDeviceDialog) {
        AddCameraTitleDialog(
            onDismiss = { showAddDeviceDialog = false },
            onAdd = { title ->
                onAddCameraTitle(title)
                showAddDeviceDialog = false
            }
        )
    }

    editingRule?.let { draft ->
        RuleEditorSheet(
            initialRule = draft,
            isNew = isCreatingNewRule,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                onSaveRule(updated)
                editingRule = null
            },
            onDelete = if (!isCreatingNewRule && draft.id != "rule_eufy") {
                {
                    onDeleteRule(draft.id, draft.appName)
                    editingRule = null
                }
            } else null
        )
    }
}

@Composable
private fun CameraPriorityRow(
    rank: Int,
    item: CameraPriorityEntity,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = SlateSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (item.enabled && rank == 1) ClearEmerald.copy(alpha = 0.5f) else SteelBorder,
                RoundedCornerShape(16.dp)
            )
            .testTag("camera_priority_${item.id}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                !item.enabled -> ElevatedContainer
                                rank == 1 -> ClearEmerald.copy(alpha = 0.2f)
                                else -> AmberContainer
                            }
                        )
                ) {
                    Text(
                        text = "$rank",
                        style = MaterialTheme.typography.titleMedium,
                        color = when {
                            !item.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                            rank == 1 -> ClearEmerald
                            else -> SignalAmber
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (item.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (item.enabled) {
                            if (rank == 1) "First choice thumbnail" else "Fallback #$rank"
                        } else {
                            "Paused — skipped during matching"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = item.enabled,
                    onCheckedChange = { onToggle() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianCanvas,
                        checkedTrackColor = SignalAmber,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = ElevatedContainer
                    ),
                    modifier = Modifier.testTag("camera_toggle_${item.id}")
                )
            }

            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier.testTag("camera_up_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move ${item.title} up",
                        tint = if (canMoveUp) SignalAmber else SteelBorder,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier.testTag("camera_down_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move ${item.title} down",
                        tint = if (canMoveDown) SignalAmber else SteelBorder,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("camera_delete_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete ${item.title}",
                        tint = AlertCoral.copy(alpha = 0.85f),
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddCameraTitleDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = {
            Text(
                text = "Add Device Title",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column {
                Text(
                    text = "Enter the device name (camera, door sensor, motion sensor, alarm, etc.) — EufyAlert matches it anywhere inside the notification, ignoring capitals or lowercase.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("e.g. Front Door Sensor, Garage, Alarm") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SignalAmber,
                        focusedLabelColor = SignalAmber,
                        unfocusedBorderColor = SteelBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_camera_title_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (title.isNotBlank()) onAdd(title) },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalAmber,
                    contentColor = ObsidianCanvas
                ),
                modifier = Modifier.testTag("confirm_add_camera_button")
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.rules_cancel))
            }
        }
    )
}

@Composable
private fun RuleCard(
    rule: AppRuleEntity,
    onToggle: () -> Unit,
    onEdit: () -> Unit
) {
    val accent = Color(rule.accentHex)
    Surface(
        color = SlateSurface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (rule.enabled) accent.copy(alpha = 0.35f) else SteelBorder,
                RoundedCornerShape(18.dp)
            )
            .clickable { onEdit() }
            .testTag("rule_card_${rule.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppIconBadge(
                    iconKey = rule.iconKey,
                    accentColor = if (rule.enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 42.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.appName,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (rule.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = rule.packageName.ifBlank { "Custom alert source" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { onToggle() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianCanvas,
                        checkedTrackColor = SignalAmber,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = ElevatedContainer
                    ),
                    modifier = Modifier.testTag("rule_toggle_${rule.id}")
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                RuleMetaChip(
                    icon = Icons.Rounded.Schedule,
                    text = "${formatWindowDuration(rule.windowSeconds)} window",
                    accent = SignalAmber
                )
                RuleMetaChip(
                    text = rule.thumbnailPriority.shortLabel,
                    accent = ClearEmerald
                )
                if (rule.autoNotify) {
                    RuleMetaChip(
                        icon = Icons.Rounded.NotificationsActive,
                        text = "Shade",
                        accent = accent
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("rule_edit_${rule.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit ${rule.appName} rule",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RuleMetaChip(
    text: String,
    accent: Color,
    icon: ImageVector? = null
) {
    Surface(
        color = accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleEditorSheet(
    initialRule: AppRuleEntity,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (AppRuleEntity) -> Unit,
    onDelete: (() -> Unit)?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var appName by remember { mutableStateOf(initialRule.appName) }
    var packageName by remember { mutableStateOf(initialRule.packageName) }
    var iconKey by remember { mutableStateOf(initialRule.iconKey) }
    var accentHex by remember { mutableStateOf(initialRule.accentHex) }
    var windowSeconds by remember { mutableIntStateOf(initialRule.windowSeconds) }
    var minEvents by remember { mutableIntStateOf(initialRule.minEventsToBundle) }
    var priority by remember { mutableStateOf(initialRule.thumbnailPriority) }
    var autoNotify by remember { mutableStateOf(initialRule.autoNotify) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SlateSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isNew) "New App Rule" else "Edit ${initialRule.appName}",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_rule_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = AlertCoral,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Delete", color = AlertCoral)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = appName,
                onValueChange = { appName = it },
                label = { Text("App Name (e.g. Google Home)") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SignalAmber,
                    focusedLabelColor = SignalAmber,
                    unfocusedBorderColor = SteelBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rule_name_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = packageName,
                onValueChange = { packageName = it },
                label = { Text("Package Name (optional)") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SignalAmber,
                    focusedLabelColor = SignalAmber,
                    unfocusedBorderColor = SteelBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rule_package_input")
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "BADGE ICON & ACCENT",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                AppIconKey.entries.forEach { key ->
                    val selected = key == iconKey
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) Color(accentHex) else SteelBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { iconKey = key }
                            .padding(6.dp)
                    ) {
                        AppIconBadge(
                            iconKey = key,
                            accentColor = Color(accentHex),
                            size = 36.dp,
                            showBorder = false
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ACCENT_OPTIONS.forEach { hex ->
                    val selected = hex == accentHex
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(hex))
                            .border(
                                width = if (selected) 2.5.dp else 0.dp,
                                color = Color.White,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { accentHex = hex }
                    ) {}
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "BUNDLING TIME WINDOW",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                WINDOW_OPTIONS.forEach { sec ->
                    val selected = windowSeconds == sec
                    FilterChip(
                        selected = selected,
                        onClick = { windowSeconds = sec },
                        label = { Text(formatWindowDuration(sec)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberContainer,
                            selectedLabelColor = SignalAmber
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "THUMBNAIL SELECTION MODE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            ThumbnailPriority.entries.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { priority = option }
                        .padding(vertical = 4.dp)
                ) {
                    RadioButton(
                        selected = priority == option,
                        onClick = { priority = option },
                        colors = RadioButtonDefaults.colors(selectedColor = SignalAmber)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = option.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Min alerts to bundle",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (minEvents > 2) minEvents-- }) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Decrease minimum alerts")
                    }
                    Text(
                        text = minEvents.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = SignalAmber
                    )
                    IconButton(onClick = { if (minEvents < 10) minEvents++ }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Increase minimum alerts")
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Post summary to Android shade",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Switch(
                    checked = autoNotify,
                    onCheckedChange = { autoNotify = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianCanvas,
                        checkedTrackColor = SignalAmber
                    )
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text(stringResource(R.string.rules_cancel))
                }
                Button(
                    onClick = {
                        val trimmedName = appName.trim().ifBlank { "Camera App" }
                        onSave(
                            initialRule.copy(
                                appName = trimmedName,
                                packageName = packageName.trim(),
                                iconKey = iconKey,
                                accentHex = accentHex,
                                windowSeconds = windowSeconds,
                                minEventsToBundle = minEvents,
                                thumbnailPriority = priority,
                                autoNotify = autoNotify
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalAmber,
                        contentColor = ObsidianCanvas
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_rule_button")
                ) {
                    Text(stringResource(R.string.rules_save))
                }
            }
        }
    }
}
