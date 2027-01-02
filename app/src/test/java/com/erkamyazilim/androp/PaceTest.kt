package com.erkamyazilim.androp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaceTest {
    @Test fun refreshesAtMostTwicePerSecond() { val p=Pace(); assertEquals(20,(0 until 10_000 step 16).count { p.due("Active",it.toLong()) }) }
    @Test fun changeIsShownAtOnce() { val p=Pace(); assertTrue(p.due("Active",0)); assertTrue(p.due("Paused",1)); assertTrue(p.due("Active",2)); assertTrue(!p.due("Active",3)) }
}
