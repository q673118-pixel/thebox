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
        s.ages[i]++
        s.markDirty()
        if (s.ages[i] >= 12) {
            s.materialIds[water] = steamId
            s.temperatures[water] = 100f
            s.ages[water] = 0
            s.markActive(water)
            s.ages[i] = 0
            s.markDirty()
        }
    }

    private fun processTurbine(s: MaterialState, i: Int) {
        val steam = adjacentIndex(s, i) { n -> s.materialIds[n] == steamId }
        if (steam < 0) return
        val condenser = adjacentIndex(s, i) { n ->
            s.materialIds[n] == condenserId && s.temperatures[n] <= 45f
        }
        if (condenser >= 0) {
            // In the game loop the turbine exhaust is handed straight back as
            // condensate when a condenser is connected beside the turbine.
            s.materialIds[steam] = waterId
            s.temperatures[steam] = 35f
        } else {
            s.materialIds[steam] = 0
            s.temperatures[steam] = 20f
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
