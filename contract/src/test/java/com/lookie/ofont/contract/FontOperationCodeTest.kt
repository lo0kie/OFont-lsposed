package com.lookie.ofont.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FontOperationCodeTest {
    @Test
    fun parsesKnownValues() {
        assertEquals(FontOperationCode.OK, FontOperationCode.fromValue("ok"))
        assertEquals(
            FontOperationCode.FONT_WRITE_FAILED,
            FontOperationCode.fromValue("font_write_failed"),
        )
    }

    @Test
    fun rejectsUnknownValues() {
        assertNull(FontOperationCode.fromValue(null))
        assertNull(FontOperationCode.fromValue(""))
        assertNull(FontOperationCode.fromValue("unknown"))
    }
}
