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
        val w = state.width
        for (y in 0 until state.height) for (x in 0 until w) {
            val i = y * w + x
            when (state.materialIds[i]) {
                waterId -> {
                    if (state.temperatures[i] >= evaporationTemperature && registry[steamId] != null)
                        state.materialIds[i] = steamId
                    else if (state.temperatures[i] <= 0f && registry[iceId] != null)
                        state.materialIds[i] = iceId
                }
                steamId -> if (state.temperatures[i] < 92f) state.materialIds[i] = waterId
                iceId -> if (state.temperatures[i] > 0f) state.materialIds[i] = waterId
                fireId -> {
                    state.ages[i]++
                    heatNeighbours(state, x, y)
                    if (hasAdjacent(state, x, y, waterId)) {
                        state.materialIds[i] = steamId
                        state.temperatures[i] = max(state.temperatures[i], 100f)
                        state.ages[i] = 0
                    } else if (state.ages[i] >= fireLifetimeTicks) {
                        state.materialIds[i] = smokeId
                        state.ages[i] = 0
                    }
                }
                else -> {
                    if (state.materialIds[i] == 129 || state.materialIds[i] == 32) {
                        reactAt(state, x, y)
                    }
                    val material = registry[state.materialIds[i]] ?: continue
                    if (material.flammable &&
                        (state.temperatures[i] >= material.ignitionTemperature || hasAdjacent(state, x, y, fireId))) {
                        state.materialIds[i] = fireId
                        state.temperatures[i] = max(state.temperatures[i], material.ignitionTemperature + 180f)
                        state.ages[i] = 0
                    }
                }
            }
        }
    }


    /** Small explicit game-reaction table; this is not a real-chemistry solver. */
    private fun reactAt(s: MaterialState, x: Int, y: Int) {
        val w = s.width
        val i = y * w + x
        val id = s.materialIds[i]
        val neighbours = intArrayOf(
            if (x > 0) i - 1 else -1,
            if (x + 1 < w) i + 1 else -1,
            if (y > 0) i - w else -1,
            if (y + 1 < s.height) i + w else -1
        )
        for (n in neighbours) {
            if (n < 0) continue
            val other = s.materialIds[n]
            if (id == 129 && other == 130) {
                // Acid/alkali neutralization: both cells become warm water.
                s.materialIds[i] = waterId
                s.materialIds[n] = waterId
                s.temperatures[i] = max(s.temperatures[i], 45f)
                s.temperatures[n] = max(s.temperatures[n], 45f)
                return
            }
            if ((id == 32 && other == waterId) || (id == waterId && other == 32)) {
                // Lava/water contact: steam and a cooled solidified surface.
                val lavaIndex = if (id == 32) i else n
                val waterIndex = if (id == waterId) i else n
                s.materialIds[lavaIndex] = 66 // obsidian
                s.materialIds[waterIndex] = steamId
                s.temperatures[lavaIndex] = max(s.temperatures[lavaIndex], 180f)
                s.temperatures[waterIndex] = max(s.temperatures[waterIndex], 100f)
                return
            }
        }
    }

    private fun hasAdjacent(s: MaterialState, x: Int, y: Int, id: Int): Boolean {
        val w = s.width
        if (x > 0 && s.materialIds[y * w + x - 1] == id) return true
        if (x + 1 < w && s.materialIds[y * w + x + 1] == id) return true
        if (y > 0 && s.materialIds[(y - 1) * w + x] == id) return true
        if (y + 1 < s.height && s.materialIds[(y + 1) * w + x] == id) return true
        return false
    }

    private fun heatNeighbours(s: MaterialState, x: Int, y: Int) {
        val w = s.width
        if (x > 0) heat(s, y * w + x - 1)
        if (x + 1 < w) heat(s, y * w + x + 1)
        if (y > 0) heat(s, (y - 1) * w + x)
        if (y + 1 < s.height) heat(s, (y + 1) * w + x)
    }

    private fun heat(s: MaterialState, i: Int) {
        if (s.materialIds[i] != 0) s.temperatures[i] = max(s.temperatures[i], 20f) + 8f
    }
}
