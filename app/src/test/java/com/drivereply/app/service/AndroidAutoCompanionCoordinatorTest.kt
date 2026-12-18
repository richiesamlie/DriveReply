package com.drivereply.app.service

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import com.drivereply.app.data.AndroidAutoCueMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidAutoCompanionCoordinatorTest {

    private lateinit var context: Context
    private lateinit var audioPlayer: FakeAudioCuePlayback
    private lateinit var summaryPoster: FakeSummaryPoster
    private var nowMs = 1_000_000L
    private var audioMode = AudioManager.MODE_NORMAL
    private var interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL
    private lateinit var coordinator: AndroidAutoCompanionCoordinator

    private class FakeAudioCuePlayback : AudioCuePlayback {
        val chimes = mutableListOf<AndroidAutoCueEvent>()
        val speeches = mutableListOf<String>()
        var releasedCount = 0

        override fun playChime(event: AndroidAutoCueEvent) {
            chimes.add(event)
        }

        override fun speak(text: String) {
            speeches.add(text)
        }

        override fun release() {
            releasedCount += 1
        }
    }

    private class FakeSummaryPoster : SummaryNotificationPoster {
        val postedCounts = mutableListOf<Int>()
        override fun postSummary(replyCount: Int): Boolean {
            postedCounts.add(replyCount)
            return true
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        audioPlayer = FakeAudioCuePlayback()
        summaryPoster = FakeSummaryPoster()
        nowMs = 1_000_000L
        audioMode = AudioManager.MODE_NORMAL
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL
        coordinator = AndroidAutoCompanionCoordinator(
            context = context,
            audioPlayer = audioPlayer,
            summaryPoster = summaryPoster,
            nowMsProvider = { nowMs },
            audioModeProvider = { audioMode },
            interruptionFilterProvider = { interruptionFilter },
        )
    }

    @Test
    fun drivingWithoutAndroidAuto_neverTriggersCuesOrTripSummary() {
        coordinator.updateConfig(
            AndroidAutoCueConfig(
                cueMode = AndroidAutoCueMode.VOICE,
                announceSenderName = true,
                tripSummaryEnabled = true,
            )
        )

        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = false, isDriving = true)
        coordinator.onAutoReplySent("Alice")
        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = false, isDriving = false)

        assertTrue(audioPlayer.chimes.isEmpty())
        assertTrue(audioPlayer.speeches.isEmpty())
        assertTrue(summaryPoster.postedCounts.isEmpty())
    }

    @Test
    fun chimeSessionLifecycle_playsStartAndReplyChimes_andPostsSummaryOnlyWhenRepliesSent() {
        coordinator.updateConfig(
            AndroidAutoCueConfig(
                cueMode = AndroidAutoCueMode.CHIME,
                announceSenderName = false,
                tripSummaryEnabled = true,
            )
        )

        // Zero-reply session does not post summary
        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = true, isDriving = true)
        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = false, isDriving = true)
        assertEquals(listOf(AndroidAutoCueEvent.SESSION_STARTED), audioPlayer.chimes)
        assertTrue(summaryPoster.postedCounts.isEmpty())

        // Session with replies posts exact count
        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = true, isDriving = true)
        coordinator.onAutoReplySent("Alice")
        nowMs += AndroidAutoCompanionCoordinator.REPLY_CUE_THROTTLE_MS
        coordinator.onAutoReplySent("Bob")
        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = false, isDriving = false)

        assertEquals(
            listOf(
                AndroidAutoCueEvent.SESSION_STARTED,
                AndroidAutoCueEvent.SESSION_STARTED,
                AndroidAutoCueEvent.AUTO_REPLY_SENT,
                AndroidAutoCueEvent.AUTO_REPLY_SENT,
            ),
            audioPlayer.chimes,
        )
        assertEquals(listOf(2), summaryPoster.postedCounts)
    }

    @Test
    fun voiceMode_respectsAnnounceSenderPrivacySetting_andSanitizesNames() {
        coordinator.updateConfig(
            AndroidAutoCueConfig(
                cueMode = AndroidAutoCueMode.VOICE,
                announceSenderName = false,
                tripSummaryEnabled = false,
            )
        )

        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = true, isDriving = true)
        coordinator.onAutoReplySent("Alice")

        assertEquals(listOf("DriveReply active", "Auto-reply sent"), audioPlayer.speeches)

        coordinator.updateConfig(
            AndroidAutoCueConfig(
                cueMode = AndroidAutoCueMode.VOICE,
                announceSenderName = true,
                tripSummaryEnabled = false,
            )
        )
        nowMs += AndroidAutoCompanionCoordinator.REPLY_CUE_THROTTLE_MS
        coordinator.onAutoReplySent("  Alex\n\tSmith  ")
        nowMs += AndroidAutoCompanionCoordinator.REPLY_CUE_THROTTLE_MS
        coordinator.onAutoReplySent("   ")

        assertEquals(
            listOf(
                "DriveReply active",
                "Auto-reply sent",
                "Auto-replied to Alex Smith",
                "Auto-reply sent",
            ),
            audioPlayer.speeches,
        )
    }

    @Test
    fun callAndTotalSilenceDnd_suppressCues_whilePriorityDndAllowsCues() {
        coordinator.updateConfig(
            AndroidAutoCueConfig(
                cueMode = AndroidAutoCueMode.CHIME,
                announceSenderName = false,
                tripSummaryEnabled = true,
            )
        )

        // Priority DND (typical Android Driving mode) is allowed
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY
        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = true, isDriving = true)
        assertEquals(1, audioPlayer.chimes.size)

        // Active phone / VoIP call suppresses reply cue
        audioMode = AudioManager.MODE_IN_COMMUNICATION
        coordinator.onAutoReplySent("Alice")
        assertEquals(1, audioPlayer.chimes.size)

        // Total Silence DND suppresses reply cue
        audioMode = AudioManager.MODE_NORMAL
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_NONE
        nowMs += AndroidAutoCompanionCoordinator.REPLY_CUE_THROTTLE_MS
        coordinator.onAutoReplySent("Bob")
        assertEquals(1, audioPlayer.chimes.size)

        // Suppressed replies still count toward end-of-drive summary
        coordinator.onServiceStopped()
        assertEquals(listOf(2), summaryPoster.postedCounts)
        assertEquals(1, audioPlayer.releasedCount)
    }

    @Test
    fun burstRepliesWithinThrottleWindow_playOnce_butCountAllRepliesInSummary() {
        coordinator.updateConfig(
            AndroidAutoCueConfig(
                cueMode = AndroidAutoCueMode.CHIME,
                announceSenderName = false,
                tripSummaryEnabled = true,
            )
        )

        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = true, isDriving = true)
        coordinator.onAutoReplySent("Alice")
        nowMs += 2_000L
        coordinator.onAutoReplySent("Bob")
        nowMs += 2_000L
        coordinator.onAutoReplySent("Charlie")
        nowMs += 2_500L // > 6s since first reply
        coordinator.onAutoReplySent("Dana")
        coordinator.onRuntimeStateChanged(isAndroidAutoConnected = false, isDriving = false)

        assertEquals(
            listOf(
                AndroidAutoCueEvent.SESSION_STARTED,
                AndroidAutoCueEvent.AUTO_REPLY_SENT,
                AndroidAutoCueEvent.AUTO_REPLY_SENT,
            ),
            audioPlayer.chimes,
        )
        assertEquals(listOf(4), summaryPoster.postedCounts)
    }

    @Test
    fun playTestCue_previewsMode_andRespectsActiveCalls() {
        assertEquals(
            CueSuppressionReason.MODE_OFF,
            coordinator.playTestCue(AndroidAutoCueMode.OFF, announceSenderName = false),
        )

        assertNull(coordinator.playTestCue(AndroidAutoCueMode.CHIME, announceSenderName = false))
        assertEquals(listOf(AndroidAutoCueEvent.SESSION_STARTED), audioPlayer.chimes)

        assertNull(coordinator.playTestCue(AndroidAutoCueMode.VOICE, announceSenderName = true))
        assertEquals(listOf("Auto-replied to Alex"), audioPlayer.speeches)

        audioMode = AudioManager.MODE_IN_CALL
        assertEquals(
            CueSuppressionReason.IN_CALL,
            coordinator.playTestCue(AndroidAutoCueMode.VOICE, announceSenderName = false),
        )
        assertEquals(1, audioPlayer.speeches.size)
    }

    @Test
    fun chimePcmGenerator_generatesNonEmptyBoundedSamples() {
        val startPcm = ChimePcmGenerator.generatePcm(AndroidAutoCueEvent.SESSION_STARTED)
        val replyPcm = ChimePcmGenerator.generatePcm(AndroidAutoCueEvent.AUTO_REPLY_SENT)

        assertTrue(startPcm.isNotEmpty())
        assertTrue(replyPcm.isNotEmpty())
        assertTrue(startPcm.size > replyPcm.size)
        assertTrue(startPcm.any { it != 0.toShort() })
        assertTrue(replyPcm.any { it != 0.toShort() })
    }
}
