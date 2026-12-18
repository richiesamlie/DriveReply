package com.drivereply.app.service

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.UiModeManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidAutoConnectionMonitorTest {

    private lateinit var app: Application

    private class FakeCarConnectionProvider(
        var connectionState: Int = AndroidAutoConnectionMonitor.CONNECTION_TYPE_NOT_CONNECTED,
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            return MatrixCursor(arrayOf(AndroidAutoConnectionMonitor.CAR_CONNECTION_STATE_COLUMN)).apply {
                addRow(arrayOf(connectionState))
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0
    }

    @Before
    fun setUp() {
        DriveReplyService.resetStateForTest()
        app = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        DriveReplyService.resetStateForTest()
    }

    @Test
    fun queryConnectionState_usesProviderValuesAndFallsBackToUiModeManager() {
        val uiModeManager = app.getSystemService(UiModeManager::class.java)
        uiModeManager.enableCarMode(0)

        // Without CarConnection provider, UiModeManager car mode acts as fallback
        assertEquals(
            AndroidAutoConnectionSnapshot(true, AndroidAutoConnectionSource.UI_MODE_CAR),
            AndroidAutoConnectionMonitor.queryConnectionState(app),
        )

        uiModeManager.disableCarMode(0)
        assertEquals(
            AndroidAutoConnectionSnapshot(false, AndroidAutoConnectionSource.NONE),
            AndroidAutoConnectionMonitor.queryConnectionState(app),
        )

        // When CarConnection provider exists, its explicit state takes precedence
        val provider = FakeCarConnectionProvider(AndroidAutoConnectionMonitor.CONNECTION_TYPE_PROJECTION)
        ShadowContentResolver.registerProviderInternal("androidx.car.app.connection", provider)

        assertEquals(
            AndroidAutoConnectionSnapshot(true, AndroidAutoConnectionSource.PROJECTION),
            AndroidAutoConnectionMonitor.queryConnectionState(app),
        )

        provider.connectionState = AndroidAutoConnectionMonitor.CONNECTION_TYPE_NATIVE
        assertEquals(
            AndroidAutoConnectionSnapshot(true, AndroidAutoConnectionSource.NATIVE),
            AndroidAutoConnectionMonitor.queryConnectionState(app),
        )

        // Even if UiModeManager is in car mode, explicit provider NOT_CONNECTED is trusted
        uiModeManager.enableCarMode(0)
        provider.connectionState = AndroidAutoConnectionMonitor.CONNECTION_TYPE_NOT_CONNECTED
        assertEquals(
            AndroidAutoConnectionSnapshot(false, AndroidAutoConnectionSource.NONE),
            AndroidAutoConnectionMonitor.queryConnectionState(app),
        )
    }

    @Test
    fun monitor_reactsToCarConnectionUpdatedBroadcastAndDeduplicatesStates() {
        val provider = FakeCarConnectionProvider(AndroidAutoConnectionMonitor.CONNECTION_TYPE_NOT_CONNECTED)
        ShadowContentResolver.registerProviderInternal("androidx.car.app.connection", provider)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val observed = mutableListOf<AndroidAutoConnectionSnapshot>()
        val monitor = AndroidAutoConnectionMonitor(
            context = app,
            scope = scope,
            onStateChanged = { observed.add(it) },
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        try {
            monitor.start()
            assertEquals(
                listOf(AndroidAutoConnectionSnapshot(false, AndroidAutoConnectionSource.NONE)),
                observed,
            )

            // Same state broadcast does not emit duplicate callback
            app.sendBroadcast(Intent(AndroidAutoConnectionMonitor.ACTION_CAR_CONNECTION_UPDATED))
            ShadowLooper.idleMainLooper()
            assertEquals(1, observed.size)

            provider.connectionState = AndroidAutoConnectionMonitor.CONNECTION_TYPE_PROJECTION
            app.sendBroadcast(Intent(AndroidAutoConnectionMonitor.ACTION_CAR_CONNECTION_UPDATED))
            ShadowLooper.idleMainLooper()
            assertEquals(
                listOf(
                    AndroidAutoConnectionSnapshot(false, AndroidAutoConnectionSource.NONE),
                    AndroidAutoConnectionSnapshot(true, AndroidAutoConnectionSource.PROJECTION),
                ),
                observed,
            )
        } finally {
            monitor.stop()
            scope.cancel()
        }
    }

    @Test
    fun disconnectGraceWindow_swallowsBriefFlicker_andClearsAfter15Seconds() {
        DriveReplyService.setAndroidAutoTriggerEnabledForTest(true)

        DriveReplyService.onAndroidAutoConnectionChanged(
            AndroidAutoConnectionSnapshot(true, AndroidAutoConnectionSource.PROJECTION)
        )
        assertTrue(DriveReplyService.isAndroidAutoConnected.value)
        assertTrue(DriveReplyService.isDriving.value)

        // Brief disconnect followed by reconnect within 15s keeps driving active
        DriveReplyService.onAndroidAutoConnectionChanged(
            AndroidAutoConnectionSnapshot(false, AndroidAutoConnectionSource.NONE)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertTrue(DriveReplyService.isAndroidAutoConnected.value)
        assertTrue(DriveReplyService.isDriving.value)

        DriveReplyService.onAndroidAutoConnectionChanged(
            AndroidAutoConnectionSnapshot(true, AndroidAutoConnectionSource.PROJECTION)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16))
        assertTrue(DriveReplyService.isAndroidAutoConnected.value)
        assertTrue(DriveReplyService.isDriving.value)

        // Real disconnect clears state once 15s grace elapses
        DriveReplyService.onAndroidAutoConnectionChanged(
            AndroidAutoConnectionSnapshot(false, AndroidAutoConnectionSource.NONE)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16))
        assertFalse(DriveReplyService.isAndroidAutoConnected.value)
        assertFalse(DriveReplyService.isDriving.value)
    }

    @Test
    fun androidAutoSimulation_activatesAndClearsImmediately() {
        DriveReplyService.setAndroidAutoTriggerEnabledForTest(true)

        DriveReplyService.setAndroidAutoSimulation(true)
        assertTrue(DriveReplyService.isAndroidAutoSimulated.value)
        assertTrue(DriveReplyService.isAndroidAutoConnected.value)
        assertEquals(
            AndroidAutoConnectionSource.SIMULATED,
            DriveReplyService.androidAutoConnectionSource.value,
        )
        assertTrue(DriveReplyService.isDriving.value)

        DriveReplyService.setAndroidAutoSimulation(false)
        assertFalse(DriveReplyService.isAndroidAutoSimulated.value)
        assertFalse(DriveReplyService.isAndroidAutoConnected.value)
        assertFalse(DriveReplyService.isDriving.value)
    }

    @Test
    fun summaryNotifier_postsPrivateCountOnlyNotificationWithActivityDeepLink() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = AndroidAutoSummaryNotifier(app)

        assertFalse(notifier.postSummary(0))
        assertTrue(notifier.postSummary(3))

        val manager = app.getSystemService(NotificationManager::class.java)
        val shadowManager = Shadows.shadowOf(manager)
        val notifications = shadowManager.allNotifications
        assertEquals(1, notifications.size)

        val posted = notifications.first()
        assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
        assertNotNull(posted.publicVersion)
        assertEquals("Drive ended", posted.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(
            "3 auto-replies sent while on Android Auto",
            posted.extras.getString(Notification.EXTRA_TEXT),
        )
        val contentIntent = Shadows.shadowOf(posted.contentIntent).savedIntent
        assertTrue(contentIntent.getBooleanExtra(AndroidAutoSummaryNotifier.EXTRA_OPEN_ACTIVITY_LOG, false))
        assertNotNull(manager.getNotificationChannel(AndroidAutoSummaryNotifier.SUMMARY_CHANNEL_ID))
    }
}
