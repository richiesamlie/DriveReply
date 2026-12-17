package com.drivereply.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "drivereply_prefs")

class PreferencesManager internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.dataStore)

    companion object {
        private val KEY_SERVICE_ENABLED = booleanPreferencesKey("is_service_enabled")
        private val KEY_REPLY_IN_GROUP_CHATS = booleanPreferencesKey("reply_in_group_chats")
        private val KEY_LOG_RETENTION_DAYS = intPreferencesKey("log_retention_days")
        private val KEY_BLUETOOTH_DEVICES = stringSetPreferencesKey("bluetooth_devices")
        private val KEY_SPEED_ACTIVATION_THRESHOLD = intPreferencesKey("speed_activation_threshold")
        private val KEY_ACTIVITY_RECOGNITION_ENABLED = booleanPreferencesKey("activity_recognition_enabled")
        private val KEY_DEBUG_LOGS_ENABLED = booleanPreferencesKey("debug_logs_enabled")
        private val KEY_HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        private val KEY_MANUAL_OVERRIDE_ACTIVE = booleanPreferencesKey("manual_override_active")
        private val KEY_TILE_STARTED_SERVICE = booleanPreferencesKey("tile_started_service")
    }

    val isServiceEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_SERVICE_ENABLED] ?: false
    }

    val replyInGroupChats: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_REPLY_IN_GROUP_CHATS] ?: false
    }

    val logRetentionDays: Flow<Int> = dataStore.data.map { prefs ->
        prefs[KEY_LOG_RETENTION_DAYS] ?: 7
    }

    val bluetoothDevices: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs[KEY_BLUETOOTH_DEVICES] ?: emptySet()
    }

    val speedActivationThreshold: Flow<Int> = dataStore.data.map { prefs ->
        prefs[KEY_SPEED_ACTIVATION_THRESHOLD] ?: 0 // 0 means disabled
    }

    val activityRecognitionEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ACTIVITY_RECOGNITION_ENABLED] ?: true
    }

    val debugLogsEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_DEBUG_LOGS_ENABLED] ?: false
    }

    val hasCompletedOnboarding: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_HAS_COMPLETED_ONBOARDING] ?: false
    }

    val manualOverrideActive: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_MANUAL_OVERRIDE_ACTIVE] ?: false
    }

    val tileStartedService: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_TILE_STARTED_SERVICE] ?: false
    }

    suspend fun setServiceEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SERVICE_ENABLED] = enabled
        }
    }

    suspend fun setServiceEnabledAndClearManualOverride(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SERVICE_ENABLED] = enabled
            prefs[KEY_MANUAL_OVERRIDE_ACTIVE] = false
            prefs[KEY_TILE_STARTED_SERVICE] = false
        }
    }

    suspend fun setManualOverrideSession(
        serviceEnabled: Boolean,
        manualOverride: Boolean,
        tileStartedService: Boolean,
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_SERVICE_ENABLED] = serviceEnabled
            prefs[KEY_MANUAL_OVERRIDE_ACTIVE] = manualOverride
            prefs[KEY_TILE_STARTED_SERVICE] = tileStartedService
        }
    }

    suspend fun clearManualOverrideSession(disableService: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_MANUAL_OVERRIDE_ACTIVE] = false
            prefs[KEY_TILE_STARTED_SERVICE] = false
            if (disableService) {
                prefs[KEY_SERVICE_ENABLED] = false
            }
        }
    }

    suspend fun clearManualOverrideOnBoot(): Boolean {
        var shouldStartService = false
        dataStore.edit { prefs ->
            val wasTileStarted = prefs[KEY_TILE_STARTED_SERVICE] ?: false
            prefs[KEY_MANUAL_OVERRIDE_ACTIVE] = false
            prefs[KEY_TILE_STARTED_SERVICE] = false
            if (wasTileStarted) {
                prefs[KEY_SERVICE_ENABLED] = false
            }
            shouldStartService = prefs[KEY_SERVICE_ENABLED] ?: false
        }
        return shouldStartService
    }

    suspend fun setReplyInGroupChats(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_REPLY_IN_GROUP_CHATS] = enabled
        }
    }

    suspend fun setLogRetentionDays(days: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_LOG_RETENTION_DAYS] = days
        }
    }

    suspend fun toggleBluetoothDevice(address: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLUETOOTH_DEVICES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(address)) {
                current.remove(address)
            }
            prefs[KEY_BLUETOOTH_DEVICES] = current
        }
    }

    suspend fun setSpeedActivationThreshold(threshold: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_SPEED_ACTIVATION_THRESHOLD] = threshold
        }
    }

    suspend fun setActivityRecognitionEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ACTIVITY_RECOGNITION_ENABLED] = enabled
        }
    }

    suspend fun setDebugLogsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_DEBUG_LOGS_ENABLED] = enabled
        }
    }

    suspend fun setHasCompletedOnboarding(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HAS_COMPLETED_ONBOARDING] = completed
        }
    }
}
