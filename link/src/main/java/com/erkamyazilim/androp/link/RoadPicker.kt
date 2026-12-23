package com.erkamyazilim.androp.link

enum class Road { Cable, Lan, Direct, Nearby }

class RoadPicker(
    private val now: () -> Long,
    private val gain: Double = 1.2,
    private val hold: Long = 3000L
) {
    private class State {
        var up: Boolean = false
        var measured: Double? = null
        val downs: ArrayDeque<Long> = ArrayDeque()
    }

    private val lock = Any()
    private val states = Array(Road.entries.size) { State() }
    private var selected: Road? = null
    private var lastSwitchAt: Long = 0L

    val current: Road?
        get() = synchronized(lock) { selected }

    fun up(road: Road) {
        synchronized(lock) {
            val state = states[road.ordinal]
            if (!state.up) {
                state.up = true
                state.measured = null
            }
            evaluate(now())
        }
    }

    fun down(road: Road) {
        synchronized(lock) {
            val state = states[road.ordinal]
            if (!state.up) return@synchronized
            val t = now()
            state.up = false
            state.measured = null
            pruneDowns(state, t)
            state.downs.addLast(t)
            evaluate(t)
        }
    }

    fun sample(road: Road, bytes: Long, ms: Long) {
        synchronized(lock) {
            if (ms <= 0L || bytes < 0L) return@synchronized
            val state = states[road.ordinal]
            if (!state.up) return@synchronized
            val rate = bytes.toDouble() * 1000.0 / ms.toDouble()
            val prev = state.measured
            state.measured = if (prev == null) rate else EWMA_NEW * rate + EWMA_OLD * prev
            evaluate(now())
        }
    }

    fun speed(road: Road): Double = synchronized(lock) {
        effectiveSpeed(road, now())
    }

    fun tick() {
        synchronized(lock) {
            evaluate(now())
        }
    }

    private fun evaluate(t: Long) {
        var best: Road? = null
        var bestSpeed = Double.NEGATIVE_INFINITY
        var curSpeed = 0.0
        val cur = selected

        for (road in Road.entries) {
            if (!states[road.ordinal].up) continue
            val s = effectiveSpeed(road, t)
            if (road == cur) {
                curSpeed = s
            }
            if (best == null || s > bestSpeed) {
                best = road
                bestSpeed = s
            }
        }

        if (best == null) {
            selected = null
            return
        }

        if (cur == null || !states[cur.ordinal].up) {
            selected = best
            lastSwitchAt = t
            return
        }

        if (best == cur) return

        if (bestSpeed >= gain * curSpeed && t - lastSwitchAt >= hold) {
            selected = best
            lastSwitchAt = t
        }
    }

    private fun effectiveSpeed(road: Road, t: Long): Double {
        val state = states[road.ordinal]
        val base = state.measured ?: defaultSpeed(road)
        pruneDowns(state, t)
        return if (state.downs.size >= FLAP_COUNT) base * 0.5 else base
    }

    private fun pruneDowns(state: State, t: Long) {
        while (state.downs.isNotEmpty() && t - state.downs.first() >= FLAP_WINDOW_MS) {
            state.downs.removeFirst()
        }
    }

    private companion object {
        const val EWMA_NEW = 0.3
        const val EWMA_OLD = 0.7
        const val FLAP_WINDOW_MS = 60_000L
        const val FLAP_COUNT = 3

        fun defaultSpeed(road: Road): Double = when (road) {
            Road.Cable -> 30e6
            Road.Lan -> 25e6
            Road.Direct -> 25e6
            Road.Nearby -> 8e6
        }
    }
}
