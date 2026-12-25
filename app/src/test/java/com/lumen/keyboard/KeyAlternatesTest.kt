package com.lumen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyAlternatesTest {

    @Test
    fun lettersMapToNumbersAndSymbols() {
        assertEquals('1', KeyAlternates.alternateFor('q'))
        assertEquals('0', KeyAlternates.alternateFor('p'))
        assertEquals('@', KeyAlternates.alternateFor('A'))
        assertEquals('?', KeyAlternates.alternateFor('n'))
        assertNull(KeyAlternates.alternateFor('1'))
    }

    @Test
    fun variantsIncludeSymbolOnlyWhenEnabled() {
        assertNull(KeyAlternates.variantsFor('q', false))
        assertEquals("q1", KeyAlternates.variantsFor('q', true))
        val a = KeyAlternates.variantsFor('a', true)
        assertNotNull(a)
        assertTrue(a!!.startsWith("a@"))
        val accentsOnly = KeyAlternates.variantsFor('a', false)
        assertNotNull(accentsOnly)
        assertFalse(accentsOnly!!.contains('@'))
    }

    @Test
    fun higherSensitivityNeedsShorterFlick() {
        assertTrue(KeyAlternates.flickThresholdDp(10) < KeyAlternates.flickThresholdDp(1))
        assertTrue(KeyAlternates.flickThresholdDp(5) > 8f)
        assertEquals(22.4f, KeyAlternates.flickThresholdDp(0), 0.001f)
        assertEquals(8f, KeyAlternates.flickThresholdDp(10), 0.001f)
    }
}
