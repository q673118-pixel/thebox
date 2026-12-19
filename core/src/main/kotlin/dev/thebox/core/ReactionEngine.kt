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
    private val phase = IntArray(flammable.size) { -1 }

    private data class FuelProfile(
        val ignition: Float,
        val burnTicks: Int,
        val smokeEvery: Int = 12,
        val residueId: Int = 0,
        val charAfterTicks: Int = 0,
        val flameChance: Float = 0.24f,
        val burnTemperature: Float = 620f
    )

    // Profiles are intentionally material-specific. Values are game-scale
    // parameters, not laboratory ignition temperatures or fire predictions.
    private val fuelProfiles = mapOf(
        5 to FuelProfile(300f, 92, residueId = 28, charAfterTicks = 34, flameChance = 0.32f), // wood -> charcoal
        26 to FuelProfile(300f, 42, residueId = 8, flameChance = 0.18f), // seeds
        16 to FuelProfile(340f, 110, residueId = 8, flameChance = 0.12f, burnTemperature = 720f), // coal
        17 to FuelProfile(230f, 30, residueId = 0, flameChance = 0.18f), // sulfur: no ash
        27 to FuelProfile(280f, 24, residueId = 8, flameChance = 0.42f), // sawdust
        28 to FuelProfile(340f, 100, residueId = 8, flameChance = 0.08f, burnTemperature = 760f), // charcoal
        72 to FuelProfile(340f, 120, residueId = 8, flameChance = 0.08f, burnTemperature = 760f), // coal block
        31 to FuelProfile(260f, 72, residueId = 0, flameChance = 0.42f, burnTemperature = 690f), // oil
        46 to FuelProfile(210f, 65, residueId = 0, flameChance = 0.18f), // soft wax
        47 to FuelProfile(280f, 90, residueId = 28, flameChance = 0.2f), // resin
        63 to FuelProfile(320f, 100, residueId = 28, flameChance = 0.16f), // rubber
        64 to FuelProfile(320f, 82, residueId = 0, flameChance = 0.18f), // plastic
        74 to FuelProfile(230f, 58, residueId = 8, flameChance = 0.36f), // cardboard
        75 to FuelProfile(230f, 36, residueId = 8, flameChance = 0.44f), // paper
        82 to FuelProfile(250f, 74, residueId = 28, flameChance = 0.24f), // fabric
        83 to FuelProfile(270f, 88, residueId = 28, charAfterTicks = 42, flameChance = 0.2f), // bark
        84 to FuelProfile(250f, 30, residueId = 8, flameChance = 0.42f), // leaves
        85 to FuelProfile(250f, 38, residueId = 8, flameChance = 0.3f), // moss
        126 to FuelProfile(250f, 72, residueId = 0, flameChance = 0.42f), // crude oil
        127 to FuelProfile(230f, 32, residueId = 0, flameChance = 0.55f), // gasoline
        128 to FuelProfile(260f, 34, residueId = 0, flameChance = 0.42f), // alcohol
        136 to FuelProfile(300f, 26, residueId = 0, flameChance = 0.48f), // methane
        137 to FuelProfile(290f, 30, residueId = 0, flameChance = 0.48f), // propane
        151 to FuelProfile(310f, 92, residueId = 8, flameChance = 0.08f, burnTemperature = 760f), // coke
        157 to FuelProfile(220f, 65, residueId = 0, flameChance = 0.18f), // paraffin
        158 to FuelProfile(210f, 65, residueId = 0, flameChance = 0.18f), // wax
        159 to FuelProfile(280f, 86, residueId = 28, flameChance = 0.14f), // leather
        160 to FuelProfile(250f, 58, residueId = 8, flameChance = 0.24f), // wool
        161 to FuelProfile(260f, 88, residueId = 28, charAfterTicks = 36, flameChance = 0.28f), // bamboo
        162 to FuelProfile(230f, 30, residueId = 8, flameChance = 0.4f) // paper pulp
    )

    init {
        definitions.forEach { material ->
            flammable[material.id] = material.flammable
            ignition[material.id] = material.ignitionTemperature
            heatCapacity[material.id] = material.heatCapacity
            phase[material.id] = material.phase.ordinal
        }
    }

    fun step(state: MaterialState) {
        // Clear the per-tick movement marker before processing existing pixels.
        // Newly emitted/moved pixels are marked so scan order cannot move them twice.
        val particleChunkCount = state.activeChunkCount
        for (position in particleChunkCount - 1 downTo 0) {
            val chunk = state.activeChunkIndexAt(position)
            for (y in state.chunkEndY(chunk) - 1 downTo state.chunkStartY(chunk)) {
                val row = y * state.width
                for (x in state.chunkEndX(chunk) - 1 downTo state.chunkStartX(chunk)) {
                    val index = row + x
                    if (state.materialIds[index] == 186 && (state.ages[index] and URANIUM_MOVE_MARKER) != 0) {
                        state.ages[index] = state.ages[index] and URANIUM_MOVE_MARKER.inv()
                    }
                }
            }
        }
        // Reactions only need to visit chunks containing material. The count is
        // snapshotted so cells emitted during this pass are processed next tick.
        val activeCount = state.activeChunkCount
        for (chunkPosition in activeCount - 1 downTo 0) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            val startX = state.chunkStartX(chunk)
            val endX = state.chunkEndX(chunk)
            val startY = state.chunkStartY(chunk)
            val endY = state.chunkEndY(chunk)
            for (y in endY - 1 downTo startY) {
                val row = y * state.width
                for (x in endX - 1 downTo startX) {
                    val i = row + x
                    val id = state.materialIds[i]
                when (id) {
                    121 -> heatUranium(state, i)
                    179 -> processMoltenUranium(state, i)
                    186 -> if ((state.ages[i] and URANIUM_MOVE_MARKER) == 0) processUraniumParticle(state, i)
                    180 -> if (hasAdjacentWater(state, i)) { /* remains solid */ }
                    waterId -> processWater(state, i)
                    10, 11, 14 -> reactAt(state, i)
                    steamId -> processSteam(state, i)
                    iceId -> if (state.temperatures[i] > 0f) change(state, i, waterId)
                    fireId -> processFire(state, i)
                    32 -> {
                        val lavaTemperature = max(state.temperatures[i], 1100f)
                        if (lavaTemperature != state.temperatures[i]) {
                            state.temperatures[i] = lavaTemperature
                            state.markDirty()
                        }
                        heatFuelAroundLava(state, i)
                        reactAt(state, i)
                    }
                    smokeId, 170 -> {
                        state.ages[i]++
                        state.markDirty()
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
        }
    }


    /**
     * Uranium is a stylized, self-heating game material. The value is deliberately
     * bounded and only drives the sandbox heat-transfer loop.
     */
    private fun heatUranium(s: MaterialState, i: Int) {
        if (hasAdjacentWater(s, i) || hasAdjacentCoolingFlow(s, i)) {
            if (s.ages[i] != 0) { s.ages[i] = 0; s.markDirty() }
            s.temperatures[i] = (s.temperatures[i] - 1.2f).coerceAtLeast(20f)
            s.markDirty()
            return
        }
        if (hasAdjacentSteamGenerator(s, i)) {
            // The coupled steam-generator path is a heat sink. Keep the fuel
            // stable while allowing heat to enter the generator and water via
            // ThermalEngine; do not replace that transfer with a timer.
            s.ages[i] = 0
            s.temperatures[i] = (s.temperatures[i] + 3.5f).coerceAtMost(220f)
            s.markDirty()
            heatNeighbours(s, i)
            return
        }
        s.ages[i] = (s.ages[i] + 1).coerceAtMost(100)
        val progress = s.ages[i]
        val next = (s.temperatures[i] + 0.35f).coerceAtMost(220f)
        if (next != s.temperatures[i]) s.temperatures[i] = next
        s.markDirty()
        heatNeighbours(s, i)
        // At the default 20 Hz, 100 ticks = 5 seconds.
        if (progress >= 100) {
            change(s, i, 179) // molten uranium (game material)
            s.ages[i] = 0
            s.temperatures[i] = 220f
        }
    }

    private fun processMoltenUranium(s: MaterialState, i: Int) {
        if (isCooledByWaterOrFlow(s, i)) {
            change(s, i, 180) // cooled, solidified uranium
            s.temperatures[i] = 45f
            return
        }

        s.ages[i]++
        s.markDirty()
        if (s.ages[i] < 1) return

        // A stylized game-only particle event: emit a growing stream of
        // independent pixels, then retire the source. No real-world blast
        // physics or energy calculations are represented here.
        val elapsed = s.ages[i] - 1
        if (elapsed <= 24 && elapsed % 1 == 0) {
            repeat(8) { direction ->
                // Emit one pixel along each octant so particles radiate away
                // from the source instead of randomly walking back into it.
                val x = i % s.width + URANIUM_DX[direction]
                val y = i / s.width + URANIUM_DY[direction]
                if (x in 0 until s.width && y in 0 until s.height) {
                    val at = y * s.width + x
                    if (s.materialIds[at] != 186) {
                        s.materialIds[at] = 186
                        s.temperatures[at] = 900f
                        s.ages[at] = URANIUM_MOVE_MARKER or direction
                        s.markActive(at)
                        s.markDirty()
                    }
                }
            }
        }

        if (elapsed > 48) clear(s, i)
    }

    /**
     * A particle lives for 100 simulation ticks (5 seconds at default 20 Hz).
     * It advances one cell per tick, fades gradually, and reflects at
     * scene edges so small test scenes do not truncate its lifetime.
     */
    private fun processUraniumParticle(s: MaterialState, i: Int) {
        val packed = s.ages[i] and URANIUM_MOVE_MARKER.inv()
        var direction = packed and 7
        val lifetime = packed ushr 3
        if (lifetime >= URANIUM_PARTICLE_LIFETIME_TICKS) {
            clear(s, i)
            return
        }

        val nextLifetime = lifetime + 1
        s.ages[i] = (nextLifetime shl 3) or direction
        s.temperatures[i] = (900f * (1f - nextLifetime.toFloat() /
            URANIUM_PARTICLE_LIFETIME_TICKS)).coerceAtLeast(20f)
        s.markDirty()
        if (nextLifetime % URANIUM_PARTICLE_MOVE_INTERVAL != 0) return

        var current = i
        // Two grid cells per simulation tick: faster arcade-style travel.
        // Each crossed cell is consumed by the moving energy pixel.
        repeat(2) {
            var x = current % s.width + URANIUM_DX[direction]
            var y = current / s.width + URANIUM_DY[direction]
            if (x !in 0 until s.width) {
                direction = URANIUM_REFLECT_X[direction]
                x = current % s.width + URANIUM_DX[direction]
            }
            if (y !in 0 until s.height) {
                direction = URANIUM_REFLECT_Y[direction]
                y = current / s.width + URANIUM_DY[direction]
            }
            if (x !in 0 until s.width || y !in 0 until s.height) return
            val target = y * s.width + x
            if (s.materialIds[target] == 186) {
                clear(s, current)
                return
            }
            s.materialIds[target] = 186
            s.temperatures[target] = s.temperatures[current]
            s.ages[target] = URANIUM_MOVE_MARKER or (nextLifetime shl 3) or direction
            s.materialIds[current] = 0
            s.temperatures[current] = 20f
            s.ages[current] = 0
            s.markActive(target)
            current = target
        }
        s.markDirty()
    }

    private companion object {
        const val URANIUM_MOVE_MARKER = Int.MIN_VALUE
        const val URANIUM_PARTICLE_LIFETIME_TICKS = 100
        const val URANIUM_PARTICLE_MOVE_INTERVAL = 1
        val URANIUM_REFLECT_X = intArrayOf(4, 3, 2, 1, 0, 7, 6, 5)
        val URANIUM_REFLECT_Y = intArrayOf(0, 7, 6, 5, 4, 3, 2, 1)
        val URANIUM_DX = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val URANIUM_DY = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
    }

    private fun hasAdjacentWater(s: MaterialState, i: Int): Boolean =
        adjacentIndex(s, i, waterId) >= 0

    private fun isCooledByWaterOrFlow(s: MaterialState, i: Int): Boolean =
        hasAdjacentWater(s, i) || hasAdjacentCoolingFlow(s, i) ||
            hasAdjacentSteamGenerator(s, i)

    // The steam generator is an abstract gameplay heat sink. It prevents the
    // uranium cell from entering its unrelated meltdown event while supplying
    // the power-cycle simulation with a persistent game heat source.
    private fun hasAdjacentSteamGenerator(s: MaterialState, i: Int): Boolean {
        var found = false
        forEachNeighbor(s, i) { neighbor ->
            if (s.materialIds[neighbor] == 182 &&
                (hasAdjacentWater(s, neighbor) || adjacentIndex(s, neighbor, steamId) >= 0)) found = true
        }
        return found
    }

    private fun hasAdjacentCoolingFlow(s: MaterialState, i: Int): Boolean {
        var flowing = false
        forEachNeighbor(s, i) { neighbor ->
            if (s.materialIds[neighbor] == 178 && s.ages[neighbor] > 0) flowing = true
        }
        return flowing
    }

    private fun countUraniumCluster(s: MaterialState, origin: Int): Int {
        // Count nearby uranium cells in a bounded 25×25 gameplay neighborhood.
        val ox = origin % s.width
        val oy = origin / s.width
        var count = 0
        for (y in max(0, oy - 12)..minOf(s.height - 1, oy + 12)) {
            for (x in max(0, ox - 12)..minOf(s.width - 1, ox + 12)) {
                val id = s.materialIds[y * s.width + x]
                if (id == 121 || id == 179) count++
            }
        }
        return count.coerceAtLeast(1)
    }

    /**
     * Water uses surface evaporation below its boiling point and a short
     * boiling interval above it. Cell ages accumulate phase-change progress;
     * this is a visual cellular approximation, not a CFD/thermodynamic solver.
     */
    private fun processWater(s: MaterialState, i: Int) {
        val temperature = s.temperatures[i]
        if (temperature <= 0f && registry[iceId] != null) {
            change(s, i, iceId)
            return
        }

        if (temperature >= evaporationTemperature && registry[steamId] != null) {
            s.ages[i]++
            s.markDirty()
            if (s.ages[i] >= 5) {
                change(s, i, steamId)
                // Boiling consumes superheat: newly formed vapor starts near
                // the phase boundary instead of retaining arbitrary excess heat.
                s.temperatures[i] = evaporationTemperature
                return
            }
        } else if (temperature > 20f && isExposedToGas(s, i)) {
            s.ages[i]++
            s.markDirty()
            val requiredTicks = (4000f / (temperature - 20f))
                .toInt().coerceIn(40, 800)
            if (s.ages[i] >= requiredTicks && registry[steamId] != null) {
                change(s, i, steamId)
                s.temperatures[i] = (temperature - 15f).coerceAtLeast(20f)
                return
            }
        } else {
            if (s.ages[i] != 0) {
                s.ages[i] = 0
                s.markDirty()
            }
        }

        reactAt(s, i)
    }

    /**
     * Vapor condenses on sufficiently cold material surfaces. It no longer
     * turns back into liquid merely because its temperature is below 92°C.
     */
    private fun processSteam(s: MaterialState, i: Int) {
        if (s.temperatures[i] >= 92f) return
        var coldSurface = false
        forEachNeighbor(s, i) { n ->
            val neighborId = s.materialIds[n]
            if (neighborId > 0 && neighborId < phase.size &&
                (phase[neighborId] == MaterialPhase.SOLID.ordinal ||
                    phase[neighborId] == MaterialPhase.LIQUID.ordinal) &&
                s.temperatures[n] <= 10f) {
                coldSurface = true
            }
        }
        if (coldSurface) change(s, i, waterId)
    }

    private fun isExposedToGas(s: MaterialState, i: Int): Boolean {
        val x = i % s.width
        val y = i / s.width
        if (x == 0 || x == s.width - 1 || y == 0 || y == s.height - 1) return true
        var exposed = false
        forEachNeighbor(s, i) { n ->
            val id = s.materialIds[n]
            if (id == 0 || (id < phase.size && id >= 0 &&
                    phase[id] == MaterialPhase.GAS.ordinal)) exposed = true
        }
        return exposed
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
        }
    }

    /**
     * Material-specific combustion. Fuel is consumed only after sustained
     * heating; residue depends on the material instead of becoming universal ash.
     */
    private fun processFuel(s: MaterialState, i: Int) {
        val id = s.materialIds[i]
        if (id !in flammable.indices || !flammable[id] || isFireSuppressed(s, i)) return
        val profile = fuelProfiles[id] ?: return
        if (s.temperatures[i] < profile.ignition) {
            if (s.ages[i] > 0) {
                s.ages[i]--
                s.markDirty()
            }
            return
        }

        s.temperatures[i] = max(s.temperatures[i], profile.burnTemperature)
        s.ages[i]++
        s.markDirty()
        heatNeighbours(s, i)

        // Smoke is a by-product, not a second expanding material cloud.
        // Emit sparsely and only when the cell above is empty.
        if (s.ages[i] % profile.smokeEvery == 0 && random.nextFloat() < 0.35f) {
            emitSmoke(s, i % s.width, i / s.width, s.temperatures[i])
        }
        if (s.ages[i] % 5 == 0) emitFlame(s, i, profile.flameChance * 0.55f)

        // Cellulose/wood-like fuels pass through a glowing char stage.
        if (profile.charAfterTicks > 0 && s.ages[i] == profile.charAfterTicks) {
            val x = i % s.width
            val y = i / s.width
            change(s, i, profile.residueId)
            s.temperatures[i] = max(520f, s.temperatures[i] * 0.88f)
            emitSmoke(s, x, y, s.temperatures[i])
            return
        }

        if (s.ages[i] >= profile.burnTicks) {
            val x = i % s.width
            val y = i / s.width
            val residue = when {
                profile.residueId == 0 -> 0
                // Paper, leaves and other light fuels leave only a fraction of
                // their original cell as ash in this grid approximation.
                id == 75 || id == 74 || id == 84 || id == 85 || id == 162 || id == 160 ->
                    if (random.nextFloat() < 0.28f) profile.residueId else 0
                else -> profile.residueId
            }
            change(s, i, residue)
            s.temperatures[i] = if (residue == 0) 20f else max(180f, s.temperatures[i] * 0.58f)
            emitSmoke(s, x, y, 150f)
        }
    }

    private fun processFire(s: MaterialState, i: Int) {
        s.ages[i]++
        s.temperatures[i] = max(s.temperatures[i], 800f)
        s.markDirty()
        val x = i % s.width
        val y = i / s.width
        heatNeighbours(s, i)
        // Flame cells move as a plume in PhysicsEngine. They must not clone
        // themselves: recursive emission caused exponential fire growth.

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
        val lifetime = max(18, fireLifetimeTicks)
        if (s.ages[i] >= lifetime) {
            change(s, i, smokeId)
            s.temperatures[i] = 90f
            if (random.nextFloat() < 0.25f) emitSmoke(s, x, y, 100f)
        }
    }

    private fun emitFlame(s: MaterialState, i: Int, chance: Float) {
        val x = i % s.width
        val y = i / s.width
        if (y == 0) return

        // Reservoir sampling selects an empty cell without temporary arrays/lists.
        var target = -1
        var emptyCount = 0
        val straight = (y - 1) * s.width + x
        if (s.materialIds[straight] == 0) {
            emptyCount++
            target = straight
        }
        if (x > 0) {
            val left = straight - 1
            if (s.materialIds[left] == 0) {
                emptyCount++
                if (random.nextInt(emptyCount) == 0) target = left
            }
        }
        if (x + 1 < s.width) {
            val right = straight + 1
            if (s.materialIds[right] == 0) {
                emptyCount++
                if (random.nextInt(emptyCount) == 0) target = right
            }
        }
        if (target >= 0 && random.nextFloat() < chance) {
            s.materialIds[target] = fireId
            s.markActive(target)
            s.temperatures[target] = 760f + random.nextInt(0, 180)
            s.ages[target] = 0
            s.markDirty()
        }
    }

    private fun heatFuelAroundLava(s: MaterialState, lavaIndex: Int) {
        forEachNeighbor(s, lavaIndex) { n ->
            val id = s.materialIds[n]
            if (id in flammable.indices && flammable[id]) {
                val nextTemperature = max(s.temperatures[n], ignition[id] + 12f)
                if (nextTemperature != s.temperatures[n]) {
                    s.temperatures[n] = nextTemperature
                    s.markDirty()
                }
            }
        }
    }

    private fun emitSmoke(s: MaterialState, x: Int, y: Int, temperature: Float) {
        if (y <= 0) return
        val aboveX = x
        val aboveY = y - 1
        val above = aboveY * s.width + aboveX
        if (s.materialIds[above] != 0) return

        // Count true 3×3 neighbors, not a linear index interval that crosses rows.
        var nearby = 0
        for (dy in -1..1) {
            val ny = aboveY + dy
            if (ny !in 0 until s.height) continue
            for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = aboveX + dx
                if (nx in 0 until s.width && s.materialIds[ny * s.width + nx] == smokeId) {
                    nearby++
                }
            }
        }
        if (nearby < 3) {
            s.materialIds[above] = smokeId
            s.markActive(above)
            s.temperatures[above] = max(90f, temperature * 0.5f)
            s.ages[above] = 0
            s.markDirty()
        }
    }

    private fun reactAt(s: MaterialState, i: Int) {
        val id = s.materialIds[i]
        forEachNeighbor(s, i) { n ->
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
        forEachNeighbor(s, i) { n ->
            val id = s.materialIds[n]
            if (id != 0) {
                val capacity = heatCapacity.getOrElse(id) { 1f }.coerceAtLeast(0.1f)
                val difference = source - s.temperatures[n]
                val transfer = (difference * 0.035f / capacity).coerceIn(0f, 18f)
                if (transfer != 0f) {
                    s.temperatures[n] += transfer
                    s.markDirty()
                }
            }
        }
    }

    private fun adjacentIndex(s: MaterialState, i: Int, id: Int): Int {
        var found = -1
        forEachNeighbor(s, i) { n ->
            if (found == -1 && s.materialIds[n] == id) found = n
        }
        return found
    }

    private fun isFireSuppressed(s: MaterialState, i: Int): Boolean {
        var suppressed = false
        forEachNeighbor(s, i) { n ->
            val id = s.materialIds[n]
            if (id == 135 || id == 163 || id == 169 || id == 164) suppressed = true
        }
        return suppressed
    }

    /** Inline neighbor traversal avoids allocating an IntArray for each hot cell. */
    private inline fun forEachNeighbor(s: MaterialState, i: Int, action: (Int) -> Unit) {
        val x = i % s.width
        val y = i / s.width
        if (x > 0) action(i - 1)
        if (x + 1 < s.width) action(i + 1)
        if (y > 0) action(i - s.width)
        if (y + 1 < s.height) action(i + s.width)
    }

    private fun change(s: MaterialState, i: Int, id: Int) {
        s.materialIds[i] = id
        s.markActive(i)
        s.ages[i] = 0
        s.markDirty()
    }

    private fun clear(s: MaterialState, i: Int) {
        s.materialIds[i] = 0
        s.markActive(i)
        s.temperatures[i] = 20f
        s.ages[i] = 0
        s.markDirty()
    }
}
