package com.drivereply.app.receiver

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.service.DriveReplyService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = DriveReplyApplication::class)
class BootReceiverTest {

    private lateinit var app: DriveReplyApplication
    private lateinit var receiver: BootReceiver

    @Before
    fun setUp() = runBlocking {
        DriveReplyService.resetStateForTest()
        app = ApplicationProvider.getApplicationContext()
        receiver = BootReceiver()
        app.preferencesManager.setServiceEnabledAndClearManualOverride(false)
        clearStartedServices()
    }

    @After
    fun tearDown() = runBlocking {
        DriveReplyService.resetStateForTest()
        app.preferencesManager.setServiceEnabledAndClearManualOverride(false)
        clearStartedServices()
    }

    private fun clearStartedServices() {
        val shadowApp = Shadows.shadowOf(app)
        while (shadowApp.nextStartedService != null) {
            // Drain queue
        }
    }

    @Test
    fun bootCompleted_clearsTileStartedSessionAndDoesNotStartService() = runBlocking {
        app.preferencesManager.setManualOverrideSession(
            serviceEnabled = true,
            manualOverride = true,
            tileStartedService = true,
        )

        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        receiver.lastWorkJob?.join()

        assertFalse(app.preferencesManager.manualOverrideActive.first())
        assertFalse(app.preferencesManager.tileStartedService.first())
        assertFalse(app.preferencesManager.isServiceEnabled.first())
        assertNull(Shadows.shadowOf(app).nextStartedService)
    }

    @Test
    fun bootCompleted_clearsManualOverrideAndStartsServiceWhenUserEnabledMonitoring() = runBlocking {
        app.preferencesManager.setManualOverrideSession(
            serviceEnabled = true,
            manualOverride = true,
            tileStartedService = false,
        )

        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        receiver.lastWorkJob?.join()

        assertFalse(app.preferencesManager.manualOverrideActive.first())
        assertFalse(app.preferencesManager.tileStartedService.first())
        assertTrue(app.preferencesManager.isServiceEnabled.first())
        val startedIntent = Shadows.shadowOf(app).nextStartedService
        assertNotNull(startedIntent)
        assertEquals(DriveReplyService::class.java.name, startedIntent?.component?.className)
    }

    @Test
    fun packageReplaced_preservesManualOverrideAndStartsServiceWhenEnabled() = runBlocking {
        app.preferencesManager.setManualOverrideSession(
            serviceEnabled = true,
            manualOverride = true,
            tileStartedService = true,
        )

        receiver.onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        receiver.lastWorkJob?.join()

        assertTrue(app.preferencesManager.manualOverrideActive.first())
        assertTrue(app.preferencesManager.tileStartedService.first())
        assertTrue(app.preferencesManager.isServiceEnabled.first())
        val startedIntent = Shadows.shadowOf(app).nextStartedService
        assertNotNull(startedIntent)
        assertEquals(DriveReplyService::class.java.name, startedIntent?.component?.className)
    }
}
