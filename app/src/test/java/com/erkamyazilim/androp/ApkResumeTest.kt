package com.erkamyazilim.androp

import kotlinx.serialization.*
import org.junit.Assert.*
import org.junit.Test

class ApkResumeTest {
    private val row=Item("a",6,"app",pkg="x.y",versionCode=1,apkParts=listOf("a","b"),
        mark="a".repeat(64))

    @Test fun identity() {
        assertEquals(row.checkpoint,row.copy(id=uuid()).checkpoint)
        for(other in listOf(row.copy(pkg="z"),row.copy(versionCode=2),row.copy(size=7),
            row.copy(apkParts=listOf("b","a")),row.copy(mark="b".repeat(64))))
            assertNotEquals(row.checkpoint,other.checkpoint)
        assertEquals("",row.copy(mark="").checkpoint)
    }

    @Test fun savedParts() {
        val half=Half("b",2,123,listOf("a"),listOf(3L))
        val saved=half.copy(seal=half.checksum(row.checkpoint))
        val loaded=codec.decodeFromString<Half>(codec.encodeToString(saved))
        assertEquals(saved,loaded)
        assertEquals(saved.seal,loaded.checksum(row.checkpoint))
        assertNotEquals(saved.seal,loaded.copy(offset=1).checksum(row.checkpoint))
        assertEquals(2L,codec.decodeFromString<Half>("""{"path":"a","offset":2,"time":123}""").total)
    }

    @Test fun safeBytes() {
        val half=Half("b",2,0,listOf("a"),listOf(3L))
        assertEquals(5L,half.total)
        assertTrue(half.valid(row) { 3L })
        assertTrue(half.copy(path="",offset=0).valid(row) { 3L })
        assertTrue(Half("a",2,0).valid(row.copy(apkParts=emptyList())) { 2L })
        assertFalse(half.valid(row) { if(it=="a") 2L else 3L })
        assertFalse(half.valid(row) { if(it=="b") -1L else 3L })
        assertFalse(half.copy(offset=4).valid(row) { 4L })
        assertFalse(half.copy(sizes=emptyList()).valid(row) { 3L })
    }
}
