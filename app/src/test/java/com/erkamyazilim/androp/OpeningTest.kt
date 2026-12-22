package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class OpeningTest {
    private val base=Settings(id="abcdefgh",name="A",started=true)
    @Test fun backgroundOpensOnlyForProvenTrust() {
        assertFalse(base.waiting())
        val old=base.copy(trusted=mapOf("x" to TrustedDevice("X"))); assertFalse(old.waiting()); assertFalse(old.admits("x"))
        val good=base.copy(trusted=mapOf("x" to TrustedDevice("X",key="k"),"y" to TrustedDevice("Y")))
        assertTrue(good.waiting()); assertTrue(good.admits("x")); assertFalse(good.admits("y")); assertFalse(good.admits("z"))
        assertFalse(good.copy(back=BACK_OFF).admits("x")); assertTrue(base.copy(back=BACK_ALL).admits("z")); assertFalse(good.copy(started=false).waiting())
    }
    @Test fun oldSettingsStillOpen() { assertEquals(BACK_TRUSTED,codec.decodeFromString(Settings.serializer(),"""{"id":"abcdefgh"}""").back) }
    @Test fun beatsRiseAndPeakAtMerge() {
        assertEquals(1f,mergeBeats.maxOf { it.power }); assertEquals(10.36f,mergeBeats.maxBy { it.power }.at)
        for(list in listOf(splashBeats,mergeBeats)) { assertTrue(list.zipWithNext().all { (a,b) -> b.at-a.at>=.07f }); assertTrue(list.all { it.power in 0f..1f }) }
        val run=mergeBeats.filter { it.at in 8f..10.3f }; assertTrue(run.zipWithNext().all { (a,b) -> b.power>=a.power }); assertTrue(run.size>10)
    }
    @Test fun languageFollowsPhone() { val was=turkish; try { turkish=false; assertEquals("Send",L("Gönder","Send")); turkish=true; assertEquals("Gönder",L("Gönder","Send")) } finally { turkish=was } }
    @Test fun springSettles() { assertEquals(0f,springy(-1f)); assertEquals(1f,springy(2f),.01f); assertTrue(springy(.33f)>1f) }
}
