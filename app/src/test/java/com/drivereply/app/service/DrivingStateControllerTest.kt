package com.drivereply.app.service

import com.drivereply.app.service.DriveReplyService.DrivingStateSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DrivingStateControllerTest {

    @Before
    @After
    fun resetState() {
        DriveReplyService.resetStateForTest()
    }

    @Test
    fun multipleAutomaticSources_stayDrivingUntilLastSourceExits() {
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH)
        DriveReplyService.setDrivingState(true, DrivingStateSource.GPS_SPEED)
        assertTrue(DriveReplyService.isDriving.value)

        // Speed dropping below threshold should not stop Bluetooth-triggered driving
        DriveReplyService.setDrivingState(false, DrivingStateSource.GPS_SPEED)
        assertTrue(DriveReplyService.isDriving.value)

        // Disconnecting Bluetooth stops driving when no other triggers remain
        DriveReplyService.setDrivingState(false, DrivingStateSource.BLUETOOTH)
        assertFalse(DriveReplyService.isDriving.value)
    }

    @Test
    fun manualSimulationOverride_blocksAutomaticStopUntilCleared() {
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_SIMULATION)
        DriveReplyService.setDrivingState(true, DrivingStateSource.ACTIVITY_RECOGNITION)

        DriveReplyService.setDrivingState(false, DrivingStateSource.ACTIVITY_RECOGNITION)
        assertTrue(DriveReplyService.isDriving.value)

        DriveReplyService.setDrivingState(false, DrivingStateSource.AUTOMATIC)
        assertTrue(DriveReplyService.isDriving.value)

        DriveReplyService.setDrivingState(false, DrivingStateSource.MANUAL_SIMULATION)
        assertFalse(DriveReplyService.isDriving.value)
    }

    @Test
    fun conversationDeduplication_enforcesSessionAndCrossSessionCooldown() {
        val key = "com.whatsapp|tag:chat-1"
        val t0 = System.currentTimeMillis()

        assertFalse(DriveReplyService.hasRepliedToConversation(key, t0))
        assertTrue(DriveReplyService.markConversationReplied(key, t0))
        assertFalse(DriveReplyService.markConversationReplied(key, t0 + 1_000L))
        assertTrue(DriveReplyService.hasRepliedToConversation(key, t0 + 60_000L))

        // Transitioning off and back on clears session set, but 15m cooldown remains active
        DriveReplyService.setDrivingState(false, DrivingStateSource.BLUETOOTH)
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH)
        assertTrue(
            DriveReplyService.hasRepliedToConversation(
                key,
                t0 + DriveReplyService.CONVERSATION_COOLDOWN_MS - 1_000L
            )
        )
        assertFalse(
            DriveReplyService.hasRepliedToConversation(
                key,
                t0 + DriveReplyService.CONVERSATION_COOLDOWN_MS + 1L
            )
        )
    }

    @Test
    fun drivingStartedAtMs_tracksSessionStartAndPreservesInitialAutomaticStart() {
        assertEquals(0L, DriveReplyService.drivingStartedAtMs)

        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = 10_000L)
        assertEquals(10_000L, DriveReplyService.drivingStartedAtMs)

        // Second automatic source activating concurrently keeps the original session start
        DriveReplyService.setDrivingState(true, DrivingStateSource.GPS_SPEED, nowMs = 20_000L)
        assertEquals(10_000L, DriveReplyService.drivingStartedAtMs)

        // Manual simulation explicitly starts/refreshes the session timestamp
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_SIMULATION, nowMs = 30_000L)
        assertEquals(30_000L, DriveReplyService.drivingStartedAtMs)

        DriveReplyService.setDrivingState(false, DrivingStateSource.MANUAL_SIMULATION, nowMs = 40_000L)
        assertTrue(DriveReplyService.isDriving.value)
        assertEquals(30_000L, DriveReplyService.drivingStartedAtMs)

        DriveReplyService.setDrivingState(false, DrivingStateSource.BLUETOOTH, nowMs = 50_000L)
        DriveReplyService.setDrivingState(false, DrivingStateSource.GPS_SPEED, nowMs = 55_000L)
        assertFalse(DriveReplyService.isDriving.value)
        assertEquals(0L, DriveReplyService.drivingStartedAtMs)
    }

    @Test
    fun bluetoothDevices_stayDrivingUntilAllSelectedDevicesDisconnectAndTracksManualSimulation() {
        assertFalse(DriveReplyService.isManualSimulationActive.value)

        DriveReplyService.onBluetoothDeviceConnected("AA:BB:CC:11:22:33")
        DriveReplyService.onBluetoothDeviceConnected("AA:BB:CC:44:55:66")
        assertTrue(DriveReplyService.isDriving.value)
        assertFalse(DriveReplyService.isManualSimulationActive.value)

        DriveReplyService.onBluetoothDeviceDisconnected("AA:BB:CC:11:22:33")
        assertTrue(DriveReplyService.isDriving.value)

        DriveReplyService.onBluetoothDeviceDisconnected("AA:BB:CC:44:55:66")
        assertFalse(DriveReplyService.isDriving.value)

        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_SIMULATION, nowMs = 70_000L)
        assertTrue(DriveReplyService.isManualSimulationActive.value)
        DriveReplyService.setDrivingState(false, DrivingStateSource.MANUAL_SIMULATION, nowMs = 80_000L)
        assertFalse(DriveReplyService.isManualSimulationActive.value)
    }

    @Test
    fun syncSelectedBluetoothDevices_dropsUnselectedDevicesAndStopsDrivingWhenEmpty() {
        DriveReplyService.onBluetoothDeviceConnected("AA:BB:CC:11:22:33")
        DriveReplyService.onBluetoothDeviceConnected("AA:BB:CC:44:55:66")
        assertTrue(DriveReplyService.isDriving.value)

        // Keeping one connected device keeps Bluetooth driving active
        DriveReplyService.syncSelectedBluetoothDevices(setOf("AA:BB:CC:44:55:66"))
        assertTrue(DriveReplyService.isDriving.value)

        // Removing the last connected device from selection stops Bluetooth driving immediately
        DriveReplyService.syncSelectedBluetoothDevices(emptySet())
        assertFalse(DriveReplyService.isDriving.value)
    }

    @Test
    fun recordExternalReplyTimestamp_enforcesCooldownWindowAndExpiresCleanly() {
        val key = "com.whatsapp|contact:alice"
        val t0 = 1_000_000L

        DriveReplyService.recordExternalReplyTimestamp(key, t0)
        assertTrue(DriveReplyService.hasRepliedToConversation(key, t0 + 60_000L))

        val expiredAt = t0 + DriveReplyService.CONVERSATION_COOLDOWN_MS + 1L
        assertFalse(DriveReplyService.hasRepliedToConversation(key, expiredAt))
        assertTrue(DriveReplyService.markConversationReplied(key, expiredAt))
    }

    @Test
    fun manualOverride_blocksAutomaticStopAndPreservesActiveAutoSourcesOnRelease() {
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = 10_000L)
        DriveReplyService.setDrivingState(true, DrivingStateSource.ACTIVITY_RECOGNITION, nowMs = 15_000L)
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_OVERRIDE, nowMs = 20_000L)
        assertTrue(DriveReplyService.isDriving.value)
        assertTrue(DriveReplyService.isManualOverrideActive.value)
        assertFalse(DriveReplyService.isManualSimulationActive.value)

        // Automatic stops cannot exit driving while manual override is active
        DriveReplyService.setDrivingState(false, DrivingStateSource.ACTIVITY_RECOGNITION)
        DriveReplyService.setDrivingState(false, DrivingStateSource.GPS_SPEED)
        assertTrue(DriveReplyService.isDriving.value)
        assertTrue(DriveReplyService.isManualOverrideActive.value)

        // Releasing manual override preserves any still-active Bluetooth trigger
        DriveReplyService.setDrivingState(false, DrivingStateSource.MANUAL_OVERRIDE)
        assertFalse(DriveReplyService.isManualOverrideActive.value)
        assertTrue(DriveReplyService.isDriving.value)

        // Disconnecting Bluetooth now exits driving cleanly
        DriveReplyService.setDrivingState(false, DrivingStateSource.BLUETOOTH)
        assertFalse(DriveReplyService.isDriving.value)

        // Re-enabling manual override also blocks DrivingStateSource.AUTOMATIC stop
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_OVERRIDE, nowMs = 30_000L)
        DriveReplyService.setDrivingState(false, DrivingStateSource.AUTOMATIC)
        assertTrue(DriveReplyService.isDriving.value)
        DriveReplyService.setDrivingState(false, DrivingStateSource.MANUAL_OVERRIDE)
        assertFalse(DriveReplyService.isDriving.value)
    }

    @Test
    fun manualOverride_preservesCrossSessionCooldownUnlikeManualSimulation() {
        val key = "com.whatsapp|contact:bob"
        val t0 = 1_000_000L

        assertTrue(DriveReplyService.markConversationReplied(key, t0))
        DriveReplyService.setDrivingState(false, DrivingStateSource.AUTOMATIC, nowMs = t0 + 10_000L)

        // Enabling MANUAL_OVERRIDE must preserve the 15-minute cooldown window
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_OVERRIDE, nowMs = t0 + 60_000L)
        assertTrue(DriveReplyService.hasRepliedToConversation(key, t0 + 60_000L))

        // Contrast with MANUAL_SIMULATION, which explicitly clears cooldown for developer testing
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_SIMULATION, nowMs = t0 + 61_000L)
        assertFalse(DriveReplyService.hasRepliedToConversation(key, t0 + 61_000L))
    }

    @Test
    fun androidAutoSource_integratesWithConcurrentAutoAndManualOverrides() {
        DriveReplyService.setDrivingState(true, DrivingStateSource.ANDROID_AUTO, nowMs = 10_000L)
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = 11_000L)
        assertTrue(DriveReplyService.isDriving.value)

        // Exiting Android Auto keeps Bluetooth driving active
        DriveReplyService.setDrivingState(false, DrivingStateSource.ANDROID_AUTO, nowMs = 12_000L)
        assertTrue(DriveReplyService.isDriving.value)

        // Re-entering Android Auto while Bluetooth disconnects stays driving until Android Auto exits
        DriveReplyService.setDrivingState(true, DrivingStateSource.ANDROID_AUTO, nowMs = 13_000L)
        DriveReplyService.setDrivingState(false, DrivingStateSource.BLUETOOTH, nowMs = 14_000L)
        assertTrue(DriveReplyService.isDriving.value)

        // Manual override keeps driving active when ANDROID_AUTO exits, and clears cleanly once released
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_OVERRIDE, nowMs = 15_000L)
        DriveReplyService.setDrivingState(false, DrivingStateSource.ANDROID_AUTO, nowMs = 16_000L)
        assertTrue(DriveReplyService.isDriving.value)
        DriveReplyService.setDrivingState(false, DrivingStateSource.MANUAL_OVERRIDE, nowMs = 17_000L)
        assertFalse(DriveReplyService.isDriving.value)

        // AUTOMATIC stop also clears ANDROID_AUTO under manual override without stopping manual mode
        DriveReplyService.setDrivingState(true, DrivingStateSource.ANDROID_AUTO, nowMs = 18_000L)
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_OVERRIDE, nowMs = 19_000L)
        DriveReplyService.setDrivingState(false, DrivingStateSource.AUTOMATIC, nowMs = 20_000L)
        assertTrue(DriveReplyService.isDriving.value)
        DriveReplyService.setDrivingState(false, DrivingStateSource.MANUAL_OVERRIDE, nowMs = 21_000L)
        assertFalse(DriveReplyService.isDriving.value)
    }
}
