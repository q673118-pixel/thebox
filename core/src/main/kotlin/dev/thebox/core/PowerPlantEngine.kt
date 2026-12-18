package dev.thebox.core

/**
 * Abstract power-cycle gameplay. Component counters are persisted in cell ages;
 * they represent game progress/charge, not physical units or plant parameters.
 */
class PowerPlantEngine(
    private val waterId: Int = 3,
    private val steamId: Int = 4,
    private val uraniumId: Int = 121,
    private val moltenUraniumId: Int = 179,
    private val steamGeneratorId: Int = 182,
    private val turbineId: Int = 183,
    private val generatorId: Int = 184,
    private val condenserId: Int = 185
) {
    fun step(state: MaterialState) {
        val activeCount = state.activeChunkCount
        for (chunkPosition in activeCount - 1 downTo 0) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            for (y in state.chunkEndY(chunk) - 1 downTo state.chunkStartY(chunk)) {
                val row = y * state.width
                for (x in state.chunkEndX(chunk) - 1 downTo state.chunkStartX(chunk)) {
                    val i = row + x
                    when (state.materialIds[i]) {
                        steamGeneratorId -> processSteamGenerator(state, i)
                        turbineId -> processTurbine(state, i)
                        generatorId -> processGenerator(state, i)
                        condenserId -> processCondenser(state, i)
                    }
                }
            }
        }
    }

    private fun processSteamGenerator(s: MaterialState, i: Int) {
        val hotSource = adjacentIndex(s, i) { n -> s.materialIds[n] == uraniumId || s.materialIds[n] == moltenUraniumId }
        val water = adjacentIndex(s, i) { n -> s.materialIds[n] == waterId }
        if (hotSource < 0 || water < 0) {
            if (s.ages[i] != 0) { s.ages[i] = 0; s.markDirty() }
            return
        }
        // Two capacity-weighted transfers: fuel -> generator body -> water.
        // q is game energy per tick; temperatures change by q / heatCapacity.
        // The phase transition itself remains in ReactionEngine at 100°C.
        val sourceCapacity = 0.12f
        val generatorCapacity = 0.72f
        val waterCapacity = 4.18f
        val sourceToBody = (((s.temperatures[hotSource] - s.temperatures[i]) /
            (1f / sourceCapacity + 1f / generatorCapacity)) * 0.02f)
            .coerceIn(0f, 0.30f)
        if (sourceToBody > 0f) {
            s.temperatures[hotSource] -= sourceToBody / sourceCapacity
            s.temperatures[i] += sourceToBody / generatorCapacity
        }
        val bodyToWater = (((s.temperatures[i] - s.temperatures[water]) /
            (1f / generatorCapacity + 1f / waterCapacity)) * 0.05f)
            .coerceIn(0f, 0.30f)
        if (bodyToWater > 0f) {
            s.temperatures[i] -= bodyToWater / generatorCapacity
            s.temperatures[water] += bodyToWater / waterCapacity
        }
        s.ages[i] = if (sourceToBody > 0f && bodyToWater > 0f)
            (s.ages[i] + 1).coerceAtMost(10_000) else 0
        if (sourceToBody > 0f || bodyToWater > 0f) s.markDirty()
    }

    private fun processTurbine(s: MaterialState, i: Int) {
        val steam = adjacentIndex(s, i) { n -> s.materialIds[n] == steamId }
        if (steam < 0) return
        if (s.temperatures[steam] < 92f) return
        val condenser = adjacentIndex(s, i) { n ->
            s.materialIds[n] == condenserId && s.temperatures[n] <= 45f
        }
        if (condenser >= 0) {
            // Condensation returns the working fluid and loads the condenser
            // with heat. ThermalEngine must reject that heat into the coolant
            // reservoir before the next steam packet can be condensed.
            val exhaustTemperature = s.temperatures[steam]
            s.materialIds[steam] = waterId
            s.temperatures[steam] = 35f
            s.temperatures[condenser] = (s.temperatures[condenser] +
                ((exhaustTemperature - 35f) * 0.01f).coerceAtMost(0.65f)).coerceAtMost(80f)
        } else {
            // Without a cold condenser, steam is not accepted by the turbine.
            return
        }
        s.ages[steam] = 0
        s.ages[i] = (s.ages[i] + 1).coerceAtMost(1000)
        s.markActive(steam)
        s.markDirty()
    }

    private fun processGenerator(s: MaterialState, i: Int) {
        if (s.ages[i] >= 1_000_000) return
        val turbine = adjacentIndex(s, i) { n -> s.materialIds[n] == turbineId && s.ages[n] > 0 }
        if (turbine < 0) return
        s.ages[turbine]--
        s.ages[i]++
        s.markDirty()
    }

    private fun processCondenser(s: MaterialState, i: Int) {
        // Reject condenser heat into every adjacent coolant-water cell. The
        // transfer is capacity-weighted in game units and is later spread by
        // ThermalEngine through the larger cooling reservoir.
        val x = i % s.width
        val y = i / s.width
        var cooled = false
        fun transferCoolant(n: Int) {
            if (s.materialIds[n] != waterId || s.temperatures[i] <= s.temperatures[n]) return
            val energy = ((s.temperatures[i] - s.temperatures[n]) * 0.08f)
                .coerceIn(0f, 2f)
            if (energy <= 0f) return
            s.temperatures[i] -= energy * 0.7f
            s.temperatures[n] += energy * 0.3f
            cooled = true
        }
        if (x > 0) transferCoolant(i - 1)
        if (x + 1 < s.width) transferCoolant(i + 1)
        if (y > 0) transferCoolant(i - s.width)
        if (y + 1 < s.height) transferCoolant(i + s.width)
        if (cooled) s.markDirty()

        if (s.temperatures[i] > 45f) return
        val steam = adjacentIndex(s, i) { n -> s.materialIds[n] == steamId }
        if (steam < 0) return
        s.materialIds[steam] = waterId
        s.temperatures[steam] = 35f
        s.ages[steam] = 0
        s.markActive(steam)
        s.markDirty()
    }

    private inline fun adjacentIndex(
        s: MaterialState,
        index: Int,
        predicate: (Int) -> Boolean
    ): Int {
        val x = index % s.width
        val y = index / s.width
        if (x > 0 && predicate(index - 1)) return index - 1
        if (x + 1 < s.width && predicate(index + 1)) return index + 1
        if (y > 0 && predicate(index - s.width)) return index - s.width
        if (y + 1 < s.height && predicate(index + s.width)) return index + s.width
        return -1
    }
}
