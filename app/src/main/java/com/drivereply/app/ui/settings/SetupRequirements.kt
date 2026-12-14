package com.drivereply.app.ui.settings

enum class SetupRequirement {
    NOTIFICATION_LISTENER_PERMISSION,
    NOTIFICATION_LISTENER_CONNECTED,
    NOTIFICATION_PERMISSION,
    BATTERY_OPTIMIZATION,
    ACTIVITY_RECOGNITION,
    FINE_LOCATION,
    BACKGROUND_LOCATION,
    BLUETOOTH_CONNECT,
}

data class SetupRequirementSummary(
    val totalRequired: Int,
    val completedRequired: Int,
    val missing: List<SetupRequirement>,
)

fun evaluateSetupRequirements(
    hasNotificationListener: Boolean,
    isNotificationListenerConnected: Boolean,
    requiresPostNotifications: Boolean,
    hasNotificationPermission: Boolean,
    isBatteryOptimizationExempt: Boolean,
    activityRecognitionEnabled: Boolean,
    hasActivityRecognition: Boolean,
    speedActivationThreshold: Int,
    hasFineLocation: Boolean,
    hasBackgroundLocation: Boolean,
    requiresBluetoothConnect: Boolean,
    hasSelectedBluetoothDevices: Boolean,
    hasBluetoothConnect: Boolean,
): SetupRequirementSummary {
    val checks = buildList {
        add(SetupRequirement.NOTIFICATION_LISTENER_PERMISSION to hasNotificationListener)
        add(SetupRequirement.NOTIFICATION_LISTENER_CONNECTED to isNotificationListenerConnected)
        if (requiresPostNotifications) {
            add(SetupRequirement.NOTIFICATION_PERMISSION to hasNotificationPermission)
        }
        add(SetupRequirement.BATTERY_OPTIMIZATION to isBatteryOptimizationExempt)
        if (activityRecognitionEnabled) {
            add(SetupRequirement.ACTIVITY_RECOGNITION to hasActivityRecognition)
        }
        if (speedActivationThreshold > 0) {
            add(SetupRequirement.FINE_LOCATION to hasFineLocation)
            add(SetupRequirement.BACKGROUND_LOCATION to hasBackgroundLocation)
        }
        if (requiresBluetoothConnect && hasSelectedBluetoothDevices) {
            add(SetupRequirement.BLUETOOTH_CONNECT to hasBluetoothConnect)
        }
    }

    val missing = checks.filterNot { it.second }.map { it.first }
    return SetupRequirementSummary(
        totalRequired = checks.size,
        completedRequired = checks.size - missing.size,
        missing = missing,
    )
}
