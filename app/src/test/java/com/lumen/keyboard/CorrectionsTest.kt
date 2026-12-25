package com.lumen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionsTest {

    @Test
    fun findsAndMasksOffensiveWords() {
        assertTrue(Corrections.containsOffensive("this is SHIT"))
        assertFalse(Corrections.containsOffensive("this is ship"))
        assertEquals("this is s***", Corrections.maskOffensive("this is shit"))
        assertEquals("clean text", Corrections.maskOffensive("clean text"))
    }

    @Test
    fun capitalizesLoneIOnly() {
        assertEquals("I", Corrections.capitalizeStandaloneI("i"))
        assertEquals("I'm", Corrections.capitalizeStandaloneI("i'm"))
        assertNull(Corrections.capitalizeStandaloneI("I"))
        assertNull(Corrections.capitalizeStandaloneI("item"))
    }

    @Test
    fun duplicateWordIsDetectedAtTheEnd() {
        assertEquals(3, Corrections.duplicateWordBefore("the the"))
        assertEquals(2, Corrections.duplicateWordBefore("hello to to"))
        assertEquals(0, Corrections.duplicateWordBefore("the theater"))
        assertEquals(0, Corrections.duplicateWordBefore("hello world"))
    }

    @Test
    fun matchesCaseStyle() {
        assertEquals("Hello", Corrections.matchCase("Helo", "hello"))
        assertEquals("HELLO", Corrections.matchCase("HELO", "hello"))
        assertEquals("hello", Corrections.matchCase("helo", "hello"))
    }

    @Test
    fun autocorrectFixesCommonTypos() {
        assertEquals("the", Corrections.correctWord("teh", emptyList()))
        assertEquals("hello", Corrections.correctWord("helo", emptyList()))
        assertNull(Corrections.correctWord("hello", emptyList()))
        assertNull(Corrections.correctWord("qx", emptyList()))
    }

    @Test
    fun spellCheckSkipsWordsThatAreStillBeingTyped() {
        assertTrue(Corrections.suggestCorrections("hel", emptyList()).isEmpty())
        assertTrue(Corrections.suggestCorrections("teh", emptyList()).contains("the"))
        assertEquals(1, SuggestionEngine.editDistance("teh", "the"))
    }

    @Test
    fun punctuationSpacingRules() {
        assertTrue(Corrections.needsSpaceAfterPunctuation("Hi!", "How"))
        assertTrue(Corrections.needsSpaceAfterPunctuation("Wait,", "what"))
        assertFalse(Corrections.needsSpaceAfterPunctuation("3.", "14"))
        assertFalse(Corrections.needsSpaceAfterPunctuation("e.g.", "x"))
        assertFalse(Corrections.needsSpaceAfterPunctuation("Hi!", "!"))
        assertTrue(Corrections.shouldRemoveSpaceBeforePunctuation("Hello ", ","))
        assertFalse(Corrections.shouldRemoveSpaceBeforePunctuation("Hello", ","))
        assertFalse(Corrections.shouldRemoveSpaceBeforePunctuation("Hello ", "a"))
    }
}
