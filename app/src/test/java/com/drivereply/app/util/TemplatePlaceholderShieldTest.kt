package com.drivereply.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplatePlaceholderShieldTest {

    @Test
    fun shieldAndRestore_preservesMultiplePlaceholdersAndCasing() {
        val raw = "Hi {FIRST_NAME}, I saw your {app} ping at {time}. Driving for {drive_duration} — {FIRST_NAME}."
        val shielded = TemplatePlaceholderShield.shield(raw)

        assertTrue("XVAR0X" in shielded.maskedText)
        assertTrue("XVAR1X" in shielded.maskedText)
        assertTrue("XVAR2X" in shielded.maskedText)
        assertTrue("XVAR3X" in shielded.maskedText)

        // Simulate model rewriting around sentinel tokens (even lowercasing one token)
        val rewritten = "Hello xvar0x! Caught your XVAR1X message around XVAR2X (on the road XVAR3X). Talk soon, XVAR0X."
        val restored = TemplatePlaceholderShield.restore(rewritten, shielded)

        assertEquals(
            "Hello {FIRST_NAME}! Caught your {app} message around {time} (on the road {drive_duration}). Talk soon, {FIRST_NAME}.",
            restored.restoredText,
        )
        assertTrue(restored.missingPlaceholders.isEmpty())
    }

    @Test
    fun restore_reportsMissingPlaceholders_whenRewriteDropsVariables() {
        val raw = "Hi {first_name}, I've been driving for {drive_duration}."
        val shielded = TemplatePlaceholderShield.shield(raw)

        val restored = TemplatePlaceholderShield.restore(
            rewritten = "Hi XVAR0X, I'm currently on the road.",
            shielded = shielded,
        )

        assertEquals("Hi {first_name}, I'm currently on the road.", restored.restoredText)
        assertEquals(listOf("{drive_duration}"), restored.missingPlaceholders)
    }

    @Test
    fun shield_leavesPlainTextUntouched() {
        val raw = "I'm driving right now and will reply later."
        val shielded = TemplatePlaceholderShield.shield(raw)
        assertEquals(raw, shielded.maskedText)
        assertTrue(shielded.tokenMap.isEmpty())

        val restored = TemplatePlaceholderShield.restore("On the road — will reply soon.", shielded)
        assertEquals("On the road — will reply soon.", restored.restoredText)
        assertTrue(restored.missingPlaceholders.isEmpty())
    }
}
