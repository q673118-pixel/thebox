package dev.thebox.core

import kotlin.math.max

class ReactionEngine(
    private val registry: MaterialRegistry,
    private val waterId: Int = 3,
    private val steamId: Int = 4,
    private val woodId: Int = 5,
    private val fireId: Int = 6,
    private val iceId: Int = 55,
    private val smokeId: Int = 88,
    private val evaporationTemperature: Float = 100f,
    private val fireLifetimeTicks: Int = 18
) {
    fun step(state: MaterialState) {
        for (y in 0 until state.height) for (x in 0 until state.width) {
            val i = y * state.width + x
            when (state.materialIds[i]) {
                waterId -> {
                    if (state.temperatures[i] >= evaporationTemperature && registry[steamId] != null) {
                        state.materialIds[i] = steamId
                    } else if (state.temperatures[i] <= 0f && registry[iceId] != null) {
                        state.materialIds[i] = iceId
                    }
                }
                steamId -> if (state.temperatures[i] < 92f) state.materialIds[i] = waterId
                iceId -> if (state.temperatures[i] > 0f) state.materialIds[i] = waterId
                fireId -> {
                    state.ages[i]++
                    heatNeighbours(state, x, y)
                    if (hasAdjacentWater(state, x, y)) {
                        state.materialIds[i] = steamId
                        state.temperatures[i] = max(state.temperatures[i], 100f)
                        state.ages[i] = 0
                    } else if (state.ages[i] >= fireLifetimeTicks) {
                        state.materialIds[i] = smokeId
                        state.ages[i] = 0
                    }
                }
                else -> {
                    val material = registry[state.materialIds[i]] ?: continue
                    if (material.flammable &&
                        (state.temperatures[i] >= material.ignitionTemperature || hasAdjacentFire(state, x, y))) {
                        state.materialIds[i] = fireId
                        state.temperatures[i] = max(state.temperatures[i], material.ignitionTemperature + 180f)
                        state.ages[i] = 0
                    }
                }
            }
        }
    }

    private fun hasAdjacentFire(s: MaterialState, x: Int, y: Int): Boolean =
        adjacentIndices(s, x, y).any { s.materialIds[it] == fireId }

    private fun hasAdjacentWater(s: MaterialState, x: Int, y: Int): Boolean =
        adjacentIndices(s, x, y).any { s.materialIds[it] == waterId }

    private fun heatNeighbours(s: MaterialState, x: Int, y: Int) {
        adjacentIndices(s, x, y).forEach { i ->
            if (s.materialIds[i] != 0) s.temperatures[i] = max(s.temperatures[i], 20f) + 8f
        }
    }

    private fun adjacentIndices(s: MaterialState, x: Int, y: Int): List<Int> = buildList(4) {
        if (x > 0) add(s.index(x - 1, y))
        if (x + 1 < s.width) add(s.index(x + 1, y))
        if (y > 0) add(s.index(x, y - 1))
        if (y + 1 < s.height) add(s.index(x, y + 1))
    }
}
