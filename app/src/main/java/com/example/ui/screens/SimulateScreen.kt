package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppRuleEntity
import com.example.data.BurstScenario
import com.example.data.CameraPriorityEntity
import com.example.data.SampleScenarios
import com.example.ui.components.AppIconBadge
import com.example.ui.components.CameraThumbnail
import com.example.ui.components.formatWindowDuration
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.ClearEmerald
import com.example.ui.theme.GraphiteContainer
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SteelBorder

@Composable
fun SimulateScreen(
    rules: List<AppRuleEntity>,
    cameraPriorities: List<CameraPriorityEntity>,
    selectedRuleId: String,
    isSimulationRunning: Boolean,
    onSelectRule: (String) -> Unit,
    onRunScenario: (BurstScenario) -> Unit,
    onCustomBurstSubmitted: (List<Pair<Uri, String>>) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4)
    ) { uris ->
        if (uris.size >= 2) {
            pendingUris = uris.take(4)
        } else if (uris.isNotEmpty()) {
            onCustomBurstSubmitted(uris.map { it to (cameraPriorities.firstOrNull()?.title ?: "Extra Camera") })
        }
    }

    val selectedRule = rules.firstOrNull { it.id == selectedRuleId } ?: rules.firstOrNull()
    val enabledCameraTitles = cameraPriorities.filter { it.enabled }.sortedBy { it.sortOrder }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("simulate_screen")
    ) {
        item(key = "sim_header") {
            Column {
                Text(
                    text = stringResource(R.string.simulate_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.simulate_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (enabledCameraTitles.isNotEmpty()) {
            item(key = "priority_preview") {
                Surface(
                    color = SlateSurface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ClearEmerald.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.FormatListNumbered,
                                contentDescription = null,
                                tint = ClearEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "ACTIVE THUMBNAIL ORDER",
                                style = MaterialTheme.typography.labelSmall,
                                color = ClearEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = enabledCameraTitles.joinToString(" → ") { it.title },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (rules.isNotEmpty()) {
            item(key = "rule_picker") {
                Column {
                    Text(
                        text = "TARGET APP RULE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        rules.forEach { rule ->
                            val selected = rule.id == selectedRule?.id
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectRule(rule.id) },
                                label = {
                                    Text(
                                        text = "${rule.appName} · ${formatWindowDuration(rule.windowSeconds)}",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                leadingIcon = {
                                    AppIconBadge(
                                        iconKey = rule.iconKey,
                                        accentColor = Color(rule.accentHex),
                                        size = 22.dp,
                                        showBorder = false
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmberContainer,
                                    selectedLabelColor = SignalAmber,
                                    containerColor = SlateSurface,
                                    labelColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = SteelBorder,
                                    selectedBorderColor = SignalAmber.copy(alpha = 0.65f)
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("sim_rule_chip_${rule.id}")
                            )
                        }
                    }
                }
            }
        }

        // Custom photo burst with camera title assignment
        item(key = "custom_photo_burst") {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SignalAmber.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AmberContainer)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.simulate_custom_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Assign notification titles to test your priority list",
                                style = MaterialTheme.typography.labelSmall,
                                color = ClearEmerald
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.simulate_custom_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isSimulationRunning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalAmber,
                            contentColor = ObsidianCanvas
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_custom_photos_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.simulate_pick_photos),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        item(key = "presets_heading") {
            Text(
                text = "PRIORITY TEST SCENARIOS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(items = SampleScenarios.presets, key = { it.id }) { scenario ->
            ScenarioCard(
                scenario = scenario,
                enabled = !isSimulationRunning,
                onRun = { onRunScenario(scenario) }
            )
        }

        item(key = "sim_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (pendingUris.isNotEmpty()) {
        AssignCameraTitlesSheet(
            uris = pendingUris,
            cameraTitles = cameraPriorities.sortedBy { it.sortOrder }.map { it.title },
            onDismiss = { pendingUris = emptyList() },
            onSubmit = { assignments ->
                pendingUris = emptyList()
                onCustomBurstSubmitted(assignments)
            }
        )
    }
}

@Composable
private fun ScenarioCard(
    scenario: BurstScenario,
    enabled: Boolean,
    onRun: () -> Unit
) {
    Surface(
        color = SlateSurface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SteelBorder, RoundedCornerShape(20.dp))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 7.5f)
            ) {
                CameraThumbnail(
                    imageRef = scenario.previewImageRef,
                    contentDescription = "${scenario.title} preview",
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                1.0f to ObsidianCanvas.copy(alpha = 0.88f)
                            )
                        )
                )
                Surface(
                    color = ObsidianCanvas.copy(alpha = 0.84f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                ) {
                    Text(
                        text = scenario.tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalAmber,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = scenario.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }

            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = scenario.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    scenario.frames.forEach { frame ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            CameraThumbnail(
                                imageRef = frame.imageRef,
                                contentDescription = frame.cameraZone,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, SteelBorder, RoundedCornerShape(8.dp))
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = frame.cameraZone,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onRun,
                    enabled = enabled,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GraphiteContainer,
                        contentColor = SignalAmber
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .testTag("run_${scenario.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.simulate_run_scenario),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignCameraTitlesSheet(
    uris: List<Uri>,
    cameraTitles: List<String>,
    onDismiss: () -> Unit,
    onSubmit: (List<Pair<Uri, String>>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val available = cameraTitles.ifEmpty { listOf("Walkway", "Doorbell", "Patio", "Extra Camera") }
    val selectedTitles = remember(uris) {
        mutableStateListOf<String>().apply {
            uris.indices.forEach { idx ->
                add(available[idx % available.size])
            }
        }
    }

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
            Text(
                text = "Assign Notification Titles",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tag each snapshot with the camera title that appears on its notification.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))

            uris.forEachIndexed { idx, uri ->
                Column(modifier = Modifier.padding(bottom = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CameraThumbnail(
                            imageRef = uri.toString(),
                            contentDescription = "Picked photo ${idx + 1}",
                            modifier = Modifier
                                .width(72.dp)
                                .height(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, SteelBorder, RoundedCornerShape(8.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Notification #${idx + 1}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Title: ${selectedTitles[idx]}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        available.forEach { title ->
                            val isSelected = selectedTitles[idx] == title
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedTitles[idx] = title },
                                label = { Text(title) },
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
                        onSubmit(uris.mapIndexed { idx, uri -> uri to selectedTitles[idx] })
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalAmber,
                        contentColor = ObsidianCanvas
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("submit_custom_burst_button")
                ) {
                    Text(stringResource(R.string.simulate_run_scenario))
                }
            }
        }
    }
}
