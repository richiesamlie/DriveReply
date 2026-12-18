package com.drivereply.app.service

import com.drivereply.app.data.ContextPersonalizationConfig
import com.drivereply.app.data.IncomingMessageIntent
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class TemplateVariable(val token: String) {
    FIRST_NAME("{first_name}"),
    NAME("{name}"),
    TIME("{time}"),
    APP("{app}"),
    DRIVE_DURATION("{drive_duration}"),
}

data class ReplyPersonalizationContext(
    val contactName: String,
    val incomingMessageText: String?,
    val packageName: String,
    val isGroupConversation: Boolean,
    val now: LocalDateTime,
    val nowMs: Long,
    val drivingStartedAtMs: Long,
    val use24HourFormat: Boolean = false,
    val appLabelOverride: String? = null,
)

data class PersonalizedReplyResult(
    val finalMessage: String,
    val detectedIntent: IncomingMessageIntent,
    val intentSuffixApplied: Boolean,
    val variablesResolved: Boolean,
)

object ReplyContextPersonalizer {

    private val PLACEHOLDER_REGEX = Regex(
        """\{(first_name|name|time|app|drive_duration)\}""",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_EMPTY_NAME_REGEX = Regex(
        """(^|\n)[ \t]*\{(?:first_name|name)\}[ \t]*[,:\-\u2013\u2014]?[ \t]*""",
        RegexOption.IGNORE_CASE,
    )
    private val NAME_TOKEN_REGEX = Regex(
        """\{(?:first_name|name)\}""",
        RegexOption.IGNORE_CASE,
    )
    private val SPACE_BEFORE_PUNCT_REGEX = Regex("""[ \t]+([,!?.])""")
    private val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")

    private val URGENT_REGEX = Regex(
        """\b(urgent|emergency|asap|right now|immediately|important|911|sos|call me|please call|pick up|answer your phone|darurat|penting|segera|cepat|cepet|tolong banget|telepon|telpon|tlp|angkat telepon)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val ETA_LOCATION_REGEX = Regex(
        """\b(where are you|where r u|where you at|eta|on your way|on the way|otw|how far|almost here|almost there|when will you arrive|when are you getting here|how long until|how long till|what time will you|di mana|dimana|dmn|sampai mana|sampe mana|kapan sampai|kapan sampe|sudah di jalan|udah di jalan|berapa lama lagi)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val QUESTION_WORD_REGEX = Regex(
        """^\s*(can you|could you|would you|will you|are you|do you|did you|have you|what|when|why|how|who|which|apakah|apa kamu|bisa|boleh|gimana|bagaimana|kapan|kenapa|siapa|mana)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val URGENT_COVERAGE_REGEX = Regex(
        """\b(urgent|call me|give me a call|ring me|darurat|telepon|telpon)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val ETA_COVERAGE_REGEX = Regex(
        """\b(eta|arrival|arrive|on my way|on the way|how far|sampai|tiba)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val QUESTION_COVERAGE_REGEX = Regex(
        """\b(answer|your question|check your message|pertanyaan)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val TIME_FORMATTER_12H = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val TIME_FORMATTER_24H = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun personalize(
        templateBody: String,
        context: ReplyPersonalizationContext,
        config: ContextPersonalizationConfig,
    ): PersonalizedReplyResult {
        val baseResolution = resolveVariablesWithMeta(templateBody, context)
        var finalText = baseResolution.text
        var anyVariablesResolved = baseResolution.replacedAny
        var detectedIntent = IncomingMessageIntent.GENERAL
        var suffixApplied = false

        if (config.enabled && !context.isGroupConversation) {
            detectedIntent = classifyIntent(context.incomingMessageText)
            val rawSuffix = config.suffixFor(detectedIntent)
            if (rawSuffix != null) {
                val suffixResolution = resolveVariablesWithMeta(rawSuffix, context)
                val resolvedSuffix = suffixResolution.text.trim()
                if (resolvedSuffix.isNotEmpty() &&
                    !alreadyCoversIntent(finalText, detectedIntent, resolvedSuffix)
                ) {
                    finalText = if (finalText.isBlank()) {
                        resolvedSuffix
                    } else {
                        "${finalText.trimEnd()} $resolvedSuffix"
                    }
                    suffixApplied = true
                    anyVariablesResolved = anyVariablesResolved || suffixResolution.replacedAny
                }
            }
        }

        val safeOutput = finalText.trim().ifEmpty { templateBody.trim() }
        return PersonalizedReplyResult(
            finalMessage = safeOutput,
            detectedIntent = detectedIntent,
            intentSuffixApplied = suffixApplied,
            variablesResolved = anyVariablesResolved,
        )
    }

    fun resolveVariables(templateBody: String, context: ReplyPersonalizationContext): String =
        resolveVariablesWithMeta(templateBody, context).text

    fun classifyIntent(messageText: String?): IncomingMessageIntent {
        val normalized = messageText?.trim()?.replace(Regex("""\s+"""), " ").orEmpty()
        if (normalized.isEmpty()) return IncomingMessageIntent.GENERAL

        if (URGENT_REGEX.containsMatchIn(normalized)) {
            return IncomingMessageIntent.URGENT
        }
        if (ETA_LOCATION_REGEX.containsMatchIn(normalized)) {
            return IncomingMessageIntent.ETA_LOCATION
        }
        if (normalized.contains('?') || QUESTION_WORD_REGEX.containsMatchIn(normalized)) {
            return IncomingMessageIntent.QUESTION
        }
        return IncomingMessageIntent.GENERAL
    }

    internal fun isUsableHumanName(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() &&
            !trimmed.contains('|') &&
            trimmed.any { it.isLetter() }
    }

    private data class VariableResolutionResult(
        val text: String,
        val replacedAny: Boolean,
    )

    private fun resolveVariablesWithMeta(
        rawText: String,
        context: ReplyPersonalizationContext,
    ): VariableResolutionResult {
        if (!PLACEHOLDER_REGEX.containsMatchIn(rawText)) {
            return VariableResolutionResult(rawText, replacedAny = false)
        }

        val usableName = if (!context.isGroupConversation && isUsableHumanName(context.contactName)) {
            context.contactName.trim().replace(Regex("""\s+"""), " ")
        } else {
            ""
        }
        val firstName = if (usableName.isNotEmpty()) {
            usableName.substringBefore(' ')
                .trim { !it.isLetterOrDigit() }
                .ifEmpty { usableName }
        } else {
            ""
        }
        val formattedTime = if (context.use24HourFormat) {
            TIME_FORMATTER_24H.format(context.now)
        } else {
            TIME_FORMATTER_12H.format(context.now)
        }
        val appLabel = context.appLabelOverride?.takeIf { it.isNotBlank() }
            ?: SupportedMessagingPackages.labelFor(context.packageName)
        val driveDuration = formatDriveDuration(
            nowMs = context.nowMs,
            drivingStartedAtMs = context.drivingStartedAtMs,
        )

        var working = rawText
        var usedEmptyNameFallback = false
        if (usableName.isEmpty() && NAME_TOKEN_REGEX.containsMatchIn(working)) {
            usedEmptyNameFallback = true
            working = LEADING_EMPTY_NAME_REGEX.replace(working) { match ->
                match.groupValues[1]
            }
        }

        working = PLACEHOLDER_REGEX.replace(working) { match ->
            when (match.groupValues[1].lowercase(Locale.ROOT)) {
                "first_name" -> firstName
                "name" -> usableName
                "time" -> formattedTime
                "app" -> appLabel
                "drive_duration" -> driveDuration
                else -> match.value
            }
        }

        if (usedEmptyNameFallback) {
            working = cleanEmptyNameFormatting(working)
        }

        return VariableResolutionResult(
            text = working,
            replacedAny = true,
        )
    }

    private fun cleanEmptyNameFormatting(text: String): String {
        val noPunctSpaces = SPACE_BEFORE_PUNCT_REGEX.replace(text, "$1")
        return noPunctSpaces.lines().joinToString("\n") { line ->
            MULTI_SPACE_REGEX.replace(line, " ").trim()
        }.trim()
    }

    private fun formatDriveDuration(nowMs: Long, drivingStartedAtMs: Long): String {
        if (drivingStartedAtMs <= 0L || nowMs < drivingStartedAtMs) {
            return "a few minutes"
        }
        val elapsedMinutes = (nowMs - drivingStartedAtMs) / 60_000L
        return when {
            elapsedMinutes < 1L -> "a moment"
            elapsedMinutes < 60L -> "$elapsedMinutes min"
            else -> {
                val hours = elapsedMinutes / 60L
                val remMinutes = elapsedMinutes % 60L
                if (remMinutes == 0L) "$hours hr" else "$hours hr $remMinutes min"
            }
        }
    }

    private fun alreadyCoversIntent(
        baseReply: String,
        intent: IncomingMessageIntent,
        resolvedSuffix: String,
    ): Boolean {
        if (baseReply.contains(resolvedSuffix, ignoreCase = true)) {
            return true
        }
        return when (intent) {
            IncomingMessageIntent.URGENT -> URGENT_COVERAGE_REGEX.containsMatchIn(baseReply)
            IncomingMessageIntent.ETA_LOCATION -> ETA_COVERAGE_REGEX.containsMatchIn(baseReply)
            IncomingMessageIntent.QUESTION -> QUESTION_COVERAGE_REGEX.containsMatchIn(baseReply)
            IncomingMessageIntent.GENERAL -> false
        }
    }
}
