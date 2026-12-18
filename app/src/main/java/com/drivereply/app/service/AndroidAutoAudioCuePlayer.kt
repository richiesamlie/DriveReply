package com.drivereply.app.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.drivereply.app.util.DebugEventLogger
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AndroidAutoCueEvent {
    SESSION_STARTED,
    AUTO_REPLY_SENT,
}

interface AudioCuePlayback {
    fun playChime(event: AndroidAutoCueEvent)
    fun speak(text: String)
    fun release()
}

object ChimePcmGenerator {
    private const val FADE_MS = 15

    fun generatePcm(event: AndroidAutoCueEvent, sampleRateHz: Int = 24_000): ShortArray {
        return when (event) {
            AndroidAutoCueEvent.SESSION_STARTED -> {
                val first = toneSamples(
                    frequencyHz = 523.25,
                    durationMs = 90,
                    sampleRateHz = sampleRateHz,
                    amplitudeRatio = 0.35,
                )
                val gap = ShortArray((sampleRateHz * 25) / 1_000)
                val second = toneSamples(
                    frequencyHz = 659.25,
                    durationMs = 130,
                    sampleRateHz = sampleRateHz,
                    amplitudeRatio = 0.35,
                )
                first + gap + second
            }
            AndroidAutoCueEvent.AUTO_REPLY_SENT -> {
                toneSamples(
                    frequencyHz = 659.25,
                    durationMs = 110,
                    sampleRateHz = sampleRateHz,
                    amplitudeRatio = 0.30,
                )
            }
        }
    }

    private fun toneSamples(
        frequencyHz: Double,
        durationMs: Int,
        sampleRateHz: Int,
        amplitudeRatio: Double,
    ): ShortArray {
        val sampleCount = (sampleRateHz * durationMs) / 1_000
        if (sampleCount <= 0) return ShortArray(0)
        val fadeSamples = minOf((sampleRateHz * FADE_MS) / 1_000, sampleCount / 2)
        val peak = Short.MAX_VALUE * amplitudeRatio
        return ShortArray(sampleCount) { idx ->
            val envelope = when {
                fadeSamples > 0 && idx < fadeSamples -> idx.toDouble() / fadeSamples
                fadeSamples > 0 && idx >= sampleCount - fadeSamples ->
                    (sampleCount - 1 - idx).toDouble() / fadeSamples
                else -> 1.0
            }.coerceIn(0.0, 1.0)
            val angle = 2.0 * PI * frequencyHz * idx / sampleRateHz
            (sin(angle) * peak * envelope)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }
}

class AndroidAutoAudioCuePlayer(
    private val context: Context,
    private val scope: CoroutineScope,
) : AudioCuePlayback {
    companion object {
        private const val TAG = "AndroidAutoAudioCue"
        private const val SAMPLE_RATE_HZ = 24_000
        private const val PENDING_SPEECH_MAX_AGE_MS = 5_000L
        private const val TTS_FOCUS_SAFETY_TIMEOUT_MS = 10_000L
    }

    private val audioManager: AudioManager? by lazy {
        context.getSystemService(AudioManager::class.java)
    }

    private val chimeAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }

    private val speechAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private val lock = Any()
    private var chimeJob: Job? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false
    private var pendingUtterance: Pair<String, Long>? = null
    private var activeTtsFocusRequest: AudioFocusRequest? = null
    private var activeTtsUtteranceId: String? = null
    private var ttsFocusTimeoutJob: Job? = null

    override fun playChime(event: AndroidAutoCueEvent) {
        val manager = audioManager ?: return
        synchronized(lock) {
            chimeJob?.cancel()
        }

        val job = scope.launch(Dispatchers.Default) {
            val pcm = ChimePcmGenerator.generatePcm(event, SAMPLE_RATE_HZ)
            if (pcm.isEmpty()) return@launch
            val focusRequest = buildDuckingFocusRequest(chimeAttributes)
            var focusGranted = false
            var audioTrack: AudioTrack? = null
            try {
                focusGranted = manager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                if (!focusGranted) {
                    DebugEventLogger.log(TAG, "Audio focus denied for chime event=$event")
                    return@launch
                }
                val bufferBytes = pcm.size * 2
                val track = AudioTrack.Builder()
                    .setAudioAttributes(chimeAttributes)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE_HZ)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                audioTrack = track
                val written = track.write(pcm, 0, pcm.size)
                if (written > 0) {
                    track.play()
                    val durationMs = (pcm.size * 1_000L) / SAMPLE_RATE_HZ
                    delay(durationMs + 60L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugEventLogger.w(TAG, "Failed to play Android Auto chime", e)
            } finally {
                try {
                    audioTrack?.stop()
                } catch (_: Exception) {
                    // Ignore stop failures on unplayed tracks.
                }
                try {
                    audioTrack?.release()
                } catch (_: Exception) {
                    // Ignore release failures.
                }
                if (focusGranted) {
                    try {
                        manager.abandonAudioFocusRequest(focusRequest)
                    } catch (_: Exception) {
                        // Ignore focus abandon errors.
                    }
                }
            }
        }
        synchronized(lock) {
            chimeJob = job
        }
    }

    override fun speak(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        synchronized(lock) {
            val existingTts = tts
            if (existingTts != null && ttsReady) {
                speakWithReadyTtsLocked(existingTts, trimmed)
                return
            }
            pendingUtterance = trimmed to System.currentTimeMillis()
            if (ttsInitializing) return
            ttsInitializing = true
        }

        try {
            val instance = TextToSpeech(context.applicationContext) { status ->
                onTtsInitialized(status)
            }
            synchronized(lock) {
                tts = instance
            }
        } catch (e: Exception) {
            DebugEventLogger.w(TAG, "Failed to initialize TextToSpeech for Android Auto cue", e)
            synchronized(lock) {
                ttsInitializing = false
                ttsReady = false
                pendingUtterance = null
            }
        }
    }

    private fun onTtsInitialized(status: Int) {
        var readyTts: TextToSpeech? = null
        var utteranceToSpeak: String? = null
        synchronized(lock) {
            ttsInitializing = false
            val instance = tts
            if (status == TextToSpeech.SUCCESS && instance != null) {
                try {
                    instance.setAudioAttributes(speechAttributes)
                    val localeResult = instance.setLanguage(Locale.getDefault())
                    if (localeResult == TextToSpeech.LANG_MISSING_DATA ||
                        localeResult == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        instance.setLanguage(Locale.US)
                    }
                    instance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}

                        override fun onDone(utteranceId: String?) {
                            abandonTtsFocus(utteranceId)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            abandonTtsFocus(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            abandonTtsFocus(utteranceId)
                        }
                    })
                    ttsReady = true
                    readyTts = instance
                    val pending = pendingUtterance
                    pendingUtterance = null
                    if (pending != null && (System.currentTimeMillis() - pending.second) <= PENDING_SPEECH_MAX_AGE_MS) {
                        utteranceToSpeak = pending.first
                    }
                } catch (e: Exception) {
                    DebugEventLogger.w(TAG, "Failed to configure TextToSpeech", e)
                    ttsReady = false
                    pendingUtterance = null
                }
            } else {
                ttsReady = false
                pendingUtterance = null
                DebugEventLogger.w(TAG, "TextToSpeech init failed status=$status")
            }
        }
        val activeTts = readyTts
        val text = utteranceToSpeak
        if (activeTts != null && text != null) {
            synchronized(lock) {
                if (ttsReady && tts === activeTts) {
                    speakWithReadyTtsLocked(activeTts, text)
                }
            }
        }
    }

    private fun speakWithReadyTtsLocked(engine: TextToSpeech, text: String) {
        val manager = audioManager ?: return
        val focusRequest = activeTtsFocusRequest ?: buildDuckingFocusRequest(speechAttributes).also { req ->
            val granted = try {
                manager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } catch (e: Exception) {
                DebugEventLogger.w(TAG, "Audio focus request failed for TTS cue", e)
                false
            }
            if (!granted) {
                DebugEventLogger.log(TAG, "Audio focus denied for TTS cue")
                return
            }
            activeTtsFocusRequest = req
        }

        val utteranceId = UUID.randomUUID().toString()
        activeTtsUtteranceId = utteranceId
        ttsFocusTimeoutJob?.cancel()
        ttsFocusTimeoutJob = scope.launch {
            delay(TTS_FOCUS_SAFETY_TIMEOUT_MS)
            abandonTtsFocus(utteranceId)
        }

        try {
            engine.setAudioAttributes(speechAttributes)
            val result = engine.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                DebugEventLogger.w(TAG, "TextToSpeech.speak failed result=$result")
                abandonTtsFocus(utteranceId)
            }
        } catch (e: Exception) {
            DebugEventLogger.w(TAG, "TextToSpeech.speak threw exception", e)
            abandonTtsFocus(utteranceId)
            try {
                manager.abandonAudioFocusRequest(focusRequest)
            } catch (_: Exception) {
                // Ignore cleanup failure.
            }
        }
    }

    private fun abandonTtsFocus(utteranceId: String?) {
        val manager = audioManager
        val focusToAbandon = synchronized(lock) {
            if (utteranceId != null && activeTtsUtteranceId != null && utteranceId != activeTtsUtteranceId) {
                return
            }
            ttsFocusTimeoutJob?.cancel()
            ttsFocusTimeoutJob = null
            activeTtsUtteranceId = null
            activeTtsFocusRequest.also { activeTtsFocusRequest = null }
        }
        if (focusToAbandon != null && manager != null) {
            try {
                manager.abandonAudioFocusRequest(focusToAbandon)
            } catch (_: Exception) {
                // Ignore focus abandon errors.
            }
        }
    }

    private fun buildDuckingFocusRequest(attributes: AudioAttributes): AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()

    override fun release() {
        val manager = audioManager
        val (job, timeoutJob, ttsInstance, focusRequest) = synchronized(lock) {
            val prevChime = chimeJob.also { chimeJob = null }
            val prevTimeout = ttsFocusTimeoutJob.also { ttsFocusTimeoutJob = null }
            val prevTts = tts.also {
                tts = null
                ttsReady = false
                ttsInitializing = false
                pendingUtterance = null
            }
            activeTtsUtteranceId = null
            val prevFocus = activeTtsFocusRequest.also { activeTtsFocusRequest = null }
            ReleaseHandles(prevChime, prevTimeout, prevTts, prevFocus)
        }
        job?.cancel()
        timeoutJob?.cancel()
        if (focusRequest != null && manager != null) {
            try {
                manager.abandonAudioFocusRequest(focusRequest)
            } catch (_: Exception) {
                // Ignore cleanup errors.
            }
        }
        if (ttsInstance != null) {
            try {
                ttsInstance.stop()
                ttsInstance.shutdown()
            } catch (_: Exception) {
                // Ignore TTS shutdown errors.
            }
        }
    }

    private data class ReleaseHandles(
        val chimeJob: Job?,
        val timeoutJob: Job?,
        val tts: TextToSpeech?,
        val focusRequest: AudioFocusRequest?,
    )
}
