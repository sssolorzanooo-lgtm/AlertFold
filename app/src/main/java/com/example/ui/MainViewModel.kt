package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AlertBundlerRepository
import com.example.data.AlertFoldDatabase
import com.example.data.AppRuleEntity
import com.example.data.BundleStatus
import com.example.data.BundleWithEvents
import com.example.data.BurstScenario
import com.example.data.CameraEventEntity
import com.example.data.CameraPriorityEntity
import com.example.data.UserPreferences
import com.example.data.UserPreferencesRepository
import com.example.notifications.LocalNotificationPublisher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
    BUNDLES("Bundles"),
    SIMULATE("Simulate"),
    RULES("Rules"),
    SETTINGS("Settings")
}

sealed interface UiToast {
    data class Info(val message: String) : UiToast
    data class DismissedBundle(val bundleId: String, val message: String) : UiToast
}

data class ActiveSimulationState(
    val scenarioTitle: String,
    val bundleId: String,
    val framesSent: Int,
    val totalFrames: Int,
    val isRunning: Boolean
)

data class MainUiState(
    val currentTab: AppTab = AppTab.BUNDLES,
    val bundles: List<BundleWithEvents> = emptyList(),
    val dismissedCount: Int = 0,
    val rules: List<AppRuleEntity> = emptyList(),
    val cameraPriorities: List<CameraPriorityEntity> = emptyList(),
    val preferences: UserPreferences = UserPreferences(),
    val hasNotificationPermission: Boolean = false,
    val nowMillis: Long = System.currentTimeMillis(),
    val activeSimulation: ActiveSimulationState? = null,
    val selectedRuleIdForSim: String = "rule_eufy",
    val inspectedBundleId: String? = null,
    val inspectedEvent: CameraEventEntity? = null
) {
    val activeRulesCount: Int get() = rules.count { it.enabled }
    val totalAlertsFolded: Int get() = bundles.sumOf { it.events.size }
    val notificationsSaved: Int get() = bundles.sumOf { (it.events.size - 1).coerceAtLeast(0) }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AlertFoldDatabase.getInstance(application)
    private val repository = AlertBundlerRepository(database)
    private val prefsRepository = UserPreferencesRepository(application)
    private val notificationPublisher = LocalNotificationPublisher(application)

    private val _currentTab = MutableStateFlow(AppTab.BUNDLES)
    private val _nowMillis = MutableStateFlow(System.currentTimeMillis())
    private val _hasNotifPerm = MutableStateFlow(notificationPublisher.hasNotificationPermission())
    private val _activeSimulation = MutableStateFlow<ActiveSimulationState?>(null)
    private val _selectedRuleIdForSim = MutableStateFlow("rule_eufy")
    private val _inspectedBundleId = MutableStateFlow<String?>(null)
    private val _inspectedEvent = MutableStateFlow<CameraEventEntity?>(null)

    private val _toasts = MutableSharedFlow<UiToast>(extraBufferCapacity = 8)
    val toasts: SharedFlow<UiToast> = _toasts.asSharedFlow()

    private var simJob: Job? = null

    val uiState: StateFlow<MainUiState> = combine(
        combine(
            _currentTab,
            repository.activeBundles,
            repository.dismissedBundles,
            repository.rules,
            repository.cameraPriorities
        ) { tab, active, dismissed, rules, priorities ->
            Tuple5(tab, active, dismissed.size, rules, priorities)
        },
        combine(
            prefsRepository.preferences,
            _hasNotifPerm,
            _nowMillis,
            _activeSimulation,
            _selectedRuleIdForSim
        ) { prefs, hasPerm, now, activeSim, simRuleId ->
            TuplePrefs(prefs, hasPerm, now, activeSim, simRuleId)
        },
        combine(
            _inspectedBundleId,
            _inspectedEvent
        ) { inspectedId, inspectedEv ->
            inspectedId to inspectedEv
        }
    ) { first, second, inspected ->
        MainUiState(
            currentTab = first.tab,
            bundles = first.active,
            dismissedCount = first.dismissedCount,
            rules = first.rules,
            cameraPriorities = first.priorities,
            preferences = second.prefs,
            hasNotificationPermission = second.hasNotifPerm,
            nowMillis = second.nowMillis,
            activeSimulation = second.activeSim,
            selectedRuleIdForSim = second.simRuleId,
            inspectedBundleId = inspected.first,
            inspectedEvent = inspected.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(hasNotificationPermission = notificationPublisher.hasNotificationPermission())
    )

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
        }
        viewModelScope.launch {
            while (true) {
                delay(1_000L)
                _nowMillis.value = System.currentTimeMillis()
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _currentTab.value = tab
    }

    fun refreshNotificationPermission() {
        _hasNotifPerm.value = notificationPublisher.hasNotificationPermission()
    }

    fun markNotificationPermissionRequested() {
        viewModelScope.launch {
            prefsRepository.setHasRequestedNotificationPermission(true)
        }
    }

    fun selectSimulationRule(ruleId: String) {
        _selectedRuleIdForSim.value = ruleId
    }

    fun toggleBundleExpanded(bundleId: String, currentlyExpanded: Boolean) {
        viewModelScope.launch {
            repository.setExpanded(bundleId, !currentlyExpanded)
        }
    }

    fun focusBundleFromNotification(bundleId: String) {
        _currentTab.value = AppTab.BUNDLES
        viewModelScope.launch {
            repository.setExpanded(bundleId, true)
        }
    }

    fun dismissBundle(bundleId: String, title: String) {
        viewModelScope.launch {
            repository.dismissBundle(bundleId)
            _toasts.tryEmit(UiToast.DismissedBundle(bundleId, "Dismissed \"$title\""))
        }
    }

    fun undoDismiss(bundleId: String) {
        viewModelScope.launch {
            repository.restoreBundle(bundleId)
        }
    }

    fun openSourceApp(packageName: String, appName: String) {
        val opened = notificationPublisher.tryOpenSourceApp(packageName)
        if (!opened) {
            _toasts.tryEmit(
                UiToast.Info("$appName isn't installed on this device — showing event inside AlertFold.")
            )
        }
    }

    fun inspectEvent(bundleId: String, event: CameraEventEntity) {
        _inspectedBundleId.value = bundleId
        _inspectedEvent.value = event
    }

    fun closeInspector() {
        _inspectedBundleId.value = null
        _inspectedEvent.value = null
    }

    fun pinEventAsCover(bundleId: String, eventId: String) {
        viewModelScope.launch {
            repository.setManualCover(bundleId, eventId)
            _inspectedBundleId.value = null
            _inspectedEvent.value = null
            _toasts.tryEmit(UiToast.Info("Pinned selected notification as cover."))
            val updated = repository.getBundleWithEvents(bundleId) ?: return@launch
            val rule = repository.getRule(updated.bundle.ruleId)
            if (rule?.autoNotify == true && uiState.value.preferences.autoNotifyEnabled) {
                notificationPublisher.publishBundleNotification(updated)
            }
        }
    }

    fun reapplyPriorityOrder(bundleId: String) {
        viewModelScope.launch {
            val updated = repository.applyPriorityToBundle(bundleId, forceClearManual = true)
            if (updated != null) {
                val winner = updated.bestEvent?.cameraZone ?: "latest"
                _toasts.tryEmit(UiToast.Info("Applied camera title order — $winner selected."))
                val rule = repository.getRule(updated.bundle.ruleId)
                if (rule?.autoNotify == true && uiState.value.preferences.autoNotifyEnabled) {
                    notificationPublisher.publishBundleNotification(updated)
                }
            }
        }
    }

    // --- Camera Title Priority CRUD ---

    fun addCameraTitle(title: String) {
        viewModelScope.launch {
            val added = repository.addCameraTitle(title)
            if (added) {
                _toasts.tryEmit(UiToast.Info("Added \"${title.trim()}\" to camera priority order."))
            } else {
                _toasts.tryEmit(UiToast.Info("Enter a unique camera title."))
            }
        }
    }

    fun toggleCameraTitleEnabled(item: CameraPriorityEntity) {
        viewModelScope.launch {
            repository.toggleCameraTitleEnabled(item)
        }
    }

    fun moveCameraTitle(id: String, moveUp: Boolean) {
        viewModelScope.launch {
            repository.moveCameraTitle(id, moveUp)
        }
    }

    fun deleteCameraTitle(item: CameraPriorityEntity) {
        viewModelScope.launch {
            repository.deleteCameraTitle(item.id)
            _toasts.tryEmit(UiToast.Info("Removed \"${item.title}\" and re-ranked active bundles."))
        }
    }

    fun resetDefaultCameraTitles() {
        viewModelScope.launch {
            repository.resetDefaultCameraTitles()
            _toasts.tryEmit(UiToast.Info("Restored default 7-camera priority order."))
        }
    }

    // --- Simulator ---

    fun runBurstScenario(scenario: BurstScenario) {
        if (simJob?.isActive == true) {
            _toasts.tryEmit(UiToast.Info("A burst is already streaming in — watch the live window."))
            return
        }
        simJob = viewModelScope.launch {
            val selectedRule = repository.getRule(_selectedRuleIdForSim.value)
                ?: repository.getRule(scenario.ruleId)
                ?: AppRuleEntity(
                    id = "rule_eufy",
                    appName = "Eufy Security",
                    packageName = "com.oceanwing.battery.cam"
                )

            _currentTab.value = AppTab.BUNDLES
            var activeBundleId = ""
            scenario.frames.forEachIndexed { index, frame ->
                if (index > 0) {
                    delay(950L)
                }
                val item = repository.addEventToBundleWindow(
                    rule = selectedRule,
                    titleHint = scenario.title,
                    cameraZone = frame.cameraZone,
                    caption = frame.caption,
                    imageRef = frame.imageRef
                )
                activeBundleId = item.bundle.id
                _activeSimulation.value = ActiveSimulationState(
                    scenarioTitle = scenario.title,
                    bundleId = activeBundleId,
                    framesSent = index + 1,
                    totalFrames = scenario.frames.size,
                    isRunning = index < scenario.frames.lastIndex
                )
            }
            _activeSimulation.value = null
            if (activeBundleId.isNotBlank()) {
                val finalized = repository.applyPriorityToBundle(activeBundleId, forceClearManual = true)
                if (finalized != null) {
                    val winner = finalized.bestEvent?.cameraZone ?: "latest"
                    _toasts.tryEmit(
                        UiToast.Info("Folded ${finalized.events.size} alerts · Cover set to $winner.")
                    )
                    if (selectedRule.autoNotify && uiState.value.preferences.autoNotifyEnabled) {
                        notificationPublisher.publishBundleNotification(finalized)
                    }
                }
            }
        }
    }

    fun runCustomPhotoBurst(items: List<Pair<Uri, String>>) {
        if (items.size < 2) {
            _toasts.tryEmit(UiToast.Info("Pick at least 2 photos so AlertFold can pick by camera title."))
            return
        }
        viewModelScope.launch {
            val rule = repository.getRule(_selectedRuleIdForSim.value)
                ?: repository.getRule("rule_eufy")
                ?: return@launch
            _currentTab.value = AppTab.BUNDLES
            val frames = items.take(4).mapIndexed { idx, (uri, cameraTitle) ->
                Triple(
                    cameraTitle.ifBlank { "Extra Camera" },
                    "Notification snapshot #${idx + 1}",
                    uri.toString()
                )
            }
            val bundle = repository.createBundleFromImages(
                rule = rule,
                title = "Custom Camera Burst",
                frames = frames
            )
            val winner = bundle.bestEvent?.cameraZone ?: "latest"
            _toasts.tryEmit(
                UiToast.Info("Folded ${frames.size} notifications · Cover set to $winner.")
            )
            if (rule.autoNotify && uiState.value.preferences.autoNotifyEnabled) {
                notificationPublisher.publishBundleNotification(bundle)
            }
        }
    }

    fun saveRule(rule: AppRuleEntity) {
        viewModelScope.launch {
            repository.upsertRule(rule)
            _toasts.tryEmit(UiToast.Info("Saved rule for ${rule.appName}."))
        }
    }

    fun toggleRuleEnabled(rule: AppRuleEntity) {
        viewModelScope.launch {
            repository.upsertRule(rule.copy(enabled = !rule.enabled))
        }
    }

    fun deleteRule(ruleId: String, appName: String) {
        viewModelScope.launch {
            repository.deleteRule(ruleId)
            _toasts.tryEmit(UiToast.Info("Removed rule for $appName."))
        }
    }

    fun setDefaultWindowSeconds(seconds: Int) {
        viewModelScope.launch {
            prefsRepository.setDefaultWindowSeconds(seconds)
            val eufy = repository.getRule("rule_eufy")
            if (eufy != null) {
                repository.upsertRule(eufy.copy(windowSeconds = seconds))
            }
        }
    }

    fun setAutoNotifyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setAutoNotifyEnabled(enabled)
        }
    }

    fun sendShadePreviewNotification() {
        viewModelScope.launch {
            refreshNotificationPermission()
            val sample = uiState.value.bundles.firstOrNull { it.bundle.status == BundleStatus.READY }
                ?: uiState.value.bundles.firstOrNull()
            if (sample == null) {
                _toasts.tryEmit(UiToast.Info("Create or restore a bundle first to preview a notification."))
                return@launch
            }
            val posted = notificationPublisher.publishBundleNotification(sample)
            if (posted) {
                _toasts.tryEmit(UiToast.Info("Summary notification sent — pull down your shade!"))
            } else {
                _toasts.tryEmit(UiToast.Info("Allow notification permission first to preview in shade."))
            }
        }
    }

    fun clearDismissedHistory() {
        viewModelScope.launch {
            repository.clearDismissedHistory()
            _toasts.tryEmit(UiToast.Info("Dismissed bundle history cleared."))
        }
    }

    private data class Tuple5<A, B, C, D, E>(
        val tab: A,
        val active: B,
        val dismissedCount: C,
        val rules: D,
        val priorities: E
    )

    private data class TuplePrefs(
        val prefs: UserPreferences,
        val hasNotifPerm: Boolean,
        val nowMillis: Long,
        val activeSim: ActiveSimulationState?,
        val simRuleId: String
    )
}
