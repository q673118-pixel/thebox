package dev.thebox.core

class MaterialMixingEngine(private val registry: MaterialRegistry) {
    // Pairwise miscibility rules. A result replaces both touching liquid cells.
    private val products = mapOf(
        pair(3, 37) to 37, // water + juice -> diluted juice
        pair(3, 38) to 38, // water + ink -> diluted ink
        pair(3, 39) to 39, // water + brine -> brine
        pair(3, 48) to 48, // water + coffee -> diluted coffee
        pair(36, 48) to 48 // milk + coffee -> milky coffee
    )

    fun step(state: MaterialState) {
        for (y in 0 until state.height) for (x in 0 until state.width) {
            val i = state.index(x, y)
            val a = registry[state.materialIds[i]] ?: continue
            if (a.phase != MaterialPhase.LIQUID) continue
            if (x + 1 < state.width) mixPair(state, i, i + 1)
            if (y + 1 < state.height) mixPair(state, i, i + state.width)
        }
    }

    private fun mixPair(s: MaterialState, aIndex: Int, bIndex: Int) {
        val aId = s.materialIds[aIndex]
        val bId = s.materialIds[bIndex]
        val result = products[pair(aId, bId)] ?: return
        if (registry[result] == null) return
        s.materialIds[aIndex] = result
        s.materialIds[bIndex] = result
        val average = (s.temperatures[aIndex] + s.temperatures[bIndex]) * 0.5f
        s.temperatures[aIndex] = average
        s.temperatures[bIndex] = average
    }

    private fun pair(a: Int, b: Int): Long {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        return (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
    }
}
