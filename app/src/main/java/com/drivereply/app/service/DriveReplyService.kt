package com.drivereply.app.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.MainActivity
import com.drivereply.app.receiver.ActivityTransitionReceiver
import com.drivereply.app.util.DebugEventLogger
import com.drivereply.app.util.PermissionHelper
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class DriveReplyService : Service() {

    enum class DrivingStateSource {
        AUTOMATIC,
        ACTIVITY_RECOGNITION,
        BLUETOOTH,
        GPS_SPEED,
        ANDROID_AUTO,
        MANUAL_OVERRIDE,
        MANUAL_SIMULATION
    }

    companion object {
        private const val TAG = "DriveReplyService"
        private const val CHANNEL_ID = "drive_reply_service"
        private const val NOTIFICATION_ID = 1001
        private const val TRANSITION_PENDING_INTENT_REQUEST_CODE = 100
        private const val LISTENER_HEALTH_CHECK_INTERVAL_MS = 15_000L
        private const val LISTENER_REBIND_COOLDOWN_MS = 30_000L
        internal const val EXIT_DEBOUNCE_MS = 2 * 60 * 1000L // 2 minutes
        internal const val ANDROID_AUTO_EXIT_GRACE_MS = 15 * 1000L // 15 seconds
        internal const val CONVERSATION_COOLDOWN_MS = 15 * 60 * 1000L // 15 minutes
        private const val DEFAULT_NOTIFICATION_TEXT = "Service active — waiting for driving detection"
        private const val MANUAL_OVERRIDE_NOTIFICATION_TEXT = "Manual driving mode active — auto-reply enabled"
        private const val ANDROID_AUTO_NOTIFICATION_TEXT = "Driving detected via Android Auto — auto-reply active 🚗"

        private val _isDriving = MutableStateFlow(false)
        val isDriving: StateFlow<Boolean> = _isDriving.asStateFlow()
        private val _manualSimulationOverride = MutableStateFlow(false)
        val isManualSimulationActive: StateFlow<Boolean> = _manualSimulationOverride.asStateFlow()
        private val _manualOverride = MutableStateFlow(false)
        val isManualOverrideActive: StateFlow<Boolean> = _manualOverride.asStateFlow()
        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()
        private val _isAndroidAutoConnected = MutableStateFlow(false)
        val isAndroidAutoConnected: StateFlow<Boolean> = _isAndroidAutoConnected.asStateFlow()
        private val _isAndroidAutoSimulated = MutableStateFlow(false)
        val isAndroidAutoSimulated: StateFlow<Boolean> = _isAndroidAutoSimulated.asStateFlow()
        private val _androidAutoConnectionSource = MutableStateFlow(AndroidAutoConnectionSource.NONE)
        val androidAutoConnectionSource: StateFlow<AndroidAutoConnectionSource> =
            _androidAutoConnectionSource.asStateFlow()
        private val _activeSources: MutableSet<DrivingStateSource> = ConcurrentHashMap.newKeySet()
        private val _connectedBluetoothDevices: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val activityExitHandler = Handler(Looper.getMainLooper())
        private var activityExitRunnable: Runnable? = null
        private val androidAutoExitHandler = Handler(Looper.getMainLooper())
        private var androidAutoExitRunnable: Runnable? = null

        @Volatile
        var isActivityRecognitionEnabled: Boolean = true

        @Volatile
        private var isAndroidAutoTriggerEnabled: Boolean = false

        @Volatile
        private var realAndroidAutoConnected: Boolean = false

        @Volatile
        private var realAndroidAutoSource: AndroidAutoConnectionSource = AndroidAutoConnectionSource.NONE

        @Volatile
        private var _lastStartRequestedAtMs: Long = 0L
        val lastStartRequestedAtMs: Long get() = _lastStartRequestedAtMs

        @Volatile
        private var _drivingStartedAtMs: Long = 0L
        val drivingStartedAtMs: Long get() = _drivingStartedAtMs

        /**
         * Notification body shown on the persistent foreground-service
         * notification. Receivers and the service itself can update this
         * through [setNotificationText]; the service collects the flow and
         * republishes to the OS without anyone calling startService().
         */
        private val _notificationText = MutableStateFlow(
            "Service active — waiting for driving detection"
        )
        val notificationText: StateFlow<String> = _notificationText.asStateFlow()

        fun setNotificationText(text: String, logMessage: String = text) {
            if (_notificationText.value != text) {
                _notificationText.value = text
                DebugEventLogger.log(TAG, "Notification text set: $logMessage")
            }
        }

        private val _repliedContacts: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val _lastReplyTimestampByConversation = ConcurrentHashMap<String, Long>()
        private val _triggerSyncRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        fun requestTriggerSync() {
            _triggerSyncRequests.tryEmit(Unit)
        }

        fun hasRepliedToConversation(
            dedupeKey: String,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (dedupeKey in _repliedContacts) return true
            val lastReplyAt = _lastReplyTimestampByConversation[dedupeKey] ?: return false
            if ((nowMs - lastReplyAt) < CONVERSATION_COOLDOWN_MS) {
                return true
            }
            _lastReplyTimestampByConversation.remove(dedupeKey, lastReplyAt)
            return false
        }

        fun markConversationReplied(
            dedupeKey: String,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (hasRepliedToConversation(dedupeKey, nowMs)) return false
            val added = _repliedContacts.add(dedupeKey)
            if (added) {
                _lastReplyTimestampByConversation[dedupeKey] = nowMs
            }
            return added
        }

        fun unmarkConversationReplied(dedupeKey: String) {
            _repliedContacts.remove(dedupeKey)
            _lastReplyTimestampByConversation.remove(dedupeKey)
        }

        fun recordExternalReplyTimestamp(dedupeKey: String, timestampMs: Long) {
            if (timestampMs <= 0L) return
            _lastReplyTimestampByConversation.merge(dedupeKey, timestampMs, ::maxOf)
        }

        fun clearRepliedContacts(nowMs: Long = System.currentTimeMillis()) {
            _repliedContacts.clear()
            _lastReplyTimestampByConversation.entries.removeIf { (_, timestamp) ->
                (nowMs - timestamp) >= CONVERSATION_COOLDOWN_MS
            }
        }

        @Synchronized
        fun setDrivingState(
            driving: Boolean,
            source: DrivingStateSource = DrivingStateSource.AUTOMATIC,
            nowMs: Long = System.currentTimeMillis()
        ) {
            val isManualSource =
                source == DrivingStateSource.MANUAL_SIMULATION ||
                    source == DrivingStateSource.MANUAL_OVERRIDE

            if (!isManualSource && (_manualSimulationOverride.value || _manualOverride.value) && !driving) {
                _activeSources.remove(source)
                if (source == DrivingStateSource.AUTOMATIC) {
                    _activeSources.remove(DrivingStateSource.ACTIVITY_RECOGNITION)
                    _activeSources.remove(DrivingStateSource.BLUETOOTH)
                    _activeSources.remove(DrivingStateSource.GPS_SPEED)
                    _activeSources.remove(DrivingStateSource.ANDROID_AUTO)
                }
                DebugEventLogger.log(
                    TAG,
                    "Ignored automatic stop from $source while manual override is active"
                )
                return
            }

            if (source == DrivingStateSource.MANUAL_SIMULATION) {
                _manualSimulationOverride.value = driving
                if (driving) {
                    _activeSources.add(DrivingStateSource.MANUAL_SIMULATION)
                    _repliedContacts.clear()
                    _lastReplyTimestampByConversation.clear()
                } else {
                    _activeSources.remove(DrivingStateSource.MANUAL_SIMULATION)
                    _activeSources.remove(DrivingStateSource.AUTOMATIC)
                }
            } else if (source == DrivingStateSource.MANUAL_OVERRIDE) {
                _manualOverride.value = driving
                if (driving) {
                    _activeSources.add(DrivingStateSource.MANUAL_OVERRIDE)
                } else {
                    _activeSources.remove(DrivingStateSource.MANUAL_OVERRIDE)
                }
            } else if (source == DrivingStateSource.AUTOMATIC) {
                if (driving) {
                    _activeSources.add(DrivingStateSource.AUTOMATIC)
                } else {
                    _activeSources.remove(DrivingStateSource.AUTOMATIC)
                    _activeSources.remove(DrivingStateSource.ACTIVITY_RECOGNITION)
                    _activeSources.remove(DrivingStateSource.BLUETOOTH)
                    _activeSources.remove(DrivingStateSource.GPS_SPEED)
                    _activeSources.remove(DrivingStateSource.ANDROID_AUTO)
                }
            } else {
                if (driving) {
                    _activeSources.add(source)
                } else {
                    _activeSources.remove(source)
                }
            }

            val wasDriving = _isDriving.value
            val nextDriving = _activeSources.isNotEmpty()
            if (!wasDriving && nextDriving) {
                clearRepliedContacts(nowMs)
            }
            if ((!wasDriving && nextDriving) || (source == DrivingStateSource.MANUAL_SIMULATION && driving)) {
                _drivingStartedAtMs = nowMs
            } else if (!nextDriving) {
                _drivingStartedAtMs = 0L
            }

            DebugEventLogger.log(
                TAG,
                "Driving state -> $nextDriving (source=$source, activeSources=$_activeSources, manualOverride=${_manualOverride.value}, manualSimulation=${_manualSimulationOverride.value})"
            )
            _isDriving.value = nextDriving

            if (source == DrivingStateSource.MANUAL_SIMULATION) {
                if (driving) {
                    setNotificationText("Manual driving simulation active 🚗")
                } else if (_manualOverride.value) {
                    setNotificationText(MANUAL_OVERRIDE_NOTIFICATION_TEXT)
                } else if (nextDriving) {
                    setNotificationText("Driving detected — auto-reply active 🚗")
                } else {
                    setNotificationText(DEFAULT_NOTIFICATION_TEXT)
                }
            } else if (source == DrivingStateSource.MANUAL_OVERRIDE) {
                if (driving) {
                    setNotificationText(MANUAL_OVERRIDE_NOTIFICATION_TEXT)
                } else if (_manualSimulationOverride.value) {
                    setNotificationText("Manual driving simulation active 🚗")
                } else if (nextDriving) {
                    setNotificationText("Driving detected — auto-reply active 🚗")
                } else {
                    setNotificationText(DEFAULT_NOTIFICATION_TEXT)
                }
            }
        }

        @Synchronized
        fun onBluetoothDeviceConnected(address: String) {
            val normalized = address.trim()
            if (normalized.isNotEmpty()) {
                _connectedBluetoothDevices.add(normalized)
            }
            setDrivingState(true, DrivingStateSource.BLUETOOTH)
        }

        @Synchronized
        fun onBluetoothDeviceDisconnected(address: String) {
            val normalized = address.trim()
            if (normalized.isNotEmpty()) {
                _connectedBluetoothDevices.remove(normalized)
            }
            if (_connectedBluetoothDevices.isEmpty()) {
                setDrivingState(false, DrivingStateSource.BLUETOOTH)
            }
        }

        @Synchronized
        fun syncSelectedBluetoothDevices(selectedAddresses: Set<String>) {
            val allowed = selectedAddresses
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            _connectedBluetoothDevices.retainAll(allowed)
            if (DrivingStateSource.BLUETOOTH in _activeSources && _connectedBluetoothDevices.isEmpty()) {
                setDrivingState(false, DrivingStateSource.BLUETOOTH)
                if (!_isDriving.value) {
                    setNotificationText("Service active — waiting for driving detection")
                }
            }
        }

        @Synchronized
        fun onAndroidAutoConnectionChanged(snapshot: AndroidAutoConnectionSnapshot) {
            if (snapshot.isConnected) {
                cancelAndroidAutoExitGrace()
                realAndroidAutoConnected = true
                realAndroidAutoSource = snapshot.source
                _isAndroidAutoConnected.value = true
                if (!_isAndroidAutoSimulated.value) {
                    _androidAutoConnectionSource.value = snapshot.source
                }
                if (isAndroidAutoTriggerEnabled) {
                    setDrivingState(true, DrivingStateSource.ANDROID_AUTO)
                    if (!_manualSimulationOverride.value && !_manualOverride.value) {
                        setNotificationText(ANDROID_AUTO_NOTIFICATION_TEXT)
                    }
                }
                DebugEventLogger.log(
                    TAG,
                    "Android Auto connected (source=${snapshot.source}, triggerEnabled=$isAndroidAutoTriggerEnabled)",
                )
            } else {
                realAndroidAutoConnected = false
                realAndroidAutoSource = AndroidAutoConnectionSource.NONE
                if (_isAndroidAutoSimulated.value) {
                    _isAndroidAutoConnected.value = true
                    _androidAutoConnectionSource.value = AndroidAutoConnectionSource.SIMULATED
                    return
                }
                if (_isAndroidAutoConnected.value || DrivingStateSource.ANDROID_AUTO in _activeSources) {
                    cancelAndroidAutoExitGrace()
                    val runnable = Runnable {
                        completeAndroidAutoDisconnect()
                    }
                    androidAutoExitRunnable = runnable
                    androidAutoExitHandler.postDelayed(runnable, ANDROID_AUTO_EXIT_GRACE_MS)
                    DebugEventLogger.log(
                        TAG,
                        "Android Auto disconnected; starting ${ANDROID_AUTO_EXIT_GRACE_MS}ms reconnect grace",
                    )
                }
            }
        }

        @Synchronized
        private fun completeAndroidAutoDisconnect() {
            if (realAndroidAutoConnected || _isAndroidAutoSimulated.value) return
            androidAutoExitRunnable = null
            _isAndroidAutoConnected.value = false
            _androidAutoConnectionSource.value = AndroidAutoConnectionSource.NONE
            setDrivingState(false, DrivingStateSource.ANDROID_AUTO)
            if (!_isDriving.value) {
                setNotificationText(DEFAULT_NOTIFICATION_TEXT)
            }
            DebugEventLogger.log(TAG, "Android Auto disconnect grace elapsed; cleared AA state")
        }

        @Synchronized
        fun setAndroidAutoSimulation(enabled: Boolean) {
            cancelAndroidAutoExitGrace()
            _isAndroidAutoSimulated.value = enabled
            if (enabled) {
                _isAndroidAutoConnected.value = true
                _androidAutoConnectionSource.value = AndroidAutoConnectionSource.SIMULATED
                if (isAndroidAutoTriggerEnabled) {
                    setDrivingState(true, DrivingStateSource.ANDROID_AUTO)
                    if (!_manualSimulationOverride.value && !_manualOverride.value) {
                        setNotificationText(ANDROID_AUTO_NOTIFICATION_TEXT)
                    }
                }
                DebugEventLogger.log(TAG, "Android Auto simulation enabled")
            } else if (realAndroidAutoConnected) {
                _isAndroidAutoConnected.value = true
                _androidAutoConnectionSource.value = realAndroidAutoSource
                DebugEventLogger.log(TAG, "Android Auto simulation disabled; real AA connection remains active")
            } else {
                completeAndroidAutoDisconnect()
                DebugEventLogger.log(TAG, "Android Auto simulation disabled")
            }
        }

        @Synchronized
        fun updatePassiveAndroidAutoState(snapshot: AndroidAutoConnectionSnapshot) {
            if (_isServiceRunning.value || _isAndroidAutoSimulated.value) return
            realAndroidAutoConnected = snapshot.isConnected
            realAndroidAutoSource = snapshot.source
            _isAndroidAutoConnected.value = snapshot.isConnected
            _androidAutoConnectionSource.value = snapshot.source
        }

        internal fun cancelAndroidAutoExitGrace() {
            androidAutoExitRunnable?.let { androidAutoExitHandler.removeCallbacks(it) }
            androidAutoExitRunnable = null
        }

        @Synchronized
        internal fun setAndroidAutoTriggerEnabledForTest(enabled: Boolean) {
            isAndroidAutoTriggerEnabled = enabled
        }

        @Synchronized
        private fun clearAllDrivingState() {
            _activeSources.clear()
            _connectedBluetoothDevices.clear()
            _manualSimulationOverride.value = false
            _manualOverride.value = false
            _isDriving.value = false
            _drivingStartedAtMs = 0L
            _isAndroidAutoSimulated.value = false
            realAndroidAutoConnected = false
            realAndroidAutoSource = AndroidAutoConnectionSource.NONE
            _isAndroidAutoConnected.value = false
            _androidAutoConnectionSource.value = AndroidAutoConnectionSource.NONE
        }

        fun onActivityTransitionEnter() {
            cancelActivityExitDebounce()
            setDrivingState(true, DrivingStateSource.ACTIVITY_RECOGNITION)
            DebugEventLogger.log(TAG, "Detected IN_VEHICLE ENTER, driving mode enabled")
            setNotificationText("Driving detected — auto-reply active 🚗")
        }

        fun onActivityTransitionExit() {
            if (DrivingStateSource.ACTIVITY_RECOGNITION !in _activeSources) return
            cancelActivityExitDebounce()
            val runnable = Runnable {
                setDrivingState(false, DrivingStateSource.ACTIVITY_RECOGNITION)
                DebugEventLogger.log(TAG, "Detected IN_VEHICLE EXIT debounce elapsed")
                if (!_isDriving.value) {
                    setNotificationText("Driving stopped — auto-reply paused")
                }
                activityExitRunnable = null
            }
            activityExitRunnable = runnable
            activityExitHandler.postDelayed(runnable, EXIT_DEBOUNCE_MS)
            DebugEventLogger.log(TAG, "Detected IN_VEHICLE EXIT, debounce started (${EXIT_DEBOUNCE_MS}ms)")
        }

        fun cancelActivityExitDebounce() {
            activityExitRunnable?.let { activityExitHandler.removeCallbacks(it) }
            activityExitRunnable = null
        }

        internal fun resetStateForTest() {
            cancelActivityExitDebounce()
            cancelAndroidAutoExitGrace()
            isAndroidAutoTriggerEnabled = false
            clearAllDrivingState()
            _isServiceRunning.value = false
            _notificationText.value = DEFAULT_NOTIFICATION_TEXT
            _repliedContacts.clear()
            _lastReplyTimestampByConversation.clear()
        }

        fun start(context: Context): Boolean {
            val intent = Intent(context, DriveReplyService::class.java)
            return try {
                context.startForegroundService(intent)
                _lastStartRequestedAtMs = System.currentTimeMillis()
                DebugEventLogger.log(TAG, "Foreground service start requested")
                true
            } catch (e: Exception) {
                DebugEventLogger.log(TAG, "Foreground service start blocked or failed", e)
                false
            }
        }

        fun stop(context: Context) {
            cancelActivityExitDebounce()
            val intent = Intent(context, DriveReplyService::class.java)
            try {
                context.stopService(intent)
            } catch (e: Exception) {
                DebugEventLogger.log(TAG, "Foreground service stop failed", e)
            }
            _isServiceRunning.value = false
            clearAllDrivingState()
            DebugEventLogger.log(TAG, "Foreground service stop requested")
        }
    }

    private var transitionPendingIntent: PendingIntent? = null
    private var transitionsRegistered = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var fusedLocationClient: com.google.android.gms.location.FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    private val speedHandler = Handler(Looper.getMainLooper())
    private var speedExitRunnable: Runnable? = null
    private var speedSignalLossRunnable: Runnable? = null
    private var currentThreshold = 0
    private var isLocationTrackingActive = false
    private var latestActivityEnabled = true
    private var latestSelectedBluetoothDevices: Set<String> = emptySet()
    private var initialBluetoothProbeDone = false
    private var androidAutoMonitor: AndroidAutoConnectionMonitor? = null
    private val listenerHealthHandler = Handler(Looper.getMainLooper())
    private var listenerHealthRunnable: Runnable? = null
    private var lastListenerRebindAttemptMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        _isServiceRunning.value = true
        DebugEventLogger.log(TAG, "Service created")
        createNotificationChannel()
        promoteToForeground(includeLocation = false)
        startListenerHealthWatchdog()

        // Bridge the static notification-text state flow into the OS notification.
        // This lets receivers update the notification body without calling
        // startService() from a background context (which Android 12+ restricts).
        serviceScope.launch {
            notificationText.collect { text ->
                updateNotification(text)
            }
        }

        // Listen to activity recognition, speed activation threshold, and Bluetooth devices from DataStore
        val app = application as? DriveReplyApplication
        app?.preferencesManager?.activityRecognitionEnabled
            ?.onEach { enabled ->
                latestActivityEnabled = enabled
                isActivityRecognitionEnabled = enabled
                DebugEventLogger.log(TAG, "Activity recognition trigger enabled=$enabled")
                if (enabled) {
                    registerActivityTransitions()
                } else {
                    unregisterActivityTransitions()
                    cancelActivityExitDebounce()
                    setDrivingState(false, DrivingStateSource.ACTIVITY_RECOGNITION)
                }
            }
            ?.launchIn(serviceScope)

        app?.preferencesManager?.speedActivationThreshold
            ?.onEach { threshold ->
                currentThreshold = threshold
                DebugEventLogger.log(TAG, "Speed activation threshold updated to $threshold km/h")
                if (threshold > 0) {
                    startLocationSpeedTracking(threshold)
                } else {
                    stopLocationSpeedTracking()
                }
            }
            ?.launchIn(serviceScope)

        app?.preferencesManager?.bluetoothDevices
            ?.onEach { selectedDevices ->
                latestSelectedBluetoothDevices = selectedDevices
                syncSelectedBluetoothDevices(selectedDevices)
                if (!initialBluetoothProbeDone && selectedDevices.isNotEmpty()) {
                    initialBluetoothProbeDone = true
                    probeConnectedBluetoothDevices(selectedDevices)
                }
            }
            ?.launchIn(serviceScope)

        app?.preferencesManager?.manualOverrideActive
            ?.onEach { overrideActive ->
                if (overrideActive) {
                    if (!_manualOverride.value) {
                        setDrivingState(true, DrivingStateSource.MANUAL_OVERRIDE)
                    }
                } else if (_manualOverride.value) {
                    setDrivingState(false, DrivingStateSource.MANUAL_OVERRIDE)
                }
            }
            ?.launchIn(serviceScope)

        app?.preferencesManager?.androidAutoTriggerEnabled
            ?.onEach { enabled ->
                isAndroidAutoTriggerEnabled = enabled
                DebugEventLogger.log(TAG, "Android Auto trigger enabled=$enabled")
                if (enabled && _isAndroidAutoConnected.value) {
                    setDrivingState(true, DrivingStateSource.ANDROID_AUTO)
                    if (!_manualSimulationOverride.value && !_manualOverride.value) {
                        setNotificationText(ANDROID_AUTO_NOTIFICATION_TEXT)
                    }
                } else if (!enabled) {
                    setDrivingState(false, DrivingStateSource.ANDROID_AUTO)
                    if (!_isDriving.value) {
                        setNotificationText(DEFAULT_NOTIFICATION_TEXT)
                    }
                }
            }
            ?.launchIn(serviceScope)

        if (app != null) {
            combine(isAndroidAutoConnected, isDriving) { aaConnected, driving ->
                aaConnected to driving
            }
                .onEach { (aaConnected, driving) ->
                    app.androidAutoCompanion.onRuntimeStateChanged(aaConnected, driving)
                }
                .launchIn(serviceScope)
        }

        androidAutoMonitor = AndroidAutoConnectionMonitor(
            context = this,
            scope = serviceScope,
            onStateChanged = ::onAndroidAutoConnectionChanged,
        ).also { it.start() }

        _triggerSyncRequests
            .onEach {
                syncTriggersNow()
            }
            .launchIn(serviceScope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        syncTriggersNow()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        _isServiceRunning.value = false
        cancelActivityExitDebounce()
        cancelAndroidAutoExitGrace()
        androidAutoMonitor?.stop()
        androidAutoMonitor = null
        stopListenerHealthWatchdog()
        unregisterActivityTransitions()
        stopLocationSpeedTracking(demoteForeground = false)
        serviceScope.cancel()
        (application as? DriveReplyApplication)?.androidAutoCompanion?.onServiceStopped()
        clearAllDrivingState()
        DebugEventLogger.log(TAG, "Service destroyed")
        super.onDestroy()
    }

    private fun promoteToForeground(includeLocation: Boolean): Boolean {
        val canAttachLocation = includeLocation &&
            PermissionHelper.hasFineLocationPermission(this) &&
            PermissionHelper.hasBackgroundLocationPermission(this)

        val baseType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        val targetType = if (canAttachLocation) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                baseType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
        } else {
            baseType
        }

        return try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(_notificationText.value),
                targetType
            )
            canAttachLocation || !includeLocation
        } catch (e: Exception) {
            val isStartRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            if (canAttachLocation && (e is SecurityException || isStartRestricted)) {
                DebugEventLogger.w(
                    TAG,
                    "Location FGS promotion disallowed from current state; falling back to base service",
                    e
                )
                try {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        buildNotification(_notificationText.value),
                        baseType
                    )
                } catch (fallbackEx: Exception) {
                    DebugEventLogger.w(TAG, "Fallback foreground promotion failed", fallbackEx)
                }
                false
            } else {
                DebugEventLogger.w(TAG, "Foreground promotion failed", e)
                false
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "DriveReply Service",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent notification for DriveReply driving detection service"
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("DriveReply")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun syncTriggersNow() {
        if (latestActivityEnabled &&
            !transitionsRegistered &&
            PermissionHelper.hasActivityRecognitionPermission(this)
        ) {
            registerActivityTransitions()
        }
        if (currentThreshold > 0 &&
            !isLocationTrackingActive &&
            PermissionHelper.hasFineLocationPermission(this) &&
            PermissionHelper.hasBackgroundLocationPermission(this)
        ) {
            startLocationSpeedTracking(currentThreshold)
        }
        if (!initialBluetoothProbeDone &&
            latestSelectedBluetoothDevices.isNotEmpty() &&
            PermissionHelper.hasBluetoothConnectPermission(this)
        ) {
            initialBluetoothProbeDone = true
            probeConnectedBluetoothDevices(latestSelectedBluetoothDevices)
        }
        androidAutoMonitor?.refresh()
    }

    private fun probeConnectedBluetoothDevices(selectedDevices: Set<String>) {
        if (selectedDevices.isEmpty() || !PermissionHelper.hasBluetoothConnectPermission(this)) {
            return
        }
        val bluetoothManager = getSystemService(BluetoothManager::class.java) ?: return
        val adapter: BluetoothAdapter = bluetoothManager.adapter ?: return
        val appContext = applicationContext
        for (profile in listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)) {
            try {
                adapter.getProfileProxy(
                    appContext,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                            try {
                                val devices = try {
                                    proxy.connectedDevices
                                } catch (_: SecurityException) {
                                    emptyList()
                                }
                                for (device in devices) {
                                    val address = try {
                                        device.address?.trim().orEmpty()
                                    } catch (_: SecurityException) {
                                        ""
                                    }
                                    if (address.isNotEmpty() && address in latestSelectedBluetoothDevices) {
                                        val label = try {
                                            device.name?.takeIf { it.isNotBlank() } ?: address
                                        } catch (_: SecurityException) {
                                            address
                                        }
                                        onBluetoothDeviceConnected(address)
                                        setNotificationText(
                                            "Driving detected via Bluetooth connection: $label",
                                            logMessage = "Driving detected via Bluetooth connection: ${DebugEventLogger.redact(label)}"
                                        )
                                    }
                                }
                            } finally {
                                adapter.closeProfileProxy(p, proxy)
                            }
                        }

                        override fun onServiceDisconnected(p: Int) {}
                    },
                    profile
                )
            } catch (e: SecurityException) {
                DebugEventLogger.w(TAG, "Missing permission while probing Bluetooth profile $profile", e)
            }
        }
    }

    private fun registerActivityTransitions() {
        if (transitionsRegistered) return
        if (!PermissionHelper.hasActivityRecognitionPermission(this)) {
            transitionsRegistered = false
            DebugEventLogger.log(TAG, "Skipping activity transitions: ACTIVITY_RECOGNITION permission missing")
            return
        }
        val transitions = listOf(
            ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build(),
            ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                .build()
        )

        val request = ActivityTransitionRequest(transitions)

        val intent = Intent(this, ActivityTransitionReceiver::class.java)
        transitionPendingIntent = PendingIntent.getBroadcast(
            this,
            TRANSITION_PENDING_INTENT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        try {
            ActivityRecognition.getClient(this)
                .requestActivityTransitionUpdates(request, transitionPendingIntent!!)
                .addOnSuccessListener {
                    transitionsRegistered = true
                }
                .addOnFailureListener { e ->
                    transitionsRegistered = false
                    DebugEventLogger.w(TAG, "Activity transition registration failed", e)
                }
        } catch (e: SecurityException) {
            transitionsRegistered = false
            DebugEventLogger.w(TAG, "Missing permission for activity transition updates", e)
        }
    }

    private fun unregisterActivityTransitions() {
        val pendingIntent = transitionPendingIntent ?: PendingIntent.getBroadcast(
            this,
            TRANSITION_PENDING_INTENT_REQUEST_CODE,
            Intent(this, ActivityTransitionReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        try {
            ActivityRecognition.getClient(this)
                .removeActivityTransitionUpdates(pendingIntent)
        } catch (_: SecurityException) {
            // Permission may have been revoked
        }
        transitionsRegistered = false
    }

    private fun startLocationSpeedTracking(threshold: Int) {
        currentThreshold = threshold
        if (!PermissionHelper.hasFineLocationPermission(this) ||
            !PermissionHelper.hasBackgroundLocationPermission(this)
        ) {
            DebugEventLogger.log(
                TAG,
                "Skipping speed tracking: fine and background location permissions required"
            )
            stopLocationSpeedTracking()
            return
        }

        if (fusedLocationClient == null) {
            fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        }

        stopLocationSpeedTracking()
        if (!promoteToForeground(includeLocation = true)) {
            DebugEventLogger.log(TAG, "Skipping speed tracking: location foreground promotion disallowed")
            return
        }

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10000L) // 10 seconds
            .setMinUpdateIntervalMillis(5000L)
            .build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                val location = locationResult.lastLocation ?: return
                if (location.hasSpeed()) {
                    val speedKmH = location.speed * 3.6
                    if (speedKmH >= currentThreshold) {
                        speedExitRunnable?.let { speedHandler.removeCallbacks(it) }
                        speedExitRunnable = null
                        scheduleSpeedSignalLossExit()

                        setDrivingState(true, DrivingStateSource.GPS_SPEED)
                        setNotificationText("Driving detected via Speed — auto-reply active 🚗")
                    } else {
                        speedSignalLossRunnable?.let { speedHandler.removeCallbacks(it) }
                        speedSignalLossRunnable = null
                        if (DrivingStateSource.GPS_SPEED in _activeSources && speedExitRunnable == null) {
                            DebugEventLogger.log(
                                TAG,
                                String.format(Locale.US, "Speed below threshold (%.1f km/h), scheduling stop debounce", speedKmH)
                            )
                            speedExitRunnable = Runnable {
                                setDrivingState(false, DrivingStateSource.GPS_SPEED)
                                if (!_isDriving.value) {
                                    setNotificationText("Service active — waiting for driving detection")
                                }
                                speedExitRunnable = null
                            }
                            speedHandler.postDelayed(speedExitRunnable!!, EXIT_DEBOUNCE_MS)
                        }
                    }
                }
            }
        }

        try {
            fusedLocationClient?.requestLocationUpdates(locationRequest, locationCallback!!, Looper.getMainLooper())
            isLocationTrackingActive = true
        } catch (e: SecurityException) {
            isLocationTrackingActive = false
            DebugEventLogger.w(TAG, "Location speed updates denied", e)
            promoteToForeground(includeLocation = false)
        }
    }

    private fun scheduleSpeedSignalLossExit() {
        speedSignalLossRunnable?.let { speedHandler.removeCallbacks(it) }
        val runnable = Runnable {
            if (DrivingStateSource.GPS_SPEED in _activeSources) {
                DebugEventLogger.log(TAG, "GPS speed signal lost for debounce window, stopping speed trigger")
                setDrivingState(false, DrivingStateSource.GPS_SPEED)
                if (!_isDriving.value) {
                    setNotificationText("Service active — waiting for driving detection")
                }
            }
            speedSignalLossRunnable = null
        }
        speedSignalLossRunnable = runnable
        speedHandler.postDelayed(runnable, EXIT_DEBOUNCE_MS)
    }

    private fun stopLocationSpeedTracking(demoteForeground: Boolean = true) {
        locationCallback?.let { callback ->
            fusedLocationClient?.removeLocationUpdates(callback)
        }
        locationCallback = null
        speedExitRunnable?.let { speedHandler.removeCallbacks(it) }
        speedExitRunnable = null
        speedSignalLossRunnable?.let { speedHandler.removeCallbacks(it) }
        speedSignalLossRunnable = null
        setDrivingState(false, DrivingStateSource.GPS_SPEED)
        if (isLocationTrackingActive) {
            isLocationTrackingActive = false
            if (demoteForeground) {
                promoteToForeground(includeLocation = false)
            }
        }
    }

    private fun startListenerHealthWatchdog() {
        stopListenerHealthWatchdog()
        listenerHealthRunnable = object : Runnable {
            override fun run() {
                if (!WhatsAppNotificationListener.isListenerConnected.value &&
                    PermissionHelper.hasNotificationListenerPermission(this@DriveReplyService)
                ) {
                    val now = System.currentTimeMillis()
                    if ((now - lastListenerRebindAttemptMs) >= LISTENER_REBIND_COOLDOWN_MS) {
                        lastListenerRebindAttemptMs = now
                        PermissionHelper.requestNotificationListenerRebind(this@DriveReplyService)
                        DebugEventLogger.log(
                            TAG,
                            "Listener health check requested rebind (permissionGranted=true, connected=false)"
                        )
                    }
                }

                listenerHealthHandler.postDelayed(this, LISTENER_HEALTH_CHECK_INTERVAL_MS)
            }
        }
        listenerHealthHandler.postDelayed(listenerHealthRunnable!!, LISTENER_HEALTH_CHECK_INTERVAL_MS)
    }

    private fun stopListenerHealthWatchdog() {
        listenerHealthRunnable?.let { listenerHealthHandler.removeCallbacks(it) }
        listenerHealthRunnable = null
    }
}
