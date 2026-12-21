package com.erkamyazilim.androp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.*

class PrepareTest {
    private fun row(name:String)=Item(name,99,"image",sources=listOf(name))
    private fun open(path:String):InputStream = when(path) {
        "silinmis" -> throw FileNotFoundException(path)
        "izinsiz" -> throw SecurityException(path)
        "yarim" -> object:InputStream() { override fun read():Int=throw IOException(path) }
        else -> "abc".byteInputStream()
    }
    @Test fun unreadableFilesDoNotStopTheRest()=runBlocking {
        val out=prepareReadable(listOf("a","silinmis","izinsiz","yarim","b").map(::row),open=::open)
        assertEquals(listOf("a","b"),out.map { it.name })
        assertEquals(3L,out.first().size)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",out.first().sha256)
    }
    @Test fun allUnreadableGivesEmpty()=runBlocking {
        assertTrue(prepareReadable(listOf(row("silinmis")),open=::open).isEmpty())
    }
    @Test fun installReasons() {
        assertTrue("yeni" in installError("INSTALL_FAILED_VERSION_DOWNGRADE: x"))
        assertTrue("sebep" in installError(null))
    }
}
