package com.drivereply.app.service

import com.drivereply.app.data.ContextPersonalizationConfig
import com.drivereply.app.data.IncomingMessageIntent
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyContextPersonalizerTest {

    private val defaultNow = LocalDateTime.of(2026, 12, 18, 14, 5)
    private val defaultNowMs = 1_700_000_000_000L

    private fun baseContext(
        contactName: String = "Alex Smith",
        incomingMessageText: String? = "Hey there",
        packageName: String = "com.whatsapp",
        isGroupConversation: Boolean = false,
        drivingStartedAtMs: Long = defaultNowMs - (15L * 60_000L),
        use24HourFormat: Boolean = false,
    ) = ReplyPersonalizationContext(
        contactName = contactName,
        incomingMessageText = incomingMessageText,
        packageName = packageName,
        isGroupConversation = isGroupConversation,
        now = defaultNow,
        nowMs = defaultNowMs,
        drivingStartedAtMs = drivingStartedAtMs,
        use24HourFormat = use24HourFormat,
        appLabelOverride = if (packageName == "com.whatsapp") "WhatsApp" else null,
    )

    @Test
    fun resolvesAllVariables_caseInsensitive_with12hAnd24hAndDurations() {
        val template =
            "Hi {FIRST_NAME} ({name}), saw your {app} ping at {TIME}. Been driving for {drive_duration}."

        val result12h = ReplyContextPersonalizer.personalize(
            templateBody = template,
            context = baseContext(use24HourFormat = false),
            config = ContextPersonalizationConfig(enabled = false),
        )
        assertEquals(
            "Hi Alex (Alex Smith), saw your WhatsApp ping at 2:05 PM. Been driving for 15 min.",
            result12h.finalMessage,
        )
        assertTrue(result12h.variablesResolved)
        assertFalse(result12h.intentSuffixApplied)

        val result24h = ReplyContextPersonalizer.personalize(
            templateBody = "{time} | {drive_duration}",
            context = baseContext(
                drivingStartedAtMs = defaultNowMs - (90L * 60_000L),
                use24HourFormat = true,
            ),
            config = ContextPersonalizationConfig(enabled = false),
        )
        assertEquals("14:05 | 1 hr 30 min", result24h.finalMessage)

        val momentResult = ReplyContextPersonalizer.resolveVariables(
            "{drive_duration}",
            baseContext(drivingStartedAtMs = defaultNowMs - 20_000L),
        )
        assertEquals("a moment", momentResult)

        val exactHourResult = ReplyContextPersonalizer.resolveVariables(
            "{drive_duration}",
            baseContext(drivingStartedAtMs = defaultNowMs - (120L * 60_000L)),
        )
        assertEquals("2 hr", exactHourResult)

        val unknownStartResult = ReplyContextPersonalizer.resolveVariables(
            "{drive_duration}",
            baseContext(drivingStartedAtMs = 0L),
        )
        assertEquals("a few minutes", unknownStartResult)
    }

    @Test
    fun fallsBackCleanlyForPhoneNumbers_groupChats_andBlankTemplates() {
        val leadingPlaceholder = ReplyContextPersonalizer.resolveVariables(
            "{first_name}, I'm driving right now.",
            baseContext(contactName = "+1 555-0192"),
        )
        assertEquals("I'm driving right now.", leadingPlaceholder)

        val inlinePlaceholder = ReplyContextPersonalizer.resolveVariables(
            "Hi {first_name}, I'm driving right now!",
            baseContext(contactName = "0812-3456-7890"),
        )
        assertEquals("Hi, I'm driving right now!", inlinePlaceholder)

        val groupPlaceholder = ReplyContextPersonalizer.resolveVariables(
            "Hey {first_name}! On the road.",
            baseContext(contactName = "Weekend Carpool", isGroupConversation = true),
        )
        assertEquals("Hey! On the road.", groupPlaceholder)

        val onlyPlaceholder = ReplyContextPersonalizer.personalize(
            templateBody = "{first_name}",
            context = baseContext(contactName = "+1 555-0192"),
            config = ContextPersonalizationConfig(enabled = false),
        )
        assertEquals("{first_name}", onlyPlaceholder.finalMessage)
    }

    @Test
    fun classifiesEnglishAndIndonesianIntents_withPriorityOrdering() {
        assertEquals(
            IncomingMessageIntent.URGENT,
            ReplyContextPersonalizer.classifyIntent("Urgent! Where are you?"),
        )
        assertEquals(
            IncomingMessageIntent.URGENT,
            ReplyContextPersonalizer.classifyIntent("Tolong banget angkat telepon ya?"),
        )
        assertEquals(
            IncomingMessageIntent.ETA_LOCATION,
            ReplyContextPersonalizer.classifyIntent("Where are you? Almost here?"),
        )
        assertEquals(
            IncomingMessageIntent.ETA_LOCATION,
            ReplyContextPersonalizer.classifyIntent("Lagi di mana, kapan sampai?"),
        )
        assertEquals(
            IncomingMessageIntent.QUESTION,
            ReplyContextPersonalizer.classifyIntent("Can you bring the keys later"),
        )
        assertEquals(
            IncomingMessageIntent.QUESTION,
            ReplyContextPersonalizer.classifyIntent("Gimana kabarnya"),
        )
        assertEquals(
            IncomingMessageIntent.GENERAL,
            ReplyContextPersonalizer.classifyIntent("Drive safe!"),
        )
        assertEquals(
            IncomingMessageIntent.GENERAL,
            ReplyContextPersonalizer.classifyIntent(null),
        )
    }

    @Test
    fun respectsOptInToggle_directChatsOnly_blankSuffix_andDuplicateGuard() {
        val enabledConfig = ContextPersonalizationConfig(enabled = true)

        // Disabled -> no suffix
        val disabledResult = ReplyContextPersonalizer.personalize(
            templateBody = "I'm driving.",
            context = baseContext(incomingMessageText = "Urgent call me asap!"),
            config = ContextPersonalizationConfig(enabled = false),
        )
        assertEquals("I'm driving.", disabledResult.finalMessage)
        assertFalse(disabledResult.intentSuffixApplied)

        // Direct chat urgent -> suffix appended
        val urgentResult = ReplyContextPersonalizer.personalize(
            templateBody = "I'm driving.",
            context = baseContext(incomingMessageText = "Urgent, please respond asap!"),
            config = enabledConfig,
        )
        assertEquals(
            "I'm driving. If it's urgent, please call me.",
            urgentResult.finalMessage,
        )
        assertEquals(IncomingMessageIntent.URGENT, urgentResult.detectedIntent)
        assertTrue(urgentResult.intentSuffixApplied)

        // Group chat -> never appends intent suffix
        val groupResult = ReplyContextPersonalizer.personalize(
            templateBody = "I'm driving.",
            context = baseContext(
                incomingMessageText = "Urgent! Where are you?",
                isGroupConversation = true,
            ),
            config = enabledConfig,
        )
        assertEquals("I'm driving.", groupResult.finalMessage)
        assertFalse(groupResult.intentSuffixApplied)

        // Blank custom suffix disables that intent
        val blankUrgentConfig = enabledConfig.copy(urgentSuffix = "   ")
        val suppressedUrgent = ReplyContextPersonalizer.personalize(
            templateBody = "I'm driving.",
            context = baseContext(incomingMessageText = "Emergency right now"),
            config = blankUrgentConfig,
        )
        assertEquals("I'm driving.", suppressedUrgent.finalMessage)
        assertFalse(suppressedUrgent.intentSuffixApplied)

        // Duplicate-phrase guard skips appending if template already mentions calling/urgent
        val duplicateGuard = ReplyContextPersonalizer.personalize(
            templateBody = "I'm driving — call me if it's urgent.",
            context = baseContext(incomingMessageText = "Emergency asap!"),
            config = enabledConfig,
        )
        assertEquals("I'm driving — call me if it's urgent.", duplicateGuard.finalMessage)
        assertFalse(duplicateGuard.intentSuffixApplied)
    }
}
