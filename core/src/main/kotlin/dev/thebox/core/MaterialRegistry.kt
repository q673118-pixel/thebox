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
        val DEFAULT = MaterialRegistry(MaterialCatalog.definitions + IndustrialMaterialCatalog.definitions)
    }
}
