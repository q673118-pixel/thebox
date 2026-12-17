package dev.thebox.core

class ThermalEngine(private val registry: MaterialRegistry, private val ambient: Float = 20f) {
    fun step(state: MaterialState) {
        val delta = FloatArray(state.size)
        for (y in 0 until state.height) for (x in 0 until state.width) {
            val i = y * state.width + x
            val a = registry[state.materialIds[i]] ?: continue
            if (x + 1 < state.width) transfer(state, delta, i, i + 1, a)
            if (y + 1 < state.height) transfer(state, delta, i, i + state.width, a)
            delta[i] += ((ambient - state.temperatures[i]) * 0.001f).coerceIn(-1f, 1f)
        }
        for (i in delta.indices) if (state.materialIds[i] != 0) state.temperatures[i] += delta[i]
    }
    private fun transfer(s: MaterialState, d: FloatArray, i: Int, j: Int, a: MaterialDefinition) {
        val b = registry[s.materialIds[j]] ?: return
        val k = (a.conductivity + b.conductivity) * 0.5f
        val c = (a.heatCapacity + b.heatCapacity) * 0.5f
        val q = ((s.temperatures[j] - s.temperatures[i]) * k / c * 0.1f).coerceIn(-2f, 2f)
        d[i] += q; d[j] -= q
    }
}
