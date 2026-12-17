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
    val flammable: Boolean = false
) {
    init {
        require(id > 0 && name.isNotBlank())
        require(density >= 0f && density.isFinite())
        require(heatCapacity > 0f && heatCapacity.isFinite())
        require(conductivity >= 0f && conductivity.isFinite())
        require(ignitionTemperature > 0f)
    }
}
