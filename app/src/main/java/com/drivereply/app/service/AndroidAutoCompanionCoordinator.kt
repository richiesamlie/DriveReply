package com.drivereply.app.service

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import com.drivereply.app.R
import com.drivereply.app.data.AndroidAutoCueMode
import com.drivereply.app.util.DebugEventLogger

enum class CueSuppressionReason {
    MODE_OFF,
    IN_CALL,
    TOTAL_SILENCE_DND,
    THROTTLED,
}

data class AndroidAutoCueConfig(
    val cueMode: AndroidAutoCueMode = AndroidAutoCueMode.OFF,
    val announceSenderName: Boolean = false,
    val tripSummaryEnabled: Boolean = false,
)

class AndroidAutoCompanionCoordinator(
    private val context: Context,
    private val audioPlayer: AudioCuePlayback,
    private val summaryPoster: SummaryNotificationPoster,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val audioModeProvider: () -> Int = { defaultAudioMode(context) },
    private val interruptionFilterProvider: () -> Int = { defaultInterruptionFilter(context) },
) {
    companion object {
        private const val TAG = "AndroidAutoCompanion"
        internal const val REPLY_CUE_THROTTLE_MS = 6_000L
        private const val MAX_SPOKEN_CONTACT_LENGTH = 40

        private fun defaultAudioMode(context: Context): Int = try {
            context.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
        } catch (_: Exception) {
            AudioManager.MODE_NORMAL
        }

        private fun defaultInterruptionFilter(context: Context): Int = try {
            context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
                ?: NotificationManager.INTERRUPTION_FILTER_ALL
        } catch (_: Exception) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
    }

    private var config = AndroidAutoCueConfig()
    private var isSessionActive = false
    private var sessionReplyCount = 0
    private var lastReplyCuePlayedAtMs = 0L

    @Synchronized
    fun updateConfig(next: AndroidAutoCueConfig) {
        config = next
    }

    @Synchronized
    fun onRuntimeStateChanged(isAndroidAutoConnected: Boolean, isDriving: Boolean) {
        val nextActive = isAndroidAutoConnected && isDriving
        if (!isSessionActive && nextActive) {
            isSessionActive = true
            sessionReplyCount = 0
            lastReplyCuePlayedAtMs = 0L
            DebugEventLogger.log(TAG, "Android Auto companion session started (mode=${config.cueMode})")
            dispatchSessionStartCueLocked()
        } else if (isSessionActive && !nextActive) {
            isSessionActive = false
            val replyCount = sessionReplyCount
            sessionReplyCount = 0
            lastReplyCuePlayedAtMs = 0L
            DebugEventLogger.log(
                TAG,
                "Android Auto companion session ended (replies=$replyCount, summaryEnabled=${config.tripSummaryEnabled})",
            )
            if (config.tripSummaryEnabled && replyCount > 0) {
                val posted = summaryPoster.postSummary(replyCount)
                if (posted) {
                    DebugEventLogger.log(TAG, "Posted AA end-of-drive summary (replies=$replyCount)")
                }
            }
        }
    }

    @Synchronized
    fun onAutoReplySent(contactName: String) {
        if (!isSessionActive) return
        sessionReplyCount += 1

        val now = nowMsProvider()
        val suppression = evaluateSuppressionLocked(now = now, applyThrottle = true)
        if (suppression != null) {
            DebugEventLogger.log(
                TAG,
                "Suppressed AA reply cue reason=$suppression sessionReplies=$sessionReplyCount",
            )
            return
        }

        lastReplyCuePlayedAtMs = now
        when (config.cueMode) {
            AndroidAutoCueMode.OFF -> Unit
            AndroidAutoCueMode.CHIME -> audioPlayer.playChime(AndroidAutoCueEvent.AUTO_REPLY_SENT)
            AndroidAutoCueMode.VOICE -> {
                val spokenText = buildReplyVoicePrompt(
                    contactName = contactName,
                    announceSenderName = config.announceSenderName,
                )
                audioPlayer.speak(spokenText)
            }
        }
    }

    @Synchronized
    fun playTestCue(mode: AndroidAutoCueMode, announceSenderName: Boolean): CueSuppressionReason? {
        if (mode == AndroidAutoCueMode.OFF) return CueSuppressionReason.MODE_OFF
        if (isInActiveCall()) {
            DebugEventLogger.log(TAG, "Suppressed AA preview cue reason=${CueSuppressionReason.IN_CALL}")
            return CueSuppressionReason.IN_CALL
        }
        when (mode) {
            AndroidAutoCueMode.OFF -> Unit
            AndroidAutoCueMode.CHIME -> audioPlayer.playChime(AndroidAutoCueEvent.SESSION_STARTED)
            AndroidAutoCueMode.VOICE -> {
                val sampleName = context.getString(R.string.aa_cue_preview_sample_contact)
                val prompt = buildReplyVoicePrompt(
                    contactName = sampleName,
                    announceSenderName = announceSenderName,
                )
                audioPlayer.speak(prompt)
            }
        }
        return null
    }

    @Synchronized
    fun onServiceStopped() {
        onRuntimeStateChanged(isAndroidAutoConnected = false, isDriving = false)
        audioPlayer.release()
    }

    @Synchronized
    internal fun resetForTest() {
        config = AndroidAutoCueConfig()
        isSessionActive = false
        sessionReplyCount = 0
        lastReplyCuePlayedAtMs = 0L
    }

    private fun dispatchSessionStartCueLocked() {
        val suppression = evaluateSuppressionLocked(now = nowMsProvider(), applyThrottle = false)
        if (suppression != null) {
            DebugEventLogger.log(TAG, "Suppressed AA start cue reason=$suppression")
            return
        }
        when (config.cueMode) {
            AndroidAutoCueMode.OFF -> Unit
            AndroidAutoCueMode.CHIME -> audioPlayer.playChime(AndroidAutoCueEvent.SESSION_STARTED)
            AndroidAutoCueMode.VOICE ->
                audioPlayer.speak(context.getString(R.string.aa_cue_voice_session_started))
        }
    }

    private fun evaluateSuppressionLocked(now: Long, applyThrottle: Boolean): CueSuppressionReason? {
        if (config.cueMode == AndroidAutoCueMode.OFF) {
            return CueSuppressionReason.MODE_OFF
        }
        if (isInActiveCall()) {
            return CueSuppressionReason.IN_CALL
        }
        if (interruptionFilterProvider() == NotificationManager.INTERRUPTION_FILTER_NONE) {
            return CueSuppressionReason.TOTAL_SILENCE_DND
        }
        if (applyThrottle &&
            lastReplyCuePlayedAtMs > 0L &&
            (now - lastReplyCuePlayedAtMs) < REPLY_CUE_THROTTLE_MS
        ) {
            return CueSuppressionReason.THROTTLED
        }
        return null
    }

    private fun isInActiveCall(): Boolean {
        val mode = audioModeProvider()
        if (mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
        ) {
            return true
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            mode == AudioManager.MODE_CALL_SCREENING
    }

    private fun buildReplyVoicePrompt(contactName: String, announceSenderName: Boolean): String {
        if (!announceSenderName) {
            return context.getString(R.string.aa_cue_voice_reply_generic)
        }
        val sanitized = sanitizeContactForSpeech(contactName)
        return if (sanitized.isNotEmpty()) {
            context.getString(R.string.aa_cue_voice_reply_named, sanitized)
        } else {
            context.getString(R.string.aa_cue_voice_reply_generic)
        }
    }

    private fun sanitizeContactForSpeech(raw: String): String {
        val cleaned = buildString {
            for (ch in raw) {
                if (ch.isISOControl()) append(' ') else append(ch)
            }
        }
            .trim()
            .replace(Regex("""\s+"""), " ")
        return if (cleaned.length > MAX_SPOKEN_CONTACT_LENGTH) {
            cleaned.take(MAX_SPOKEN_CONTACT_LENGTH).trimEnd()
        } else {
            cleaned
        }
    }
}
