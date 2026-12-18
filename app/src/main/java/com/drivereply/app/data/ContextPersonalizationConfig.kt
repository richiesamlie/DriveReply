package com.drivereply.app.data

enum class IncomingMessageIntent {
    URGENT,
    ETA_LOCATION,
    QUESTION,
    GENERAL,
}

data class ContextPersonalizationConfig(
    val enabled: Boolean = false,
    val urgentSuffix: String = DEFAULT_URGENT_SUFFIX,
    val etaSuffix: String = DEFAULT_ETA_SUFFIX,
    val questionSuffix: String = DEFAULT_QUESTION_SUFFIX,
) {
    companion object {
        const val DEFAULT_URGENT_SUFFIX = "If it's urgent, please call me."
        const val DEFAULT_ETA_SUFFIX = "I'll share an update on my arrival as soon as I park."
        const val DEFAULT_QUESTION_SUFFIX = "I'll check your message and answer once I'm safely stopped."
        const val MAX_SUFFIX_LENGTH = 200
    }

    fun suffixFor(intent: IncomingMessageIntent): String? {
        val raw = when (intent) {
            IncomingMessageIntent.URGENT -> urgentSuffix
            IncomingMessageIntent.ETA_LOCATION -> etaSuffix
            IncomingMessageIntent.QUESTION -> questionSuffix
            IncomingMessageIntent.GENERAL -> null
        }
        return raw?.trim()?.takeIf { it.isNotEmpty() }
    }
}
