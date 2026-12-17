package com.drivereply.app.service

import android.app.Application
import android.content.Context
import android.service.quicksettings.Tile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.drivereply.app.R
import com.drivereply.app.data.PreferencesManager
import com.drivereply.app.service.DriveReplyService.DrivingStateSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DriveReplyTileServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var preferencesManager: PreferencesManager

    @Before
    fun setUp() {
        DriveReplyService.resetStateForTest()
        context = ApplicationProvider.getApplicationContext()
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { tempFolder.newFile("tile_test.preferences_pb") },
        )
        preferencesManager = PreferencesManager(dataStore)
    }

    @After
    fun tearDown() {
        DriveReplyService.resetStateForTest()
        dataStoreScope.cancel()
    }

    @Test
    fun resolveTilePresentation_coversAllStates() {
        assertEquals(
            TilePresentation(Tile.STATE_INACTIVE, R.string.qs_tile_subtitle_setup_required),
            resolveTilePresentation(
                hasListenerPermission = false,
                isServiceEnabled = false,
                isDriving = false,
                isManualOverride = false,
                isManualSimulation = false,
            ),
        )
        assertEquals(
            TilePresentation(Tile.STATE_ACTIVE, R.string.qs_tile_subtitle_manual_override),
            resolveTilePresentation(
                hasListenerPermission = true,
                isServiceEnabled = true,
                isDriving = true,
                isManualOverride = true,
                isManualSimulation = false,
            ),
        )
        assertEquals(
            TilePresentation(Tile.STATE_ACTIVE, R.string.qs_tile_subtitle_simulation),
            resolveTilePresentation(
                hasListenerPermission = true,
                isServiceEnabled = true,
                isDriving = true,
                isManualOverride = false,
                isManualSimulation = true,
            ),
        )
        assertEquals(
            TilePresentation(Tile.STATE_ACTIVE, R.string.qs_tile_subtitle_auto_detected),
            resolveTilePresentation(
                hasListenerPermission = true,
                isServiceEnabled = true,
                isDriving = true,
                isManualOverride = false,
                isManualSimulation = false,
            ),
        )
        // If already driving while permission was revoked, keep tile active so user can turn it off
        assertEquals(
            TilePresentation(Tile.STATE_ACTIVE, R.string.qs_tile_subtitle_manual_override),
            resolveTilePresentation(
                hasListenerPermission = false,
                isServiceEnabled = true,
                isDriving = true,
                isManualOverride = true,
                isManualSimulation = false,
            ),
        )
        assertEquals(
            TilePresentation(Tile.STATE_INACTIVE, R.string.qs_tile_subtitle_monitoring),
            resolveTilePresentation(
                hasListenerPermission = true,
                isServiceEnabled = true,
                isDriving = false,
                isManualOverride = false,
                isManualSimulation = false,
            ),
        )
        assertEquals(
            TilePresentation(Tile.STATE_INACTIVE, R.string.qs_tile_subtitle_off),
            resolveTilePresentation(
                hasListenerPermission = true,
                isServiceEnabled = false,
                isDriving = false,
                isManualOverride = false,
                isManualSimulation = false,
            ),
        )
    }

    @Test
    fun resolveTileClickAction_coversAllTransitions() {
        assertEquals(
            TileClickAction.OPEN_SETUP,
            resolveTileClickAction(
                hasListenerPermission = false,
                isDriving = false,
                isManualOverride = false,
                isManualSimulation = false,
            ),
        )
        assertEquals(
            TileClickAction.DISABLE_MANUAL,
            resolveTileClickAction(
                hasListenerPermission = true,
                isDriving = true,
                isManualOverride = true,
                isManualSimulation = false,
            ),
        )
        assertEquals(
            TileClickAction.DISABLE_MANUAL,
            resolveTileClickAction(
                hasListenerPermission = true,
                isDriving = true,
                isManualOverride = false,
                isManualSimulation = true,
            ),
        )
        assertEquals(
            TileClickAction.PAUSE_AUTO_DRIVING,
            resolveTileClickAction(
                hasListenerPermission = true,
                isDriving = true,
                isManualOverride = false,
                isManualSimulation = false,
            ),
        )
        assertEquals(
            TileClickAction.ENABLE_MANUAL,
            resolveTileClickAction(
                hasListenerPermission = true,
                isDriving = false,
                isManualOverride = false,
                isManualSimulation = false,
            ),
        )
    }

    @Test
    fun enableAndDisableFromOff_autoStartsAndStopsService() = runTest {
        var startedCount = 0
        var stoppedCount = 0
        var rebindCount = 0

        val started = ManualDrivingController.enableManualOverride(
            context = context,
            preferencesManager = preferencesManager,
            startService = {
                startedCount += 1
                true
            },
            requestListenerRebind = { rebindCount += 1 },
            hasListenerPermission = { true },
            isListenerConnected = { false },
        )

        assertTrue(started)
        assertEquals(1, startedCount)
        assertEquals(1, rebindCount)
        assertTrue(DriveReplyService.isDriving.value)
        assertTrue(DriveReplyService.isManualOverrideActive.value)
        assertTrue(preferencesManager.isServiceEnabled.first())
        assertTrue(preferencesManager.manualOverrideActive.first())
        assertTrue(preferencesManager.tileStartedService.first())

        ManualDrivingController.disableManualOverride(
            context = context,
            preferencesManager = preferencesManager,
            stopService = {
                stoppedCount += 1
                DriveReplyService.resetStateForTest()
            },
        )

        assertEquals(1, stoppedCount)
        assertFalse(DriveReplyService.isDriving.value)
        assertFalse(DriveReplyService.isManualOverrideActive.value)
        assertFalse(preferencesManager.isServiceEnabled.first())
        assertFalse(preferencesManager.manualOverrideActive.first())
        assertFalse(preferencesManager.tileStartedService.first())
    }

    @Test
    fun enableAndDisableFromMonitoring_keepsMonitoringServiceOn() = runTest {
        preferencesManager.setServiceEnabled(true)
        var startedCount = 0
        var stoppedCount = 0

        val started = ManualDrivingController.enableManualOverride(
            context = context,
            preferencesManager = preferencesManager,
            startService = {
                startedCount += 1
                true
            },
            requestListenerRebind = {},
            hasListenerPermission = { true },
            isListenerConnected = { true },
        )

        assertTrue(started)
        assertEquals(1, startedCount)
        assertFalse(preferencesManager.tileStartedService.first())
        assertTrue(preferencesManager.manualOverrideActive.first())

        ManualDrivingController.disableManualOverride(
            context = context,
            preferencesManager = preferencesManager,
            stopService = { stoppedCount += 1 },
        )

        assertEquals(0, stoppedCount)
        assertFalse(DriveReplyService.isManualOverrideActive.value)
        assertFalse(DriveReplyService.isDriving.value)
        assertTrue(preferencesManager.isServiceEnabled.first())
        assertFalse(preferencesManager.manualOverrideActive.first())
    }

    @Test
    fun pauseFromAutoDetected_turnsOffServiceAndClearsDrivingState() = runTest {
        preferencesManager.setServiceEnabled(true)
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH)
        var stoppedCount = 0

        ManualDrivingController.pauseFromAutoDetected(
            context = context,
            preferencesManager = preferencesManager,
            stopService = {
                stoppedCount += 1
                DriveReplyService.resetStateForTest()
            },
        )

        assertEquals(1, stoppedCount)
        assertFalse(preferencesManager.isServiceEnabled.first())
        assertFalse(preferencesManager.manualOverrideActive.first())
        assertFalse(preferencesManager.tileStartedService.first())
        assertFalse(DriveReplyService.isDriving.value)
    }

    @Test
    fun enableManualOverride_rollsBackStateWhenForegroundStartBlocked() = runTest {
        val started = ManualDrivingController.enableManualOverride(
            context = context,
            preferencesManager = preferencesManager,
            startService = { false },
            requestListenerRebind = {},
            hasListenerPermission = { true },
            isListenerConnected = { true },
        )

        assertFalse(started)
        assertFalse(DriveReplyService.isManualOverrideActive.value)
        assertFalse(DriveReplyService.isDriving.value)
        assertFalse(preferencesManager.isServiceEnabled.first())
        assertFalse(preferencesManager.manualOverrideActive.first())
        assertFalse(preferencesManager.tileStartedService.first())
    }

    @Test
    fun disableManualOverride_clearsManualSimulationWhenRequested() = runTest {
        preferencesManager.setServiceEnabled(true)
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_SIMULATION)
        assertTrue(DriveReplyService.isManualSimulationActive.value)

        ManualDrivingController.disableManualOverride(
            context = context,
            preferencesManager = preferencesManager,
            clearSimulationToo = true,
            stopService = {},
        )

        assertFalse(DriveReplyService.isManualSimulationActive.value)
        assertFalse(DriveReplyService.isDriving.value)
        assertTrue(preferencesManager.isServiceEnabled.first())
    }
}
