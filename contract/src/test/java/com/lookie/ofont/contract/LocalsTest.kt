package com.lookie.ofont.contract

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalsTest {
    @Test
    fun formatsNamedArguments() {
        assertEquals(
            "applied MiSans",
            Locals.format("applied {name}", "name" to "MiSans"),
        )
    }

    @Test
    fun preservesUnknownArguments() {
        assertEquals(
            "face {index}",
            Locals.format("face {index}", "tag" to "name"),
        )
    }
}
