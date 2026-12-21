package com.erkamyazilim.androp

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    private val app = Item("Uygulama", 480, "app", apkParts = listOf("base.apk", "tr.apk"),
        sources = listOf("file:///local/base.apk", "file:///local/tr.apk"))
    private val document = Item("veri.pdf", 520, "file")

    @Test fun progressUsesBytes() {
        val state = State(items = listOf(app, document), bytes = 700)
        assertEquals(1000L, state.total)
        assertEquals(.7f, state.progress, .0001f)
        assertEquals(0f, State().progress, 0f)
        assertEquals(1f, state.copy(stage = Stage.Done).progress, 0f)
        assertEquals(1f, state.copy(bytes = 2000).progress, 0f)
    }

    @Test fun manifestPreservesPartsAndOmitsLocalPaths() {
        val offer = Message("offer", uuid(), items = listOf(app, document), total = 1000)
        val bytes = codec.encodeToString(offer)
        assertFalse(bytes.contains("file:///local"))
        val decoded = codec.decodeFromString<Message>(bytes)
        assertEquals(app.parts, decoded.items.first().parts)
        assertEquals(listOf("veri.pdf"), decoded.items.last().parts)
        assertEquals(offer.transferId, decoded.transferId)
    }

    @Test fun acceptsReorderedAndDuplicateFragments() {
        val chunks = Fragments()
        val chunk = Chunk("chunk", "token", 1, 2, "")
        repeat(2) { assertNull(chunks.add(chunk, byteArrayOf(2))) }
        assertArrayEquals(byteArrayOf(1, 2), chunks.add(chunk.copy(index = 0), byteArrayOf(1)))
    }
}
