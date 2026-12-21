package com.erkamyazilim.androp

import kotlinx.serialization.*
import org.junit.Assert.*
import org.junit.Test

class RecordTest {
    private val item=Item("a.jpg",1024,"image",sources=listOf("content://media/1"))

    @Test fun legacyDirection() {
        fun legacy(paths:String)=codec.decodeFromString<Record>(
            """{"item":${codec.encodeToString(item)},"paths":$paths,"from":"Demo"}""")
        assertEquals("received",legacy("""["file:///a"]""").direction)
        val sent=legacy("[]")
        assertEquals("sent",sent.direction)
        assertFalse(sent.deleted)
        assertFalse(sent.removable)
    }

    @Test fun sourcesStayLocal() {
        val sent=Record(item,emptyList(),"Demo",sources=item.sources,deleted=true)
        val loaded=codec.decodeFromString<Record>(codec.encodeToString(sent))
        assertTrue(loaded.deleted)
        assertEquals(item.sources,loaded.locations)
        assertTrue(loaded.item.sources.isEmpty())
        assertTrue(loaded.removable)
        assertFalse(loaded.copy(item=item.copy(kind="app")).removable)
        assertFalse(loaded.copy(item=item.copy(name="A.APK")).removable)
    }
}
