package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class LanLinkTest {
    @Test fun sizes() {
        val row=Item("a",Long.MAX_VALUE,"file")
        assertTrue(listOf(row).safeManifest())
        assertFalse(listOf(row,row.copy(size=1)).safeManifest())
        assertFalse(listOf(row.copy(size=-1)).safeManifest())
    }
    @Test fun paths() {
        val item=Item("a.txt",1,"file",folder="Okul/Notlar")
        assertTrue(item.safeLan())
        for(s in listOf("..","/etc","C:\\x","a/../b","..\\x","a\u0000b")) {
            assertFalse(item.copy(name=s).safeLan())
            assertFalse(item.copy(folder=s).safeLan())
            assertFalse(item.copy(apkParts=listOf(s)).safeLan())
        }
    }
}
