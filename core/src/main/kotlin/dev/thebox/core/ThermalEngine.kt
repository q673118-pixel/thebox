package dev.thebox.core

class ThermalEngine(private val registry: MaterialRegistry, private val ambient: Float = 20f) {
    private var delta = FloatArray(0)

    fun step(state: MaterialState) {
        if (delta.size != state.size) delta = FloatArray(state.size)
        delta.fill(0f)
        for (y in 0 until state.height) for (x in 0 until state.width) {
            val i = y * state.width + x
            val a = registry[state.materialIds[i]] ?: continue
            if (x + 1 < state.width) transfer(state, i, i + 1, a)
            if (y + 1 < state.height) transfer(state, i, i + state.width, a)
            delta[i] += ((ambient - state.temperatures[i]) * 0.001f).coerceIn(-1f, 1f)
        }
        for (i in delta.indices) if (state.materialIds[i] != 0) {
            state.temperatures[i] = (state.temperatures[i] + delta[i]).coerceAtLeast(-273.15f)
        }
    }

    private fun transfer(s: MaterialState, i: Int, j: Int, a: MaterialDefinition) {
        val b = registry[s.materialIds[j]] ?: return
        val conductivity = (a.conductivity + b.conductivity) * 0.5f
        val capacity = (a.heatCapacity + b.heatCapacity) * 0.5f
        val q = ((s.temperatures[j] - s.temperatures[i]) * conductivity / capacity * 0.1f)
            .coerceIn(-2f, 2f)
        delta[i] += q
        delta[j] -= q
    }
}
