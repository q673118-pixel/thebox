package dev.thebox.core

import kotlin.math.max
import kotlin.random.Random

/**
 * Lightweight cellular reaction system. Rules are intentionally stylized for a
 * falling-sand game; they are not a chemical or combustion simulator.
 */
class ReactionEngine(
    private val registry: MaterialRegistry,
    private val waterId: Int = 3,
    private val steamId: Int = 4,
    private val woodId: Int = 5,
    private val fireId: Int = 6,
    private val iceId: Int = 55,
    private val smokeId: Int = 88,
    private val evaporationTemperature: Float = 100f,
    private val fireLifetimeTicks: Int = 18,
    private val random: Random = Random.Default
) {
    private val definitions = registry.all()
    private val flammable = BooleanArray((definitions.maxOfOrNull { it.id } ?: 0) + 1)
    private val ignition = FloatArray(flammable.size) { Float.POSITIVE_INFINITY }
    private val heatCapacity = FloatArray(flammable.size) { 1f }

    init {
        definitions.forEach { material ->
            flammable[material.id] = material.flammable
            ignition[material.id] = material.ignitionTemperature
            heatCapacity[material.id] = material.heatCapacity
        }
    }

    fun step(state: MaterialState) {
        // Reverse scan keeps newly-created products from being processed repeatedly
        // during the same simulation tick.
        for (i in state.size - 1 downTo 0) {
            val id = state.materialIds[i]
            when (id) {
                waterId -> {
                    if (state.temperatures[i] >= evaporationTemperature && registry[steamId] != null) {
                        state.materialIds[i] = steamId
                        state.ages[i] = 0
                    } else if (state.temperatures[i] <= 0f && registry[iceId] != null) {
                        state.materialIds[i] = iceId
                        state.ages[i] = 0
                    }
                }
                steamId -> if (state.temperatures[i] < 92f) {
                    state.materialIds[i] = waterId
                    state.ages[i] = 0
                }
                iceId -> if (state.temperatures[i] > 0f) {
                    state.materialIds[i] = waterId
                    state.ages[i] = 0
                }
                fireId -> processFire(state, i)
                smokeId -> {
                    state.ages[i]++
                    if (state.ages[i] > 150) {
                        state.materialIds[i] = 0
                        state.temperatures[i] = 20f
                        state.ages[i] = 0
                    }
                }
                156 -> { // Dry ice: sublimates into carbon dioxide.
                    if (state.temperatures[i] > -78f) change(state, i, 135)
                }
                166 -> { // Liquid nitrogen warms into nitrogen gas.
                    if (state.temperatures[i] > -196f) change(state, i, 139)
                }
                157 -> { // Paraffin softens/melts.
                    if (state.temperatures[i] > 58f) change(state, i, 46)
                }
                158 -> { // Wax melts.
                    if (state.temperatures[i] > 62f) change(state, i, 46)
                }
                46 -> if (state.temperatures[i] < 48f) change(state, i, 158)
                165 -> { // Molten metal solidifies as it cools.
                    if (state.temperatures[i] < 700f) change(state, i, 59)
                }
                else -> {
                    if (id == 129 || id == 32) reactAt(state, i)
                    val current = state.materialIds[i]
                    if (current in flammable.indices && flammable[current] &&
                        (state.temperatures[i] >= ignition[current] || hasAdjacent(state, i, fireId)) &&
                        !isFireSuppressed(state, i)) {
                        // Ignition starts a sustained flame cell. The original fuel is
                        // consumed gradually by the flame lifetime rather than instantly.
                        state.materialIds[i] = fireId
                        state.temperatures[i] = max(state.temperatures[i], 800f)
                        state.ages[i] = 0
                    }
                }
            }
        }
    }

    private fun processFire(s: MaterialState, i: Int) {
        s.ages[i]++
        s.temperatures[i] = max(s.temperatures[i], 800f)
        val x = i % s.width
        val y = i / s.width

        // Flames heat a wider cross-shaped neighborhood; thermal conduction
        // then distributes energy through the rest of the scene.
        heatNeighbours(s, x, y)
        val water = adjacentIndex(s, i, waterId)
        if (water >= 0) {
            change(s, water, steamId)
            s.temperatures[water] = max(s.temperatures[water], 100f)
            // A wet flame is extinguished and leaves a short-lived smoke puff.
            change(s, i, smokeId)
            s.ages[i] = 0
            return
        }

        // CO2, inert gas and foam act as simple game extinguishers.
        if (isFireSuppressed(s, i)) {
            finishFlame(s, i, leaveAsh = false)
            return
        }

        // A flame can ignite adjacent fuel, but only if it has warmed sufficiently.
        // The probability creates an irregular, non-instantaneous fire front.
        val neighbors = neighborIndices(s, i)
        for (n in neighbors) {
            val targetId = s.materialIds[n]
            if (targetId in flammable.indices && flammable[targetId] &&
                s.temperatures[n] >= ignition[targetId] * 0.62f &&
                random.nextFloat() < 0.42f) {
                s.materialIds[n] = fireId
                s.temperatures[n] = max(s.temperatures[n], 800f)
                s.ages[n] = 0
            }
        }

        val lifetime = max(30, fireLifetimeTicks * 3)
        if (s.ages[i] >= lifetime) finishFlame(s, i, leaveAsh = true)
    }

    private fun finishFlame(s: MaterialState, i: Int, leaveAsh: Boolean) {
        val x = i % s.width
        val y = i / s.width
        if (leaveAsh && registry[8] != null) {
            s.materialIds[i] = 8 // ash residue
            s.temperatures[i] = max(120f, s.temperatures[i] * 0.35f)
            s.ages[i] = 0
        } else {
            s.materialIds[i] = 0
            s.temperatures[i] = 20f
            s.ages[i] = 0
        }
        // Smoke is emitted above the burning point when that cell is empty.
        if (y > 0) {
            val above = i - s.width
            if (s.materialIds[above] == 0) {
                s.materialIds[above] = smokeId
                s.temperatures[above] = max(90f, s.temperatures[i] * 0.5f)
                s.ages[above] = 0
            }
        }
    }

    private fun isFireSuppressed(s: MaterialState, i: Int): Boolean {
        for (n in neighborIndices(s, i)) {
            when (s.materialIds[n]) {
                135, 163, 169 -> return true // carbon dioxide, foam, inert gas
            }
        }
        return false
    }

    private fun reactAt(s: MaterialState, i: Int) {
        val id = s.materialIds[i]
        for (n in neighborIndices(s, i)) {
            val other = s.materialIds[n]
            if (id == 129 && other == 130) {
                change(s, i, waterId); change(s, n, waterId)
                s.temperatures[i] = max(s.temperatures[i], 45f)
                s.temperatures[n] = max(s.temperatures[n], 45f)
                return
            }
            if ((id == 32 && other == waterId) || (id == waterId && other == 32)) {
                val lava = if (id == 32) i else n
                val water = if (id == waterId) i else n
                change(s, lava, 66)
                change(s, water, steamId)
                s.temperatures[lava] = max(s.temperatures[lava], 180f)
                s.temperatures[water] = max(s.temperatures[water], 100f)
                return
            }
        }
    }

    private fun heatNeighbours(s: MaterialState, x: Int, y: Int) {
        val source = s.temperatures[y * s.width + x]
        val i = y * s.width + x
        for (n in neighborIndices(s, i)) {
            val id = s.materialIds[n]
            if (id == 0) continue
            val capacity = heatCapacity.getOrElse(id) { 1f }.coerceAtLeast(0.1f)
            val difference = source - s.temperatures[n]
            s.temperatures[n] += (difference * 0.035f / capacity).coerceIn(0f, 18f)
        }
    }

    private fun hasAdjacent(s: MaterialState, i: Int, id: Int): Boolean =
        adjacentIndex(s, i, id) >= 0

    private fun adjacentIndex(s: MaterialState, i: Int, id: Int): Int =
        neighborIndices(s, i).firstOrNull { s.materialIds[it] == id } ?: -1

    private fun neighborIndices(s: MaterialState, i: Int): IntArray {
        val x = i % s.width
        val y = i / s.width
        val result = IntArray(4)
        var count = 0
        if (x > 0) result[count++] = i - 1
        if (x + 1 < s.width) result[count++] = i + 1
        if (y > 0) result[count++] = i - s.width
        if (y + 1 < s.height) result[count++] = i + s.width
        return result.copyOf(count)
    }

    private fun change(s: MaterialState, i: Int, id: Int) {
        s.materialIds[i] = id
        s.ages[i] = 0
    }
}
