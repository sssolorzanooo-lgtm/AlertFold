package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiAnalysisOutcome
import com.example.ai.AiFrameSelectorRepository
import com.example.data.AlertBundlerRepository
import com.example.data.AlertFoldDatabase
import com.example.data.AppRuleEntity
import com.example.data.BundleStatus
import com.example.data.BundleWithEvents
import com.example.data.BurstScenario
import com.example.data.CameraEventEntity
import com.example.data.ThumbnailPriority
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
    private val aiSelector = AiFrameSelectorRepository(application)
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

    private val pendingFinalizers = mutableMapOf<String, Job>()
    private var simJob: Job? = null

    val uiState: StateFlow<MainUiState> = combine(
        combine(
            _currentTab,
            repository.activeBundles,
            repository.dismissedBundles,
            repository.rules,
            prefsRepository.preferences
        ) { tab, active, dismissed, rules, prefs ->
            Tuple5(tab, active, dismissed.size, rules, prefs)
        },
        combine(
            _hasNotifPerm,
            _nowMillis,
            _activeSimulation,
            _selectedRuleIdForSim,
            _inspectedBundleId,
            _inspectedEvent
        ) { args ->
            @Suppress("UNCHECKED_CAST")
            Tuple6(
                args[0] as Boolean,
                args[1] as Long,
                args[2] as ActiveSimulationState?,
                args[3] as String,
                args[4] as String?,
                args[5] as CameraEventEntity?
            )
        }
    ) { first, second ->
        MainUiState(
            currentTab = first.tab,
            bundles = first.active,
            dismissedCount = first.dismissedCount,
            rules = first.rules,
            preferences = first.prefs,
            hasNotificationPermission = second.hasNotifPerm,
            nowMillis = second.nowMillis,
            activeSimulation = second.activeSim,
            selectedRuleIdForSim = second.simRuleId,
            inspectedBundleId = second.inspectedBundleId,
            inspectedEvent = second.inspectedEvent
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
        // Lightweight 1-second clock ticker for live bundling countdown bars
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
        pendingFinalizers.remove(bundleId)?.cancel()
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
            _toasts.tryEmit(UiToast.Info("Pinned selected frame as the bundle cover."))
            val updated = repository.getBundleWithEvents(bundleId) ?: return@launch
            val rule = repository.getRule(updated.bundle.ruleId)
            if (rule?.autoNotify == true && uiState.value.preferences.autoNotifyEnabled) {
                notificationPublisher.publishBundleNotification(updated)
            }
        }
    }

    fun reanalyzeBundle(bundleId: String) {
        pendingFinalizers.remove(bundleId)?.cancel()
        viewModelScope.launch {
            analyzeAndPublish(bundleId, notifyAfter = true)
        }
    }

    fun summarizeNow(bundleId: String) {
        pendingFinalizers.remove(bundleId)?.cancel()
        viewModelScope.launch {
            analyzeAndPublish(bundleId, notifyAfter = true)
        }
    }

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
                    delay(1_150L)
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
                _toasts.tryEmit(
                    UiToast.Info("Grouped ${scenario.frames.size} alerts into one bundle — scoring frames…")
                )
                // Brief pause so user sees the live collecting window state, then run real AI scoring
                delay(900L)
                analyzeAndPublish(activeBundleId, notifyAfter = selectedRule.autoNotify)
            }
        }
    }

    fun runCustomPhotoBurst(uris: List<Uri>) {
        if (uris.size < 2) {
            _toasts.tryEmit(UiToast.Info("Pick at least 2 photos so AlertFold can compare them."))
            return
        }
        viewModelScope.launch {
            val rule = repository.getRule(_selectedRuleIdForSim.value)
                ?: repository.getRule("rule_eufy")
                ?: return@launch
            _currentTab.value = AppTab.BUNDLES
            val frames = uris.take(4).mapIndexed { idx, uri ->
                Triple(
                    "Custom Cam ${idx + 1}",
                    "Uploaded snapshot #${idx + 1}",
                    uri.toString()
                )
            }
            val bundle = repository.createBundleFromImages(
                rule = rule,
                title = "Custom Photo Burst",
                frames = frames
            )
            analyzeAndPublish(bundle.bundle.id, notifyAfter = rule.autoNotify)
        }
    }

    private suspend fun analyzeAndPublish(bundleId: String, notifyAfter: Boolean) {
        val current = repository.getBundleWithEvents(bundleId) ?: return
        val rule = repository.getRule(current.bundle.ruleId)
        val priority = rule?.thumbnailPriority ?: ThumbnailPriority.FACE_AND_BODY

        repository.markAnalyzing(bundleId)
        when (
            val outcome = aiSelector.analyzeBurst(
                appName = current.bundle.appName,
                events = current.sortedEvents,
                priority = priority
            )
        ) {
            is AiAnalysisOutcome.Success -> {
                val res = outcome.result
                repository.saveAnalysisResult(
                    bundleId = bundleId,
                    bestEventId = res.bestEventId,
                    movementSummary = res.movementSummary,
                    selectionRationale = res.selectionRationale,
                    modelUsed = res.modelUsed,
                    updatedEvents = res.updatedEvents
                )
                val updated = repository.getBundleWithEvents(bundleId)
                if (notifyAfter && updated != null && uiState.value.preferences.autoNotifyEnabled) {
                    val posted = notificationPublisher.publishBundleNotification(updated)
                    if (posted) {
                        _toasts.tryEmit(UiToast.Info("Updated summary notification posted to your shade."))
                    }
                }
            }
            is AiAnalysisOutcome.Failure -> {
                repository.saveAnalysisError(bundleId, outcome.message)
                _toasts.tryEmit(UiToast.Info("AI analysis failed: ${outcome.message}"))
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

    fun restoreSampleBundles() {
        viewModelScope.launch {
            repository.restoreSampleBundles()
            _currentTab.value = AppTab.BUNDLES
            _toasts.tryEmit(UiToast.Info("Sample camera bundles restored."))
        }
    }

    private data class Tuple5<A, B, C, D, E>(
        val tab: A,
        val active: B,
        val dismissedCount: C,
        val rules: D,
        val prefs: E
    )

    private data class Tuple6<A, B, C, D, E, F>(
        val hasNotifPerm: A,
        val nowMillis: B,
        val activeSim: C,
        val simRuleId: D,
        val inspectedBundleId: E,
        val inspectedEvent: F
    )
}
