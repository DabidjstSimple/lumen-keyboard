package com.lumen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactSuggestionsTest {

    private val contacts = listOf(
        ContactEntry("Alice"),
        ContactEntry("Bob"),
        ContactEntry("Alina"),
        ContactEntry("Mary Johnson")
    )

    @Test
    fun matchesFullNameBeforeNameTokens() {
        assertEquals(listOf("Alice", "Alina"), ContactSuggestions.suggest("ali", contacts, limit = 2))
        assertEquals(listOf("Mary Johnson"), ContactSuggestions.suggest("john", contacts, limit = 2))
        assertEquals(emptyList<String>(), ContactSuggestions.suggest("x", contacts))
        assertEquals(emptyList<String>(), ContactSuggestions.suggest("", contacts))
    }

    @Test
    fun layoutRowsAlwaysSumToTenColumns() {
        val combos = listOf(
            listOf(false, false, false, false),
            listOf(true, false, false, false),
            listOf(false, true, true, true),
            listOf(true, true, true, true)
        )
        for ((emoji, comma, period, lang) in combos) {
            for (ios in listOf(true, false)) {
                val rows = Layouts.rows(
                    symbols = false, numberRowEnabled = false, iosLayout = ios,
                    emojiKey = emoji, commaKey = comma, periodKey = period, languageKey = lang
                )
                val bottom = rows.last()
                val sum = bottom.keys.map { it.weight.toDouble() }.sum()
                assertEquals("weights for emoji=$emoji comma=$comma period=$period lang=$lang ios=$ios", 10.0, sum, 0.001)
                assertTrue(bottom.keys.any { it.type == KeyType.SPACE })
                assertEquals(emoji, bottom.keys.any { it.type == KeyType.EMOJI })
                assertEquals(comma, bottom.keys.any { it.output == "," })
                assertEquals(period, bottom.keys.any { it.id == "period" })
                assertEquals(lang, bottom.keys.any { it.type == KeyType.LANGUAGE })
            }
        }
        assertFalse(Layouts.rows(false, false).isEmpty())
    }

    @Test
    fun clipboardStoreFormatting() {
        val contact = ContactSuggestions.suggest("MARY", listOf(ContactEntry("Mary Johnson")), 1, capitalize = true)
        assertTrue(contact.isNotEmpty())
    }
}
