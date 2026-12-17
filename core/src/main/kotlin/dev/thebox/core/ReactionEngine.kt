package dev.thebox.core

class ReactionEngine(
    private val registry: MaterialRegistry,
    private val waterId: Int = 3,
    private val steamId: Int = 4,
    private val woodId: Int = 5,
    private val fireId: Int = 6,
    private val evaporationTemperature: Float = 100f
) {
    fun step(state: MaterialState) {
        for (i in 0 until state.size) {
            when (state.materialIds[i]) {
                waterId -> if (state.temperatures[i] >= evaporationTemperature && registry[steamId] != null)
                    state.materialIds[i] = steamId
                woodId -> if (state.temperatures[i] >= (registry[woodId]?.ignitionTemperature ?: Float.POSITIVE_INFINITY) &&
                    registry[fireId] != null) state.materialIds[i] = fireId
            }
        }
    }
}
