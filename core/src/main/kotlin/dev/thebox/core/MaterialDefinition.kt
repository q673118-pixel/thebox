package dev.thebox.core

enum class MaterialPhase { SOLID, POWDER, LIQUID, GAS, ENERGY }

data class MaterialDefinition(
    val id: Int,
    val name: String,
    val phase: MaterialPhase,
    val density: Float,
    val heatCapacity: Float = 1f,
    val conductivity: Float = 0.1f,
    val ignitionTemperature: Float = Float.POSITIVE_INFINITY,
    val flammable: Boolean = false,
    val color: Int = 0xFFFFFFFF.toInt(),
    val viscosity: Float = 0.5f,
    /**
     * Probability that a movable cell advances during one simulation tick.
     * This is a per-material mobility coefficient, not a pixel/second value.
     */
    val movementSpeed: Float = when (phase) {
        MaterialPhase.POWDER -> (0.96f - density * 0.055f).coerceIn(0.55f, 0.96f)
        MaterialPhase.LIQUID -> (0.98f - viscosity * 0.82f).coerceIn(0.12f, 0.96f)
        MaterialPhase.GAS -> (0.94f - density * 38f).coerceIn(0.18f, 0.96f)
        else -> 0f
    }
) {
    init {
        require(id > 0 && name.isNotBlank())
        require(density >= 0f && density.isFinite())
        require(heatCapacity > 0f && heatCapacity.isFinite())
        require(conductivity >= 0f && conductivity.isFinite())
        require(ignitionTemperature > 0f)
        require(viscosity in 0f..1f)
        require(movementSpeed in 0f..1f && movementSpeed.isFinite())
    }
}
