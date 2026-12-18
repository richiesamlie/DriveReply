package com.drivereply.app.ui.settings

import android.app.Application
import android.bluetooth.BluetoothManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.R
import com.drivereply.app.data.AndroidAutoCueMode
import com.drivereply.app.data.ContextPersonalizationConfig
import com.drivereply.app.service.AndroidAutoConnectionMonitor
import com.drivereply.app.service.CueSuppressionReason
import com.drivereply.app.service.DriveReplyService
import com.drivereply.app.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AutomationPreferencesViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DriveReplyApplication
    private val preferencesManager = app.preferencesManager
    private val replyLogDao = app.database.replyLogDao()

    private val _pairedBluetoothDevices = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val pairedBluetoothDevices: StateFlow<List<Pair<String, String>>> = _pairedBluetoothDevices.asStateFlow()

    val replyInGroupChats: StateFlow<Boolean> = preferencesManager.replyInGroupChats
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    val logRetentionDays: StateFlow<Int> = preferencesManager.logRetentionDays
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 7,
        )

    val bluetoothDevices: StateFlow<Set<String>> = preferencesManager.bluetoothDevices
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptySet(),
        )

    val speedActivationThreshold: StateFlow<Int> = preferencesManager.speedActivationThreshold
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0,
        )

    val activityRecognitionEnabled: StateFlow<Boolean> = preferencesManager.activityRecognitionEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = true,
        )

    val androidAutoTriggerEnabled: StateFlow<Boolean> = preferencesManager.androidAutoTriggerEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    val androidAutoCueMode: StateFlow<AndroidAutoCueMode> = preferencesManager.androidAutoCueMode
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AndroidAutoCueMode.OFF,
        )

    val androidAutoAnnounceSenderName: StateFlow<Boolean> = preferencesManager.androidAutoAnnounceSenderName
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    val androidAutoTripSummaryEnabled: StateFlow<Boolean> = preferencesManager.androidAutoTripSummaryEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    val isAndroidAutoConnected: StateFlow<Boolean> = DriveReplyService.isAndroidAutoConnected

    val contextPersonalizationConfig: StateFlow<ContextPersonalizationConfig> =
        preferencesManager.contextPersonalizationConfig
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = ContextPersonalizationConfig(),
            )

    fun refreshPairedBluetoothDevices() {
        viewModelScope.launch {
            _pairedBluetoothDevices.value = withContext(Dispatchers.IO) {
                loadPairedBluetoothDevices()
            }
        }
    }

    fun setReplyInGroupChats(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setReplyInGroupChats(enabled)
        }
    }

    fun setLogRetentionDays(days: Int) {
        viewModelScope.launch {
            preferencesManager.setLogRetentionDays(days)
            if (days > 0) {
                val threshold = System.currentTimeMillis() - (days.toLong() * 24L * 60L * 60L * 1_000L)
                replyLogDao.deleteOlderThan(threshold)
            }
        }
    }

    fun toggleBluetoothDevice(address: String) {
        viewModelScope.launch {
            preferencesManager.toggleBluetoothDevice(address)
        }
    }

    fun setSpeedActivationThreshold(threshold: Int) {
        viewModelScope.launch {
            preferencesManager.setSpeedActivationThreshold(threshold)
        }
    }

    fun setActivityRecognitionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setActivityRecognitionEnabled(enabled)
        }
    }

    fun setAndroidAutoTriggerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAndroidAutoTriggerEnabled(enabled)
        }
    }

    fun setAndroidAutoCueMode(mode: AndroidAutoCueMode) {
        viewModelScope.launch {
            preferencesManager.setAndroidAutoCueMode(mode)
        }
    }

    fun setAndroidAutoAnnounceSenderName(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAndroidAutoAnnounceSenderName(enabled)
        }
    }

    fun setAndroidAutoTripSummaryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAndroidAutoTripSummaryEnabled(enabled)
        }
    }

    fun testAndroidAutoCue(): CueSuppressionReason? =
        app.androidAutoCompanion.playTestCue(
            mode = androidAutoCueMode.value,
            announceSenderName = androidAutoAnnounceSenderName.value,
        )

    fun refreshAndroidAutoConnection() {
        if (DriveReplyService.isServiceRunning.value) return
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                AndroidAutoConnectionMonitor.queryConnectionState(app)
            }
            DriveReplyService.updatePassiveAndroidAutoState(snapshot)
        }
    }

    fun setContextPersonalizationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setContextPersonalizationEnabled(enabled)
        }
    }

    fun setContextIntentSuffixes(
        urgentSuffix: String,
        etaSuffix: String,
        questionSuffix: String,
    ) {
        viewModelScope.launch {
            preferencesManager.setContextIntentSuffixes(
                urgentSuffix = urgentSuffix,
                etaSuffix = etaSuffix,
                questionSuffix = questionSuffix,
            )
        }
    }

    fun resetContextIntentSuffixes() {
        viewModelScope.launch {
            preferencesManager.resetContextIntentSuffixes()
        }
    }

    private fun loadPairedBluetoothDevices(): List<Pair<String, String>> {
        if (!PermissionHelper.hasBluetoothConnectPermission(app)) return emptyList()
        val bluetoothManager = app.getSystemService(Application.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter ?: return emptyList()
        val fallbackName = app.getString(R.string.settings_auto_bt_unknown_device)
        return try {
            adapter.bondedDevices.map { (it.name ?: fallbackName) to it.address }
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}
