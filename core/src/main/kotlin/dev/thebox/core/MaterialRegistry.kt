package dev.thebox.core

class MaterialRegistry(definitions: Iterable<MaterialDefinition>) {
    private val materials: Map<Int, MaterialDefinition>
    init {
        val map = LinkedHashMap<Int, MaterialDefinition>()
        definitions.forEach { require(map.put(it.id, it) == null) { "Duplicate material id: ${it.id}" } }
        materials = map.toMap()
    }
    operator fun get(id: Int): MaterialDefinition? = materials[id]
    fun require(id: Int): MaterialDefinition = materials[id] ?: error("Unknown material id: $id")
    fun all(): List<MaterialDefinition> = materials.values.toList()

    companion object {
        val DEFAULT = MaterialRegistry(listOf(
            MaterialDefinition(1, "Stone", MaterialPhase.SOLID, 2.6f),
            MaterialDefinition(2, "Sand", MaterialPhase.POWDER, 1.6f),
            MaterialDefinition(3, "Water", MaterialPhase.LIQUID, 1f, 4.18f, 0.6f),
            MaterialDefinition(4, "Steam", MaterialPhase.GAS, 0.001f),
            MaterialDefinition(5, "Wood", MaterialPhase.SOLID, 0.7f, ignitionTemperature = 300f, flammable = true),
            MaterialDefinition(6, "Fire", MaterialPhase.ENERGY, 0f)
        ))
    }
}
