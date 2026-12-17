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
    private val materialDefinitions = registry.all()
    private val flammable = BooleanArray((materialDefinitions.maxOfOrNull { it.id } ?: 0) + 1)
    private val ignition = FloatArray(flammable.size) { Float.POSITIVE_INFINITY }
    private val heatCapacity = FloatArray(flammable.size) { 1f }

    init {
        materialDefinitions.forEach { material ->
            flammable[material.id] = material.flammable
            ignition[material.id] = material.ignitionTemperature
            heatCapacity[material.id] = material.heatCapacity
        }
    }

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
                    // A painted flame is a real heat source in the simulation, not a cold orange cell.
                    state.temperatures[i] = max(state.temperatures[i], 800f)
                    heatNeighbours(state, x, y)
                    val waterIndex = adjacentIndex(state, x, y, waterId)
                    if (waterIndex >= 0) {
                        state.materialIds[waterIndex] = steamId
                        state.temperatures[waterIndex] = max(state.temperatures[waterIndex], 100f)
                        state.ages[waterIndex] = 0
                        state.materialIds[i] = smokeId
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
                    val materialId = state.materialIds[i]
                    if (materialId in flammable.indices && flammable[materialId] &&
                        (state.temperatures[i] >= ignition[materialId] || hasAdjacent(state, x, y, fireId))) {
                        state.materialIds[i] = fireId
                        state.temperatures[i] = max(state.temperatures[i], 800f)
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

    private fun hasAdjacent(s: MaterialState, x: Int, y: Int, id: Int): Boolean =
        adjacentIndex(s, x, y, id) >= 0

    private fun adjacentIndex(s: MaterialState, x: Int, y: Int, id: Int): Int {
        val w = s.width
        if (x > 0 && s.materialIds[y * w + x - 1] == id) return y * w + x - 1
        if (x + 1 < w && s.materialIds[y * w + x + 1] == id) return y * w + x + 1
        if (y > 0 && s.materialIds[(y - 1) * w + x] == id) return (y - 1) * w + x
        if (y + 1 < s.height && s.materialIds[(y + 1) * w + x] == id) return (y + 1) * w + x
        return -1
    }

    private fun heatNeighbours(s: MaterialState, x: Int, y: Int) {
        val w = s.width
        val source = s.temperatures[y * w + x]
        if (x > 0) transferFireHeat(s, y * w + x - 1, source)
        if (x + 1 < w) transferFireHeat(s, y * w + x + 1, source)
        if (y > 0) transferFireHeat(s, (y - 1) * w + x, source)
        if (y + 1 < s.height) transferFireHeat(s, (y + 1) * w + x, source)
    }

    private fun transferFireHeat(s: MaterialState, index: Int, sourceTemperature: Float) {
        val id = s.materialIds[index]
        if (id == 0) return
        val capacity = heatCapacity.getOrElse(id) { 1f }.coerceAtLeast(0.1f)
        val difference = sourceTemperature - s.temperatures[index]
        // Heat transfer is gradual and slower for materials with larger heat capacity.
        val rise = (difference * 0.025f / capacity).coerceIn(0f, 24f)
        s.temperatures[index] += rise
    }
}
