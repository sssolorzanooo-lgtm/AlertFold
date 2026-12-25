package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AlertBundlerRepository
import com.example.data.AlertFoldDatabase
import com.example.data.AppRuleEntity
import com.example.data.BackupResult
import com.example.data.BundleStatus
import com.example.data.BundleWithEvents
import com.example.data.CameraEventEntity
import com.example.data.CameraPriorityEntity
import com.example.data.DeviceBackupManager
import com.example.data.ImageUtils
import com.example.data.RestoreResult
import com.example.data.UserPreferences
import com.example.data.UserPreferencesRepository
import com.example.notifications.LocalNotificationPublisher
import com.example.notifications.NotificationAccessHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
    val hasNotificationAccess: Boolean = false,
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
    private val _hasNotifAccess = MutableStateFlow(NotificationAccessHelper.isNotificationAccessEnabled(application))
    private val _activeSimulation = MutableStateFlow<ActiveSimulationState?>(null)
    private val _selectedRuleIdForSim = MutableStateFlow("rule_eufy")
    private val _inspectedBundleId = MutableStateFlow<String?>(null)
    private val _inspectedEvent = MutableStateFlow<CameraEventEntity?>(null)

    private val _toasts = MutableSharedFlow<UiToast>(extraBufferCapacity = 8)
    val toasts: SharedFlow<UiToast> = _toasts.asSharedFlow()

    private val _restorePickerEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val restorePickerEvents: SharedFlow<Unit> = _restorePickerEvents.asSharedFlow()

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
            _hasNotifAccess,
            _nowMillis,
            _activeSimulation
        ) { prefs, hasPerm, hasAccess, now, activeSim ->
            TuplePrefs(prefs, hasPerm, hasAccess, now, activeSim)
        },
        combine(
            _selectedRuleIdForSim,
            _inspectedBundleId,
            _inspectedEvent
        ) { simRuleId, inspectedId, inspectedEv ->
            Triple(simRuleId, inspectedId, inspectedEv)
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
            hasNotificationAccess = second.hasNotifAccess,
            nowMillis = second.nowMillis,
            activeSimulation = second.activeSim,
            selectedRuleIdForSim = inspected.first,
            inspectedBundleId = inspected.second,
            inspectedEvent = inspected.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(
            hasNotificationPermission = notificationPublisher.hasNotificationPermission(),
            hasNotificationAccess = NotificationAccessHelper.isNotificationAccessEnabled(application)
        )
    )

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            val retentionDays = prefsRepository.preferences.first().autoDeleteDays
            pruneExpiredBundlesInternal(retentionDays, notifyUser = false)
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
        _hasNotifAccess.value = NotificationAccessHelper.isNotificationAccessEnabled(getApplication())
    }

    fun openNotificationAccessSettings() {
        NotificationAccessHelper.openNotificationAccessSettings(getApplication())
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
            val target = repository.getBundleWithEvents(bundleId)
            repository.dismissBundle(bundleId)
            if (target != null) {
                notificationPublisher.cancelBundleNotification(target.bundle.notificationId)
            }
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
                UiToast.Info("$appName isn't installed on this device — showing event inside EufyAlert.")
            )
        }
    }

    fun inspectEvent(bundleId: String, event: CameraEventEntity) {
        _inspectedBundleId.value = bundleId
        _inspectedEvent.value = event
    }

    fun openCapturedEvent(
        event: CameraEventEntity,
        fallbackPackageName: String,
        appName: String
    ) {
        val result = com.example.notifications.EventActionVault.launchEventAction(
            context = getApplication(),
            eventId = event.id,
            sourceKey = event.sourceKey,
            fallbackPackageName = fallbackPackageName
        )
        when (result) {
            com.example.notifications.EventLaunchResult.OPENED_EVENT -> Unit
            com.example.notifications.EventLaunchResult.FALLBACK_APP_LAUNCHED -> {
                _toasts.tryEmit(
                    UiToast.Info("Saved event link expired — opened $appName instead.")
                )
            }
            com.example.notifications.EventLaunchResult.UNAVAILABLE -> {
                _toasts.tryEmit(
                    UiToast.Info("Couldn't open $appName — showing event inside EufyAlert.")
                )
            }
        }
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
            val prefs = uiState.value.preferences
            if (rule?.autoNotify == true && prefs.autoNotifyEnabled) {
                notificationPublisher.publishBundleNotification(
                    item = updated,
                    maxOtherRows = prefs.maxShadeExtraRows,
                    showOverflowLink = prefs.showNotifOverflowLink
                )
            }
        }
    }

    fun reapplyPriorityOrder(bundleId: String) {
        viewModelScope.launch {
            val updated = repository.applyPriorityToBundle(bundleId, forceClearManual = true)
            if (updated != null) {
                val winner = updated.bestEvent?.cameraZone ?: "latest"
                val rule = repository.getRule(updated.bundle.ruleId)
                val prefs = uiState.value.preferences
                if (rule?.autoNotify == true && prefs.autoNotifyEnabled) {
                    val posted = notificationPublisher.publishBundleNotification(
                        item = updated,
                        maxOtherRows = prefs.maxShadeExtraRows,
                        showOverflowLink = prefs.showNotifOverflowLink
                    )
                    if (posted) {
                        if (prefs.autoDismissOriginals) {
                            com.example.notifications.AlertFoldNotificationListener.dismissOriginalsIfConnected(
                                updated.events.map { it.sourceKey }
                            )
                        }
                        _toasts.tryEmit(UiToast.Info("Bundled & posted — $winner selected."))
                    } else {
                        val reason = notificationPublisher.getBlockReason() ?: "check notification settings"
                        _toasts.tryEmit(UiToast.Info("Applied order ($winner), but alert blocked: $reason."))
                    }
                } else {
                    _toasts.tryEmit(UiToast.Info("Applied device order — $winner selected."))
                }
            }
        }
    }

    // --- Device Title Priority CRUD ---

    fun addCameraTitle(title: String) {
        viewModelScope.launch {
            val added = repository.addCameraTitle(title)
            if (added) {
                _toasts.tryEmit(UiToast.Info("Added \"${title.trim()}\" to device order."))
            } else {
                _toasts.tryEmit(UiToast.Info("Enter a unique device title."))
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
            _toasts.tryEmit(UiToast.Info("Restored default 7-device priority order."))
        }
    }

    fun backupDevicesToDocuments() {
        viewModelScope.launch {
            val devices = uiState.value.cameraPriorities.sortedBy { it.sortOrder }
            when (val result = DeviceBackupManager.backupDevices(getApplication(), devices)) {
                is BackupResult.Success -> {
                    _toasts.tryEmit(
                        UiToast.Info("Backed up ${result.count} devices to ${result.location}.")
                    )
                }
                is BackupResult.Error -> {
                    _toasts.tryEmit(UiToast.Info("Backup failed: ${result.message}"))
                }
            }
        }
    }

    fun restoreDevicesFromDocuments() {
        viewModelScope.launch {
            when (val result = DeviceBackupManager.restoreFromDocumentsFolder(getApplication())) {
                is RestoreResult.Success -> {
                    repository.replaceAllCameraTitles(result.devices)
                    _toasts.tryEmit(
                        UiToast.Info("Restored ${result.devices.size} devices from ${result.location}.")
                    )
                }
                RestoreResult.NeedsPicker -> {
                    _toasts.tryEmit(
                        UiToast.Info("Select your backup file in Documents/EufyAlert.")
                    )
                    _restorePickerEvents.tryEmit(Unit)
                }
                is RestoreResult.Error -> {
                    _toasts.tryEmit(UiToast.Info("Restore failed: ${result.message}"))
                }
            }
        }
    }

    fun restoreDevicesFromUri(uri: Uri) {
        viewModelScope.launch {
            when (val result = DeviceBackupManager.restoreFromUri(getApplication(), uri)) {
                is RestoreResult.Success -> {
                    repository.replaceAllCameraTitles(result.devices)
                    _toasts.tryEmit(
                        UiToast.Info("Restored ${result.devices.size} devices from ${result.location}.")
                    )
                }
                is RestoreResult.Error -> {
                    _toasts.tryEmit(UiToast.Info("Restore failed: ${result.message}"))
                }
                RestoreResult.NeedsPicker -> Unit
            }
        }
    }

    // --- Custom Burst ---

    fun runCustomPhotoBurst(items: List<Pair<Uri, String>>) {
        if (items.size < 2) {
            _toasts.tryEmit(UiToast.Info("Pick at least 2 photos so EufyAlert can pick by device title."))
            return
        }
        viewModelScope.launch {
            val rule = repository.getRule(_selectedRuleIdForSim.value)
                ?: repository.getRule("rule_eufy")
                ?: return@launch
            _currentTab.value = AppTab.BUNDLES
            val frames = items.mapIndexed { idx, (uri, cameraTitle) ->
                Triple(
                    cameraTitle.ifBlank { "Extra Camera" },
                    "Snapshot #${idx + 1}",
                    uri.toString()
                )
            }
            val prefs = uiState.value.preferences
            val bundle = repository.createBundleFromImages(
                rule = rule,
                title = "Custom Camera Burst",
                frames = frames,
                continueWindowSeconds = prefs.continueBundleWindowSeconds
            )
            val winner = bundle.bestEvent?.cameraZone ?: "latest"
            val wasStacked = bundle.events.size > frames.size
            val stackedMessage = if (wasStacked) {
                "Added ${frames.size} to active bundle (${bundle.events.size} total) · Cover set to $winner."
            } else {
                "Folded ${frames.size} notifications · Cover set to $winner."
            }
            _toasts.tryEmit(UiToast.Info(stackedMessage))
            if (rule.autoNotify && prefs.autoNotifyEnabled) {
                notificationPublisher.publishBundleNotification(
                    item = bundle,
                    silentUpdate = wasStacked,
                    maxOtherRows = prefs.maxShadeExtraRows,
                    showOverflowLink = prefs.showNotifOverflowLink
                )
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

    fun setContinueBundleWindowSeconds(seconds: Int) {
        viewModelScope.launch {
            val snapped = ((seconds.coerceIn(60, 600) + 15) / 30) * 30
            prefsRepository.setContinueBundleWindowSeconds(snapped.coerceIn(60, 600))
        }
    }

    fun setMaxShadeExtraRows(rows: Int) {
        viewModelScope.launch {
            prefsRepository.setMaxShadeExtraRows(rows.coerceIn(2, 12))
        }
    }

    fun setShowNotifOverflowLink(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setShowNotifOverflowLink(enabled)
        }
    }

    fun setAutoNotifyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setAutoNotifyEnabled(enabled)
        }
    }

    fun setThumbnailSettleSeconds(seconds: Int) {
        viewModelScope.launch {
            prefsRepository.setThumbnailSettleSeconds(seconds)
            _toasts.tryEmit(UiToast.Info("Thumbnail settle wait set to up to ${seconds}s."))
        }
    }

    fun setAutoDismissOriginals(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setAutoDismissOriginals(enabled)
        }
    }

    fun sendShadePreviewNotification() {
        viewModelScope.launch {
            refreshNotificationPermission()
            val sample = uiState.value.bundles.firstOrNull { it.bundle.status == BundleStatus.READY }
                ?: uiState.value.bundles.firstOrNull()
            if (sample == null) {
                _toasts.tryEmit(UiToast.Info("Wait for a notification or fold a custom burst first."))
                return@launch
            }
            val prefs = uiState.value.preferences
            val posted = notificationPublisher.publishBundleNotification(
                item = sample,
                maxOtherRows = prefs.maxShadeExtraRows,
                showOverflowLink = prefs.showNotifOverflowLink
            )
            if (posted) {
                _toasts.tryEmit(UiToast.Info("Summary notification sent — pull down your shade!"))
            } else {
                val reason = notificationPublisher.getBlockReason() ?: "Allow notification permission first."
                _toasts.tryEmit(UiToast.Info("Preview blocked: $reason."))
            }
        }
    }

    fun setAutoDeleteDays(days: Int) {
        viewModelScope.launch {
            prefsRepository.setAutoDeleteDays(days)
            pruneExpiredBundlesInternal(days, notifyUser = true)
        }
    }

    fun clearAllBundles() {
        viewModelScope.launch {
            val removedIds = repository.clearActiveBundles()
            removedIds.forEach { notificationPublisher.cancelBundleNotification(it) }
            val remainingRefs = repository.getAllReferencedImageRefs()
            ImageUtils.pruneUnusedThumbnails(getApplication(), remainingRefs)
            com.example.notifications.EventActionVault.pruneTo(
                activeEventIds = repository.getAllEventIds(),
                activeSourceKeys = repository.getAllSourceKeys()
            )
            val label = if (removedIds.size == 1) "bundle" else "bundles"
            _toasts.tryEmit(
                UiToast.Info(
                    if (removedIds.isEmpty()) "No bundles to clear." else "Cleared ${removedIds.size} $label."
                )
            )
        }
    }

    private suspend fun pruneExpiredBundlesInternal(retentionDays: Int, notifyUser: Boolean) {
        val removedIds = repository.pruneOldBundles(retentionDays)
        if (removedIds.isNotEmpty()) {
            removedIds.forEach { notificationPublisher.cancelBundleNotification(it) }
            val remainingRefs = repository.getAllReferencedImageRefs()
            ImageUtils.pruneUnusedThumbnails(getApplication(), remainingRefs)
            com.example.notifications.EventActionVault.pruneTo(
                activeEventIds = repository.getAllEventIds(),
                activeSourceKeys = repository.getAllSourceKeys()
            )
            if (notifyUser) {
                val label = if (removedIds.size == 1) "bundle" else "bundles"
                _toasts.tryEmit(UiToast.Info("Auto-deleted ${removedIds.size} old $label."))
            }
        }
    }

    fun clearDismissedHistory() {
        viewModelScope.launch {
            repository.clearDismissedHistory()
            val remainingRefs = repository.getAllReferencedImageRefs()
            ImageUtils.pruneUnusedThumbnails(getApplication(), remainingRefs)
            com.example.notifications.EventActionVault.pruneTo(
                activeEventIds = repository.getAllEventIds(),
                activeSourceKeys = repository.getAllSourceKeys()
            )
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
        val hasNotifAccess: Boolean,
        val nowMillis: Long,
        val activeSim: ActiveSimulationState?
    )
}
