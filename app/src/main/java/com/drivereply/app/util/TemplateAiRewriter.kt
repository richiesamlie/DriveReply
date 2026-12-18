package com.drivereply.app.util

import android.content.Context
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.rewriting.Rewriter
import com.google.mlkit.genai.rewriting.RewriterOptions
import com.google.mlkit.genai.rewriting.Rewriting
import com.google.mlkit.genai.rewriting.RewritingRequest
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine

enum class AiRewriteTone {
    FRIENDLY,
    PROFESSIONAL,
    SHORTEN,
    REPHRASE,
}

sealed interface AiRewriteAvailability {
    data object Checking : AiRewriteAvailability
    data object Unavailable : AiRewriteAvailability
    data object Downloadable : AiRewriteAvailability
    data class Downloading(val progressPercent: Int? = null) : AiRewriteAvailability
    data object Available : AiRewriteAvailability
}

data class AiRewriteSuggestion(
    val text: String,
    val missingPlaceholders: List<String>,
)

object TemplatePlaceholderShield {
    private val PLACEHOLDER_REGEX = Regex(
        """\{(first_name|name|time|app|drive_duration)\}""",
        RegexOption.IGNORE_CASE,
    )
    private val SENTINEL_REGEX = Regex("""XVAR(\d+)X""", RegexOption.IGNORE_CASE)

    data class ShieldedText(
        val maskedText: String,
        val tokenMap: Map<String, String>,
    )

    data class RestoreResult(
        val restoredText: String,
        val missingPlaceholders: List<String>,
    )

    fun shield(raw: String): ShieldedText {
        val tokenMap = linkedMapOf<String, String>()
        val existingByPlaceholder = mutableMapOf<String, String>()
        val masked = PLACEHOLDER_REGEX.replace(raw) { match ->
            val original = match.value
            val normalizedKey = original.lowercase(Locale.ROOT)
            val existingToken = existingByPlaceholder[normalizedKey]
            if (existingToken != null) {
                existingToken
            } else {
                val token = "XVAR${tokenMap.size}X"
                tokenMap[token] = original
                existingByPlaceholder[normalizedKey] = token
                token
            }
        }
        return ShieldedText(maskedText = masked, tokenMap = tokenMap)
    }

    fun restore(rewritten: String, shielded: ShieldedText): RestoreResult {
        if (shielded.tokenMap.isEmpty()) {
            return RestoreResult(restoredText = rewritten, missingPlaceholders = emptyList())
        }
        val restoredTokens = mutableSetOf<String>()
        val restored = SENTINEL_REGEX.replace(rewritten) { match ->
            val normalizedToken = "XVAR${match.groupValues[1]}X"
            val original = shielded.tokenMap[normalizedToken]
            if (original != null) {
                restoredTokens.add(normalizedToken)
                original
            } else {
                match.value
            }
        }
        val missing = shielded.tokenMap.entries
            .filter { (token, _) -> token !in restoredTokens }
            .map { (_, original) -> original }
        return RestoreResult(restoredText = restored, missingPlaceholders = missing)
    }
}

interface TemplateAiRewriter {
    suspend fun checkAvailability(): AiRewriteAvailability
    suspend fun downloadModel(onProgress: (Int?) -> Unit): Boolean
    suspend fun rewrite(text: String, tone: AiRewriteTone): Result<List<AiRewriteSuggestion>>
    fun close()
}

class MlKitTemplateAiRewriter(
    private val context: Context,
) : TemplateAiRewriter {

    companion object {
        private const val TAG = "TemplateAiRewriter"
        private const val MAX_SUGGESTIONS = 3
        private val DIRECT_EXECUTOR = Executor { command -> command.run() }
    }

    override suspend fun checkAvailability(): AiRewriteAvailability {
        var client: Rewriter? = null
        return try {
            client = createClient(AiRewriteTone.REPHRASE)
            when (client.checkFeatureStatus().awaitResult()) {
                FeatureStatus.AVAILABLE -> AiRewriteAvailability.Available
                FeatureStatus.DOWNLOADABLE -> AiRewriteAvailability.Downloadable
                FeatureStatus.DOWNLOADING -> AiRewriteAvailability.Downloading(null)
                else -> AiRewriteAvailability.Unavailable
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            DebugEventLogger.w(TAG, "Gemini Nano availability check failed; treating as unavailable", t)
            AiRewriteAvailability.Unavailable
        } finally {
            safeClose(client)
        }
    }

    override suspend fun downloadModel(onProgress: (Int?) -> Unit): Boolean {
        var client: Rewriter? = null
        return try {
            client = createClient(AiRewriteTone.REPHRASE)
            var totalBytes = 0L
            val callback = object : DownloadCallback {
                override fun onDownloadStarted(bytesToDownload: Long) {
                    totalBytes = bytesToDownload
                    onProgress(0)
                }

                override fun onDownloadProgress(totalBytesDownloaded: Long) {
                    val percent = if (totalBytes > 0L) {
                        ((totalBytesDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                    } else {
                        null
                    }
                    onProgress(percent)
                }

                override fun onDownloadCompleted() {
                    onProgress(100)
                }

                override fun onDownloadFailed(e: GenAiException) {
                    DebugEventLogger.w(TAG, "Gemini Nano model download failed code=${e.errorCode}", e)
                }
            }
            client.downloadFeature(callback).awaitResult()
            client.checkFeatureStatus().awaitResult() == FeatureStatus.AVAILABLE
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            DebugEventLogger.w(TAG, "Gemini Nano model download threw exception", t)
            false
        } finally {
            safeClose(client)
        }
    }

    override suspend fun rewrite(text: String, tone: AiRewriteTone): Result<List<AiRewriteSuggestion>> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())

        val shielded = TemplatePlaceholderShield.shield(trimmed)
        var client: Rewriter? = null
        return try {
            client = createClient(tone)
            val request = RewritingRequest.builder(shielded.maskedText).build()
            val result = client.runInference(request).awaitResult()
            val suggestions = result.results
                .asSequence()
                .mapNotNull { it.text.trim().takeIf { candidate -> candidate.isNotEmpty() } }
                .map { candidate ->
                    val restored = TemplatePlaceholderShield.restore(candidate, shielded)
                    AiRewriteSuggestion(
                        text = restored.restoredText.trim(),
                        missingPlaceholders = restored.missingPlaceholders,
                    )
                }
                .filter { it.text.isNotEmpty() && !it.text.equals(trimmed, ignoreCase = false) }
                .distinctBy { it.text }
                .take(MAX_SUGGESTIONS)
                .toList()
            Result.success(suggestions)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            DebugEventLogger.w(TAG, "Gemini Nano rewrite failed tone=$tone", t)
            Result.failure(t)
        } finally {
            safeClose(client)
        }
    }

    override fun close() = Unit

    private fun createClient(tone: AiRewriteTone): Rewriter {
        val outputType = when (tone) {
            AiRewriteTone.FRIENDLY -> RewriterOptions.OutputType.FRIENDLY
            AiRewriteTone.PROFESSIONAL -> RewriterOptions.OutputType.PROFESSIONAL
            AiRewriteTone.SHORTEN -> RewriterOptions.OutputType.SHORTEN
            AiRewriteTone.REPHRASE -> RewriterOptions.OutputType.REPHRASE
        }
        val options = RewriterOptions.builder(context.applicationContext)
            .setOutputType(outputType)
            .setLanguage(RewriterOptions.Language.ENGLISH)
            .build()
        return Rewriting.getClient(options)
    }

    private fun safeClose(client: Rewriter?) {
        if (client == null) return
        try {
            client.close()
        } catch (_: Throwable) {
            // Ignore close cleanup errors.
        }
    }

    private suspend fun <T> ListenableFuture<T>.awaitResult(): T =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel(false) }
            addListener(
                {
                    try {
                        continuation.resume(get())
                    } catch (e: ExecutionException) {
                        continuation.resumeWithException(e.cause ?: e)
                    } catch (t: Throwable) {
                        continuation.resumeWithException(t)
                    }
                },
                DIRECT_EXECUTOR,
            )
        }
}
