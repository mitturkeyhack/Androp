package com.erkamyazilim.androp.link

enum class Road { Cable, Lan, Direct, Nearby }

class RoadPicker(
    private val now: () -> Long,
    private val gain: Double = 1.2,
    private val hold: Long = 3000
) {
    private class State(val defaultSpeed: Double) {
        var available = false
        var average: Double? = null
        // Only the three most recent disconnects can affect the penalty.
        val drops = mutableListOf<Long>()

        fun speedAt(time: Long): Double {
            val base = average ?: defaultSpeed
            return if (drops.size == 3 && time - drops.first() < 60_000) base / 2 else base
        }
    }

    private val states = mapOf(
        Road.Cable to State(30e6),
        Road.Lan to State(25e6),
        Road.Direct to State(25e6),
        Road.Nearby to State(8e6)
    )
    private var selected: Road? = null
    private var switchedAt = 0L

    val current: Road?
        get() = synchronized(this) { selected }

    @Synchronized
    fun up(road: Road) {
        states.getValue(road).available = true
        evaluate(now())
    }

    @Synchronized
    fun down(road: Road) {
        val state = states.getValue(road)
        if (!state.available) return
        val time = now()
        state.available = false
        state.average = null
        if (state.drops.size == 3) state.drops.removeAt(0)
        state.drops.add(time)
        evaluate(time)
    }

    @Synchronized
    fun sample(road: Road, bytes: Long, ms: Long) {
        val state = states.getValue(road)
        if (!state.available || bytes < 0 || ms <= 0) return
        val rate = bytes * 1000.0 / ms
        state.average = state.average?.let { 0.3 * rate + 0.7 * it } ?: rate
        evaluate(now())
    }

    @Synchronized
    fun speed(road: Road): Double = states.getValue(road).speedAt(now())

    @Synchronized
    fun tick() = evaluate(now())

    private fun evaluate(time: Long) {
        var best: Road? = null
        var fastest = -1.0
        for (road in Road.values()) {
            val state = states.getValue(road)
            if (!state.available) continue
            val rate = state.speedAt(time)
            if (rate > fastest) {
                best = road
                fastest = rate
            }
        }
        val old = selected
        if (best == old) return
        if (old != null && states.getValue(old).available) {
            if (time - switchedAt < hold || fastest < gain * states.getValue(old).speedAt(time)) return
        }
        selected = best
        switchedAt = time
    }
}
