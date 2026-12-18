package com.drivereply.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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
        private val KEY_ANDROID_AUTO_TRIGGER_ENABLED = booleanPreferencesKey("android_auto_trigger_enabled")
        private val KEY_ANDROID_AUTO_CUE_MODE = stringPreferencesKey("android_auto_cue_mode")
        private val KEY_ANDROID_AUTO_ANNOUNCE_SENDER_NAME = booleanPreferencesKey("android_auto_announce_sender_name")
        private val KEY_ANDROID_AUTO_TRIP_SUMMARY_ENABLED = booleanPreferencesKey("android_auto_trip_summary_enabled")
        private val KEY_CONTEXT_PERSONALIZATION_ENABLED = booleanPreferencesKey("context_personalization_enabled")
        private val KEY_CONTEXT_URGENT_SUFFIX = stringPreferencesKey("context_urgent_suffix")
        private val KEY_CONTEXT_ETA_SUFFIX = stringPreferencesKey("context_eta_suffix")
        private val KEY_CONTEXT_QUESTION_SUFFIX = stringPreferencesKey("context_question_suffix")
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

    val androidAutoTriggerEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ANDROID_AUTO_TRIGGER_ENABLED] ?: false
    }

    val androidAutoCueMode: Flow<AndroidAutoCueMode> = dataStore.data.map { prefs ->
        AndroidAutoCueMode.fromStorage(prefs[KEY_ANDROID_AUTO_CUE_MODE])
    }

    val androidAutoAnnounceSenderName: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ANDROID_AUTO_ANNOUNCE_SENDER_NAME] ?: false
    }

    val androidAutoTripSummaryEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ANDROID_AUTO_TRIP_SUMMARY_ENABLED] ?: false
    }

    val contextPersonalizationConfig: Flow<ContextPersonalizationConfig> = dataStore.data.map { prefs ->
        ContextPersonalizationConfig(
            enabled = prefs[KEY_CONTEXT_PERSONALIZATION_ENABLED] ?: false,
            urgentSuffix = prefs[KEY_CONTEXT_URGENT_SUFFIX] ?: ContextPersonalizationConfig.DEFAULT_URGENT_SUFFIX,
            etaSuffix = prefs[KEY_CONTEXT_ETA_SUFFIX] ?: ContextPersonalizationConfig.DEFAULT_ETA_SUFFIX,
            questionSuffix = prefs[KEY_CONTEXT_QUESTION_SUFFIX]
                ?: ContextPersonalizationConfig.DEFAULT_QUESTION_SUFFIX,
        )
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

    suspend fun setAndroidAutoTriggerEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ANDROID_AUTO_TRIGGER_ENABLED] = enabled
        }
    }

    suspend fun setAndroidAutoCueMode(mode: AndroidAutoCueMode) {
        dataStore.edit { prefs ->
            prefs[KEY_ANDROID_AUTO_CUE_MODE] = mode.storageValue
        }
    }

    suspend fun setAndroidAutoAnnounceSenderName(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ANDROID_AUTO_ANNOUNCE_SENDER_NAME] = enabled
        }
    }

    suspend fun setAndroidAutoTripSummaryEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ANDROID_AUTO_TRIP_SUMMARY_ENABLED] = enabled
        }
    }

    suspend fun setContextPersonalizationEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_CONTEXT_PERSONALIZATION_ENABLED] = enabled
        }
    }

    suspend fun setContextIntentSuffixes(
        urgentSuffix: String,
        etaSuffix: String,
        questionSuffix: String,
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_CONTEXT_URGENT_SUFFIX] =
                urgentSuffix.trim().take(ContextPersonalizationConfig.MAX_SUFFIX_LENGTH)
            prefs[KEY_CONTEXT_ETA_SUFFIX] =
                etaSuffix.trim().take(ContextPersonalizationConfig.MAX_SUFFIX_LENGTH)
            prefs[KEY_CONTEXT_QUESTION_SUFFIX] =
                questionSuffix.trim().take(ContextPersonalizationConfig.MAX_SUFFIX_LENGTH)
        }
    }

    suspend fun resetContextIntentSuffixes() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_CONTEXT_URGENT_SUFFIX)
            prefs.remove(KEY_CONTEXT_ETA_SUFFIX)
            prefs.remove(KEY_CONTEXT_QUESTION_SUFFIX)
        }
    }
}
