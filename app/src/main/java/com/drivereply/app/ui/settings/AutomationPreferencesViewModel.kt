package com.drivereply.app.ui.settings

import android.app.Application
import android.bluetooth.BluetoothManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.R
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
