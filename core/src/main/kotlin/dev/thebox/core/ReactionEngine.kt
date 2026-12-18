package dev.thebox.core

import kotlin.math.max
import kotlin.random.Random

/**
 * Cellular sandbox reactions. Temperatures and rates are stylized game values,
 * not a predictive chemistry model.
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
        for (i in state.size - 1 downTo 0) {
            val id = state.materialIds[i]
            when (id) {
                waterId -> {
                    if (state.temperatures[i] >= evaporationTemperature && registry[steamId] != null) {
                        change(state, i, steamId)
                    } else if (state.temperatures[i] <= 0f && registry[iceId] != null) {
                        change(state, i, iceId)
                    } else {
                        reactAt(state, i)
                    }
                }
                10, 11, 14 -> reactAt(state, i)
                steamId -> if (state.temperatures[i] < 92f) change(state, i, waterId)
                iceId -> if (state.temperatures[i] > 0f) change(state, i, waterId)
                fireId -> processFire(state, i)
                32 -> {
                    state.temperatures[i] = max(state.temperatures[i], 1100f)
                    heatFuelAroundLava(state, i)
                    reactAt(state, i)
                }
                smokeId, 170 -> {
                    state.ages[i]++
                    if (state.ages[i] > 150) clear(state, i)
                }
                156 -> if (state.temperatures[i] > -78f) change(state, i, 135)
                166 -> if (state.temperatures[i] > -196f) change(state, i, 139)
                157 -> if (state.temperatures[i] > 58f) change(state, i, 46)
                158 -> if (state.temperatures[i] > 62f) change(state, i, 46)
                46 -> if (state.temperatures[i] < 48f) change(state, i, 158)
                165 -> if (state.temperatures[i] < 700f) change(state, i, 59)
                71 -> if (state.temperatures[i] > 0f) change(state, i, waterId)
                56 -> if (state.temperatures[i] >= 1400f) change(state, i, 50)
                50 -> if (state.temperatures[i] < 900f) change(state, i, 56)
                57 -> if (state.temperatures[i] >= 1538f) change(state, i, 165)
                58 -> if (state.temperatures[i] >= 1085f) change(state, i, 165)
                59 -> if (state.temperatures[i] >= 1538f) change(state, i, 165)
                60 -> if (state.temperatures[i] >= 1064f) change(state, i, 165)
                79 -> if (state.temperatures[i] >= 1668f) change(state, i, 165)
                81 -> if (state.temperatures[i] >= 660f) change(state, i, 165)
                144 -> if (state.temperatures[i] >= 420f) change(state, i, 165)
                145 -> if (state.temperatures[i] >= 327f) change(state, i, 165)
                146 -> if (state.temperatures[i] >= 1455f) change(state, i, 165)
                147 -> if (state.temperatures[i] >= 232f) change(state, i, 165)
                148 -> if (state.temperatures[i] >= 950f) change(state, i, 165)
                149 -> if (state.temperatures[i] >= 930f) change(state, i, 165)
                else -> {
                    if (id == 129 || id == 32) reactAt(state, i)
                    processPhaseChange(state, i)
                    processFuel(state, i)
                }
            }
        }
    }

    /**
     * Explicit phase transitions for materials with a represented counterpart.
     * Thresholds are gameplay approximations, not laboratory-grade thermodynamics.
     */
    private fun processPhaseChange(s: MaterialState, i: Int) {
        val id = s.materialIds[i]
        val temperature = s.temperatures[i]
        when (id) {
            157, 158 -> if (temperature > 60f) change(s, i, 46)
            46 -> if (temperature < 48f) change(s, i, 158)
            156 -> if (temperature > -78f) change(s, i, 135)
            166 -> if (temperature > -196f) change(s, i, 139)
            63 -> if (temperature > 180f) change(s, i, 88)
            64 -> if (temperature > 170f) change(s, i, 88)
        }
    }

    /**
     * Fuel stays visible while it heats and burns. Its age is the burn progress;
     * the cell becomes ash only after sustained exposure above its ignition point.
     */
    private fun processFuel(s: MaterialState, i: Int) {
        val id = s.materialIds[i]
        if (id !in flammable.indices || !flammable[id] || isFireSuppressed(s, i)) return
        val lavaHeat = adjacentIndex(s, i, 32) >= 0
        if (lavaHeat) s.temperatures[i] = max(s.temperatures[i], ignition[id] + 8f)
        if (s.temperatures[i] < ignition[id]) {
            // Cooling below ignition pauses the burn progression rather than deleting fuel.
            s.ages[i] = (s.ages[i] - 1).coerceAtLeast(0)
            return
        }

        s.ages[i]++
        if (s.ages[i] == 1) emitFlame(s, i)
        if (s.ages[i] % 3 == 0) emitSmoke(s, i % s.width, i / s.width, s.temperatures[i])
        val burnDuration = when {
            id == woodId -> 55
            id == 126 || id == 127 || id == 128 || id == 136 || id == 137 -> 24
            id == 157 || id == 158 -> 38
            else -> 42
        }
        if (s.ages[i] >= burnDuration) {
            val x = i % s.width
            val y = i / s.width
            change(s, i, if (registry[8] != null) 8 else 0)
            s.temperatures[i] = max(100f, s.temperatures[i] * 0.72f)
            emitSmoke(s, x, y, s.temperatures[i])
        }
    }

    private fun processFire(s: MaterialState, i: Int) {
        s.ages[i]++
        s.temperatures[i] = max(s.temperatures[i], 800f)
        val x = i % s.width
        val y = i / s.width
        heatNeighbours(s, i)
        // A flame is a moving plume, not a static painted tile. Spawn a few
        // independent flame cells above and diagonally above the hot core.
        if (s.ages[i] % 7 == 0) emitFlame(s, i)

        val water = adjacentIndex(s, i, waterId)
        if (water >= 0) {
            change(s, water, steamId)
            s.temperatures[water] = max(s.temperatures[water], 100f)
            change(s, i, smokeId)
            s.temperatures[i] = 100f
            return
        }

        if (isFireSuppressed(s, i)) {
            change(s, i, smokeId)
            s.temperatures[i] = 80f
            return
        }

        // Flames are short-lived heat sources. Fuel is ignited by reaching its
        // own temperature threshold; it is never replaced by a flame instantly.
        val lifetime = max(36, fireLifetimeTicks * 3)
        if (s.ages[i] >= lifetime) {
            change(s, i, smokeId)
            s.temperatures[i] = 90f
            emitSmoke(s, x, y, 100f)
        }
    }

    private fun emitFlame(s: MaterialState, i: Int) {
        val x = i % s.width
        val y = i / s.width
        if (y == 0) return
        val candidates = intArrayOf(
            (y - 1) * s.width + x,
            if (x > 0) (y - 1) * s.width + x - 1 else -1,
            if (x + 1 < s.width) (y - 1) * s.width + x + 1 else -1
        )
        val target = candidates.filter { it >= 0 && s.materialIds[it] == 0 }.randomOrNull(random) ?: return
        if (random.nextFloat() < 0.08f) {
            s.materialIds[target] = fireId
            s.temperatures[target] = 760f + random.nextInt(0, 180)
            s.ages[target] = 0
        }
    }

    private fun heatFuelAroundLava(s: MaterialState, lavaIndex: Int) {
        for (n in neighborIndices(s, lavaIndex)) {
            val id = s.materialIds[n]
            if (id in flammable.indices && flammable[id]) {
                s.temperatures[n] = max(s.temperatures[n], ignition[id] + 12f)
            }
        }
    }

    private fun emitSmoke(s: MaterialState, x: Int, y: Int, temperature: Float) {
        if (y <= 0) return
        val above = (y - 1) * s.width + x
        if (s.materialIds[above] == 0) {
            s.materialIds[above] = smokeId
            s.temperatures[above] = max(90f, temperature * 0.5f)
            s.ages[above] = 0
        }
    }

    private fun isFireSuppressed(s: MaterialState, i: Int): Boolean =
        neighborIndices(s, i).any { s.materialIds[it] == 135 || s.materialIds[it] == 163 || s.materialIds[it] == 169 }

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
            if ((id == waterId && other == 10) || (id == 10 && other == waterId)) {
                change(s, i, 39); change(s, n, 39)
                return
            }
            if ((id == waterId && other == 11) || (id == 11 && other == waterId)) {
                change(s, i, 44); change(s, n, 44)
                return
            }
            if ((id == waterId && other == 14) || (id == 14 && other == waterId)) {
                change(s, i, 53); change(s, n, 53)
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

    private fun heatNeighbours(s: MaterialState, i: Int) {
        val source = s.temperatures[i]
        for (n in neighborIndices(s, i)) {
            val id = s.materialIds[n]
            if (id == 0) continue
            val capacity = heatCapacity.getOrElse(id) { 1f }.coerceAtLeast(0.1f)
            val difference = source - s.temperatures[n]
            val transfer = (difference * 0.035f / capacity).coerceIn(0f, 18f)
            s.temperatures[n] += transfer
        }
    }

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

    private fun clear(s: MaterialState, i: Int) {
        s.materialIds[i] = 0
        s.temperatures[i] = 20f
        s.ages[i] = 0
    }
}
