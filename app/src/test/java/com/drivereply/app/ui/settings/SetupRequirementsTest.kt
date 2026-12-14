package com.drivereply.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupRequirementsTest {

    @Test
    fun defaultActivityOnly_excludesLocationAndBluetoothFromMissing() {
        val summary = evaluateSetupRequirements(
            hasNotificationListener = true,
            isNotificationListenerConnected = true,
            requiresPostNotifications = true,
            hasNotificationPermission = true,
            isBatteryOptimizationExempt = true,
            activityRecognitionEnabled = true,
            hasActivityRecognition = false,
            speedActivationThreshold = 0,
            hasFineLocation = false,
            hasBackgroundLocation = false,
            requiresBluetoothConnect = true,
            hasSelectedBluetoothDevices = false,
            hasBluetoothConnect = false,
        )

        assertEquals(5, summary.totalRequired)
        assertEquals(4, summary.completedRequired)
        assertEquals(listOf(SetupRequirement.ACTIVITY_RECOGNITION), summary.missing)
    }

    @Test
    fun speedTriggerEnabled_requiresFineAndBackgroundLocation() {
        val summary = evaluateSetupRequirements(
            hasNotificationListener = true,
            isNotificationListenerConnected = true,
            requiresPostNotifications = false,
            hasNotificationPermission = false,
            isBatteryOptimizationExempt = true,
            activityRecognitionEnabled = false,
            hasActivityRecognition = false,
            speedActivationThreshold = 30,
            hasFineLocation = true,
            hasBackgroundLocation = false,
            requiresBluetoothConnect = false,
            hasSelectedBluetoothDevices = false,
            hasBluetoothConnect = false,
        )

        assertEquals(5, summary.totalRequired)
        assertEquals(4, summary.completedRequired)
        assertEquals(listOf(SetupRequirement.BACKGROUND_LOCATION), summary.missing)
    }

    @Test
    fun selectedBluetoothDevices_requiresBluetoothConnectOnAndroid12Plus() {
        val summary = evaluateSetupRequirements(
            hasNotificationListener = true,
            isNotificationListenerConnected = true,
            requiresPostNotifications = true,
            hasNotificationPermission = true,
            isBatteryOptimizationExempt = true,
            activityRecognitionEnabled = false,
            hasActivityRecognition = false,
            speedActivationThreshold = 0,
            hasFineLocation = false,
            hasBackgroundLocation = false,
            requiresBluetoothConnect = true,
            hasSelectedBluetoothDevices = true,
            hasBluetoothConnect = false,
        )

        assertEquals(5, summary.totalRequired)
        assertEquals(4, summary.completedRequired)
        assertEquals(listOf(SetupRequirement.BLUETOOTH_CONNECT), summary.missing)
    }

    @Test
    fun allEnabledRequirementsGranted_reportsZeroMissing() {
        val summary = evaluateSetupRequirements(
            hasNotificationListener = true,
            isNotificationListenerConnected = true,
            requiresPostNotifications = true,
            hasNotificationPermission = true,
            isBatteryOptimizationExempt = true,
            activityRecognitionEnabled = true,
            hasActivityRecognition = true,
            speedActivationThreshold = 15,
            hasFineLocation = true,
            hasBackgroundLocation = true,
            requiresBluetoothConnect = true,
            hasSelectedBluetoothDevices = true,
            hasBluetoothConnect = true,
        )

        assertEquals(8, summary.totalRequired)
        assertEquals(8, summary.completedRequired)
        assertTrue(summary.missing.isEmpty())
        assertFalse(SetupRequirement.FINE_LOCATION in summary.missing)
    }
}
