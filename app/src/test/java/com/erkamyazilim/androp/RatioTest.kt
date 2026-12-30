package com.erkamyazilim.androp

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class RatioTest {
    @Test fun birimlerFarkliysaIkisiDeYazilir() {
        val old=Locale.getDefault(); Locale.setDefault(Locale.US)
        try {
            assertEquals("512.0 MB/2.00 GB",ratio(512L shl 20,2L shl 30))
            assertEquals("1.00/2.00 GB",ratio(1L shl 30,2L shl 30))
            assertEquals("120.0/980.0 MB",ratio(120L shl 20,980L shl 20))
            assertEquals("0 B/980.0 MB",ratio(0,980L shl 20))
        } finally { Locale.setDefault(old) }
    }
}
