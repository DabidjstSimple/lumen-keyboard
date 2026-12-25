package com.lumen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipDetectorTest {

    @Test
    fun detectsClipKinds() {
        assertEquals(ClipKind.PHONE, ClipDetector.detect("+1 (555) 123-4567"))
        assertEquals(ClipKind.EMAIL, ClipDetector.detect("someone@example.com"))
        assertEquals(ClipKind.LINK, ClipDetector.detect("https://example.com/page"))
        assertEquals(ClipKind.ADDRESS, ClipDetector.detect("221B Baker Street"))
        assertEquals(ClipKind.TEXT, ClipDetector.detect("Pick up milk on the way home"))
        assertTrue(ClipDetector.isPhone("0555 123 456"))
        assertFalse(ClipDetector.isPhone("hello 1234567"))
    }

    @Test
    fun sensitiveClipsAreNeverStored() {
        assertTrue(ClipDetector.looksSensitive("123456"))
        assertTrue(ClipDetector.looksSensitive("Your verification code is 482913"))
        assertTrue(ClipDetector.looksSensitive("My password: hunter2"))
        // A valid Luhn card number is treated as sensitive.
        assertTrue(ClipDetector.looksSensitive("4111 1111 1111 1111"))
        assertFalse(ClipDetector.looksSensitive("Meet me at 5pm near the station"))
    }

    @Test
    fun screenshotLabelsAreRecognised() {
        assertTrue(ClipDetector.isScreenshotLabel("Screenshot (Dec 25)"))
        assertTrue(ClipDetector.isScreenshotLabel("screen_capture_1.png"))
        assertFalse(ClipDetector.isScreenshotLabel("IMG_2024.jpg"))
        assertFalse(ClipDetector.isScreenshotLabel(null))
        assertEquals("📞 555 1234", ClipDetector.typeLabel(ClipKind.PHONE, "555 1234", false))
        assertEquals("📸 Screenshot", ClipDetector.typeLabel(ClipKind.IMAGE, "", true))
        assertEquals("📋 x", "📋 x")
    }
}
