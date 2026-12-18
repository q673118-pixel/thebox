package dev.thebox.core

class MaterialMixingEngine(private val registry: MaterialRegistry) {
    private val definitions = registry.all()
    private val liquid = BooleanArray((definitions.maxOfOrNull { it.id } ?: 0) + 1)
    private val heatCapacity = FloatArray(liquid.size) { 1f }

    init {
        definitions.forEach {
            liquid[it.id] = it.phase == MaterialPhase.LIQUID
            heatCapacity[it.id] = it.heatCapacity
        }
    }

    // Only explicitly miscible pairs blend. Immiscible liquids remain separate.
    private val products = mapOf(
        pair(3, 37) to 37, // water + juice
        pair(3, 38) to 38, // water + ink
        pair(3, 39) to 39, // water + brine
        pair(3, 48) to 48, // water + coffee
        pair(36, 48) to 48, // milk + coffee
        pair(3, 164) to 164, // water + sea water
        pair(37, 48) to 48 // juice + coffee
    )

    fun step(state: MaterialState) {
        val activeCount = state.activeChunkCount
        for (chunkPosition in 0 until activeCount) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            val startX = state.chunkStartX(chunk)
            val endX = state.chunkEndX(chunk)
            val startY = state.chunkStartY(chunk)
            val endY = state.chunkEndY(chunk)
            for (y in startY until endY) {
                val row = y * state.width
                for (x in startX until endX) {
                    val i = row + x
                    val id = state.materialIds[i]
                    if (id !in liquid.indices || !liquid[id]) continue
                    if (x + 1 < state.width) mixPair(state, i, i + 1)
                    if (y + 1 < state.height) mixPair(state, i, i + state.width)
                }
            }
        }
    }

    private fun mixPair(s: MaterialState, aIndex: Int, bIndex: Int) {
        val aId = s.materialIds[aIndex]
        val bId = s.materialIds[bIndex]
        if (aId == bId) return
        val result = products[pair(aId, bId)] ?: return
        if (registry[result] == null) return

        // Temperature is conserved approximately by weighting each liquid by
        // its heat capacity, rather than taking an unweighted arithmetic mean.
        val aCapacity = heatCapacity[aId].coerceAtLeast(0.01f)
        val bCapacity = heatCapacity[bId].coerceAtLeast(0.01f)
        val total = aCapacity + bCapacity
        val mixedTemperature =
            (s.temperatures[aIndex] * aCapacity + s.temperatures[bIndex] * bCapacity) / total
        s.materialIds[aIndex] = result
        s.materialIds[bIndex] = result
        s.temperatures[aIndex] = mixedTemperature
        s.temperatures[bIndex] = mixedTemperature
        s.ages[aIndex] = 0
        s.ages[bIndex] = 0
        s.markDirty()
    }

    private fun pair(a: Int, b: Int): Long {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
    }
}
