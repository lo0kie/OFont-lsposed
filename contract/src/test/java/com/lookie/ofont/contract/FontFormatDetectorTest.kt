package com.lookie.ofont.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FontFormatDetectorTest {
    @Test
    fun detectsTrueTypeMagic() {
        val header = byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x00)
        assertEquals(FontFormat.TTF, FontFormatDetector.detect(header, 1024))
    }

    @Test
    fun detectsTrueTypeAppleMagic() {
        val header = "true".encodeToByteArray() + byteArrayOf(0x00, 0x00)
        assertEquals(FontFormat.TTF, FontFormatDetector.detect(header, 1024))
    }

    @Test
    fun detectsOpenTypeMagic() {
        val header = "OTTO".encodeToByteArray() + byteArrayOf(0x00, 0x00)
        assertEquals(FontFormat.OTF, FontFormatDetector.detect(header, 1024))
    }

    @Test
    fun detectsCollectionsAndWebFonts() {
        val collection = "ttcf".encodeToByteArray() + byteArrayOf(0x00, 0x00)
        val woff = "wOFF".encodeToByteArray() + byteArrayOf(0x00, 0x00)
        val woff2 = "wOF2".encodeToByteArray() + byteArrayOf(0x00, 0x00)
        assertEquals(FontFormat.COLLECTION, FontFormatDetector.detect(collection, 1024))
        assertEquals(FontFormat.WOFF, FontFormatDetector.detect(woff, 1024))
        assertEquals(FontFormat.WOFF2, FontFormatDetector.detect(woff2, 1024))
    }

    @Test
    fun rejectsUnknownAndOversizedFiles() {
        assertNull(FontFormatDetector.detect("XXXX".encodeToByteArray(), 1024))
        assertNull(FontFormatDetector.detect(byteArrayOf(0x00, 0x01, 0x00, 0x00), FontFormatDetector.MAX_FONT_BYTES + 1))
    }

    @Test
    fun rejectsHeadersShorterThanFourBytes() {
        assertNull(FontFormatDetector.detect(byteArrayOf(), FontFormatDetector.MIN_FONT_BYTES))
        assertNull(
            FontFormatDetector.detect(
                byteArrayOf(0x00, 0x01, 0x00),
                FontFormatDetector.MIN_FONT_BYTES,
            ),
        )
    }

    @Test
    fun enforcesMinimumFileLengthBoundary() {
        val header = byteArrayOf(0x00, 0x01, 0x00, 0x00)
        assertNull(
            FontFormatDetector.detect(
                header,
                FontFormatDetector.MIN_FONT_BYTES - 1,
            ),
        )
        assertEquals(
            FontFormat.TTF,
            FontFormatDetector.detect(header, FontFormatDetector.MIN_FONT_BYTES),
        )
    }
}

