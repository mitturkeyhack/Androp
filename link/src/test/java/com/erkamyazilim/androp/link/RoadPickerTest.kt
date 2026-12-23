package com.erkamyazilim.androp.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class RoadPickerTest {

    @Test
    fun noOpenRoadsYieldsNullAndDefaultSpeeds() {
        var t = 0L
        val picker = RoadPicker({ t })

        assertNull(picker.current)
        assertEquals(30e6, picker.speed(Road.Cable), 1e-6)
        assertEquals(25e6, picker.speed(Road.Lan), 1e-6)
        assertEquals(25e6, picker.speed(Road.Direct), 1e-6)
        assertEquals(8e6, picker.speed(Road.Nearby), 1e-6)

        picker.tick()
        assertNull(picker.current)

        picker.up(Road.Nearby)
        assertEquals(Road.Nearby, picker.current)
        t += 100
        picker.down(Road.Nearby)
        assertNull(picker.current)
    }

    @Test
    fun tieBreaksByEnumOrderOnFailoverAndUpgrade() {
        var t = 0L
        val picker = RoadPicker({ t })

        picker.up(Road.Cable)
        picker.up(Road.Direct)
        picker.up(Road.Lan)
        assertEquals(Road.Cable, picker.current)

        // Lan and Direct both have default 25e6; Lan precedes Direct in enum order
        t = 100
        picker.down(Road.Cable)
        assertEquals(Road.Lan, picker.current)

        // Upgrade from Nearby to tied Lan & Direct should pick Lan
        t = 200
        picker.down(Road.Lan)
        picker.down(Road.Direct)
        picker.up(Road.Nearby)
        assertEquals(Road.Nearby, picker.current)

        picker.up(Road.Direct)
        picker.up(Road.Lan)
        t = 3200
        picker.tick()
        assertEquals(Road.Lan, picker.current)
    }

    @Test
    fun ewmaFirstSampleDirectThenBlendedAndInvalidSamplesIgnored() {
        var t = 0L
        val picker = RoadPicker({ t })

        // Sample on closed road is ignored
        picker.sample(Road.Lan, 50_000_000L, 1000L)
        assertEquals(25e6, picker.speed(Road.Lan), 1e-6)

        picker.up(Road.Lan)
        assertEquals(25e6, picker.speed(Road.Lan), 1e-6)

        // First valid sample replaces default directly
        picker.sample(Road.Lan, 10_000_000L, 1000L)
        assertEquals(10e6, picker.speed(Road.Lan), 1e-6)

        // Second valid sample uses 0.3 * new + 0.7 * old
        picker.sample(Road.Lan, 20_000_000L, 1000L)
        assertEquals(0.3 * 20e6 + 0.7 * 10e6, picker.speed(Road.Lan), 1e-6)

        // Zero bytes with positive ms is valid
        picker.sample(Road.Lan, 0L, 500L)
        assertEquals(0.7 * 13e6, picker.speed(Road.Lan), 1e-6)

        // Invalid samples (ms <= 0 or bytes < 0) are ignored
        val before = picker.speed(Road.Lan)
        picker.sample(Road.Lan, 10_000_000L, 0L)
        picker.sample(Road.Lan, 10_000_000L, -100L)
        picker.sample(Road.Lan, -1L, 1000L)
        assertEquals(before, picker.speed(Road.Lan), 1e-6)

        // Disconnect and reconnect clears old measurement
        t = 1000
        picker.down(Road.Lan)
        picker.up(Road.Lan)
        assertEquals(25e6, picker.speed(Road.Lan), 1e-6)

        // Next sample is again taken directly
        picker.sample(Road.Lan, 4_000_000L, 500L)
        assertEquals(8e6, picker.speed(Road.Lan), 1e-6)
    }

    @Test
    fun switchRequiresBothGainAndHoldAndFirstSelectionCountsAsSwitch() {
        var t = 1000L
        val picker = RoadPicker({ t }, gain = 1.2, hold = 3000L)

        // First selection at t = 1000
        picker.up(Road.Lan)
        assertEquals(Road.Lan, picker.current)

        // Cable (30e6) == 1.2 * Lan (25e6), qualifies on gain but blocked by hold
        picker.up(Road.Cable)
        assertEquals(Road.Lan, picker.current)

        t = 3999L
        picker.tick()
        assertEquals(Road.Lan, picker.current)

        // Exactly hold ms elapsed -> switches to Cable
        t = 4000L
        picker.tick()
        assertEquals(Road.Cable, picker.current)

        // Lan slightly below 1.2 * 30e6 (36e6) must not trigger switch even after hold
        picker.sample(Road.Lan, 35_999_999L, 1000L)
        t = 10_000L
        picker.tick()
        assertEquals(Road.Cable, picker.current)

        // Pushing Lan to >= 36e6 triggers switch directly inside sample()
        picker.sample(Road.Lan, 40_000_000L, 1000L) // 0.3*40e6 + 0.7*35.999999e6 > 36e6
        assertEquals(Road.Lan, picker.current)
    }

    @Test
    fun failoverIsImmediateAndResetsHoldWindow() {
        var t = 0L
        val picker = RoadPicker({ t }, gain = 1.2, hold = 3000L)

        picker.up(Road.Cable)
        picker.up(Road.Lan)
        picker.up(Road.Nearby)
        assertEquals(Road.Cable, picker.current)

        // Selected road drops after only 500 ms -> immediate failover to Lan
        t = 500L
        picker.down(Road.Cable)
        assertEquals(Road.Lan, picker.current)

        // Cable returns quickly, must wait hold ms from failover (500 + 3000 = 3500)
        t = 1000L
        picker.up(Road.Cable)
        assertEquals(Road.Lan, picker.current)

        t = 3499L
        picker.tick()
        assertEquals(Road.Lan, picker.current)

        t = 3500L
        picker.tick()
        assertEquals(Road.Cable, picker.current)
    }

    @Test
    fun reopeningAfterAllDownSelectsImmediatelyWithoutHold() {
        var t = 0L
        val picker = RoadPicker({ t }, hold = 3000L)

        picker.up(Road.Cable)
        t = 100L
        picker.down(Road.Cable)
        assertNull(picker.current)

        t = 200L
        picker.up(Road.Nearby)
        assertEquals(Road.Nearby, picker.current)
    }

    @Test
    fun flappingHalvesSpeedAndExpiresAtExactly60000Ms() {
        var t = 0L
        val picker = RoadPicker({ t }, gain = 1.2, hold = 3000L)

        // 1st down at t = 0
        picker.up(Road.Cable)
        picker.down(Road.Cable)
        assertEquals(30e6, picker.speed(Road.Cable), 1e-6)

        // 2nd down at t = 1000
        t = 1000L
        picker.up(Road.Cable)
        picker.down(Road.Cable)
        assertEquals(30e6, picker.speed(Road.Cable), 1e-6)

        // 3rd down at t = 2000 -> flappy!
        t = 2000L
        picker.up(Road.Cable)
        picker.down(Road.Cable)
        assertEquals(15e6, picker.speed(Road.Cable), 1e-6)

        // Measured speed is also halved while flappy
        picker.up(Road.Cable)
        picker.up(Road.Lan)
        picker.sample(Road.Cable, 40_000_000L, 1000L)
        assertEquals(20e6, picker.speed(Road.Cable), 1e-6) // 40e6 / 2

        // Wait hold; Lan (25e6) >= 1.2 * 20e6 (24e6) -> switches to Lan
        t = 5000L
        picker.tick()
        assertEquals(Road.Lan, picker.current)

        // At 59_999 ms, 1st down (t = 0) has not completed 60_000 ms yet -> still flappy
        t = 59_999L
        assertEquals(20e6, picker.speed(Road.Cable), 1e-6)
        picker.tick()
        assertEquals(Road.Lan, picker.current)

        // At 60_000 ms, 1st down expires -> only 2 downs left -> penalty lifted -> 40e6 >= 1.2*25e6
        t = 60_000L
        assertEquals(40e6, picker.speed(Road.Cable), 1e-6)
        picker.tick()
        assertEquals(Road.Cable, picker.current)
    }

    @Test
    fun downOnClosedRoadIgnoredAndDuplicateUpResetsNothing() {
        var t = 0L
        val picker = RoadPicker({ t }, hold = 3000L)

        // Repeated downs while closed must not cause flapping penalty
        repeat(5) {
            picker.down(Road.Cable)
            t += 100L
        }

        picker.up(Road.Cable)
        assertEquals(30e6, picker.speed(Road.Cable), 1e-6)
        assertEquals(Road.Cable, picker.current)

        // Set measured speed and verify duplicate up does not reset EWMA or hold timer
        picker.sample(Road.Cable, 10_000_000L, 1000L)
        assertEquals(10e6, picker.speed(Road.Cable), 1e-6)

        picker.up(Road.Lan) // 25e6 >= 1.2 * 10e6, blocked by hold until t = 3500
        t = 2000L
        picker.up(Road.Cable) // duplicate up on already-open road
        assertEquals(10e6, picker.speed(Road.Cable), 1e-6)
        assertEquals(Road.Cable, picker.current)

        // Hold must still expire at original 500 + 3000 = 3500, not 2000 + 3000
        t = 3500L
        picker.tick()
        assertEquals(Road.Lan, picker.current)
    }

    @Test
    fun concurrentCallsAreThreadSafe() {
        val clock = AtomicLong(0L)
        val picker = RoadPicker({ clock.get() }, gain = 1.2, hold = 50L)
        val threads = 8
        val iterations = 1_000
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val failure = AtomicReference<Throwable?>(null)

        try {
            for (worker in 0 until threads) {
                pool.execute {
                    try {
                        start.await()
                        val roads = Road.entries
                        for (i in 0 until iterations) {
                            val road = roads[(worker + i) % roads.size]
                            when (i % 6) {
                                0 -> picker.up(road)
                                1 -> picker.sample(road, (i + 1) * 10_000L, 10L)
                                2 -> {
                                    val s = picker.speed(road)
                                    assertTrue(s >= 0.0 && !s.isNaN() && !s.isInfinite())
                                }
                                3 -> {
                                    clock.addAndGet(5L)
                                    picker.tick()
                                }
                                4 -> picker.down(road)
                                5 -> picker.current
                            }
                        }
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    } finally {
                        done.countDown()
                    }
                }
            }

            start.countDown()
            assertTrue(done.await(15, TimeUnit.SECONDS))
            assertNull(failure.get())

            // Bring state to a known configuration and verify consistency
            for (r in Road.entries) picker.down(r)
            assertNull(picker.current)
            clock.addAndGet(100_000L)
            picker.up(Road.Direct)
            assertEquals(Road.Direct, picker.current)
        } finally {
            pool.shutdownNow()
        }
    }
}
