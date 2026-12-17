package dev.thebox.core

class ThermalEngine(private val registry: MaterialRegistry, private val ambient: Float = 20f) {
    private var delta = FloatArray(0)
    private val definitions = registry.all()
    private val conductivity = FloatArray((definitions.maxOfOrNull { it.id } ?: 0) + 1)
    private val capacity = FloatArray(conductivity.size)

    init {
        definitions.forEach {
            conductivity[it.id] = it.conductivity
            capacity[it.id] = it.heatCapacity
        }
    }

    fun step(state: MaterialState) {
        if (delta.size != state.size) delta = FloatArray(state.size)
        delta.fill(0f)
        val ids = state.materialIds
        val temperatures = state.temperatures
        for (y in 0 until state.height) for (x in 0 until state.width) {
            val i = y * state.width + x
            val id = ids[i]
            if (id <= 0 || id >= conductivity.size) continue
            if (x + 1 < state.width) transfer(i, i + 1, ids, temperatures)
            if (y + 1 < state.height) transfer(i, i + state.width, ids, temperatures)
            delta[i] += ((ambient - temperatures[i]) * 0.001f / capacity[id]).coerceIn(-0.5f, 0.5f)
        }
        for (i in delta.indices) if (ids[i] != 0) {
            temperatures[i] = (temperatures[i] + delta[i]).coerceAtLeast(-273.15f)
        }
    }

    private fun transfer(i: Int, j: Int, ids: IntArray, temperatures: FloatArray) {
        val a = ids[i]
        val b = ids[j]
        if (b <= 0 || b >= conductivity.size) return
        val ka = conductivity[a]
        val kb = conductivity[b]
        if (ka <= 0f || kb <= 0f) return
        // Harmonic conductivity limits transfer across a poorly conducting interface.
        val interfaceConductivity = 2f * ka * kb / (ka + kb)
        val energy = ((temperatures[j] - temperatures[i]) * interfaceConductivity * 0.04f)
            .coerceIn(-2f, 2f)
        // Apply the same exchanged energy to both cells, scaled by each heat capacity.
        delta[i] += energy / capacity[a]
        delta[j] -= energy / capacity[b]
    }
}
