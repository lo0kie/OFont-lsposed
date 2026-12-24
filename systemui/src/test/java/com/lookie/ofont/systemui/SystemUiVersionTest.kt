package com.lookie.ofont.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SystemUiVersionTest {
    @Test
    fun mapsColorOs15VersionCode() {
        assertEquals(SystemUiVersion.COLOR_OS_15, SystemUiVersion.fromVersionCode(159913L))
    }

    @Test
    fun mapsColorOs16VersionCode() {
        assertEquals(SystemUiVersion.COLOR_OS_16, SystemUiVersion.fromVersionCode(160012L))
    }

    @Test
    fun mapsColorOs17VersionCode() {
        assertEquals(SystemUiVersion.COLOR_OS_17, SystemUiVersion.fromVersionCode(179902L))
    }

    @Test
    fun rejectsUnsupportedOrEmptyVersionCode() {
        assertNull(SystemUiVersion.fromVersionCode(0L))
        assertNull(SystemUiVersion.fromVersionCode(140000L))
        assertNull(SystemUiVersion.fromVersionCode(180000L))
    }
}
